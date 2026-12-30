package com.music.bitchord.data.skin

import com.music.bitchord.data.settings.NowPlayingLayout
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import com.music.bitchord.data.AppDiagnostics
import com.music.bitchord.data.packages.PackageDownloader
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.ui.theme.SkinCorners
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/** A skin as the Skins page lists it. */
data class SkinInfo(
    val id: String,
    val name: String,
    val author: String,
    val dark: SkinColors?,
    val light: SkinColors?,
    /** Ships with the app, so it can't be removed. */
    val bundled: Boolean,
)

/** The skin in force, ready for the theme to draw with. */
data class ActiveSkin(
    val id: String,
    val name: String,
    val dark: SkinColors?,
    val light: SkinColors?,
    val corners: Float,
    /** Weight to file, empty when the skin leaves the font alone. */
    val fonts: Map<Int, File>,
    val background: File?,
    val dim: Float,
    val blur: Float,
    /** When it was installed, so putting a new copy over the same id is seen as a change. */
    val stamp: Long,
) {
    /** The mode the skin insists on, having colours for only one, or null when it has both. */
    val forcedDark: Boolean? get() = if (light == null) true else if (dark == null) false else null
}

/**
 * The only writer of skins: the files, which one is on, and the player settings it stands in for.
 *
 * Colours, font, corners and background are laid over the user's settings and never written into them. The
 * player options are the user's real settings, so what they were is kept beside the skin's id
 * ([AppSettings.skinRestore]) and goes back when it comes off.
 */
object SkinStore {
    private const val ASSETS = "skins"

    private lateinit var app: Context
    private lateinit var files: SkinFiles
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    private val _active = MutableStateFlow<ActiveSkin?>(null)
    val active: StateFlow<ActiveSkin?> = _active.asStateFlow()

    private val _skins = MutableStateFlow<List<SkinInfo>>(emptyList())

    /** Every skin there is to choose from. Empty until [refresh]. */
    val skins: StateFlow<List<SkinInfo>> = _skins.asStateFlow()

    /** Brings back the skin that was on. Before the first frame, so the stock look never flashes up. */
    fun init(context: Context) {
        app = context.applicationContext
        files = SkinFiles(File(app.filesDir, "skins"))
        if (AppSettings.activeSkinId.value == null) return
        runCatching { files.recover() }
        bringBack()
    }

    suspend fun refresh() = exclusively {
        files.recover()
        list()
    }

    suspend fun installFromLink(link: String): Result<SkinInfo> = attempt {
        val bytes = try {
            PackageDownloader().download(link, SkinPackage.MAX_PACKED_BYTES)
        } catch (e: IOException) {
            throw SkinException(SkinProblem.DOWNLOAD, cause = e)
        }
        install(SkinPackage.read(bytes.inputStream()))
    }

    suspend fun installFromFile(source: Uri): Result<SkinInfo> = attempt {
        val input = try {
            app.contentResolver.openInputStream(source)
        } catch (e: IOException) {
            throw SkinException(SkinProblem.NOT_A_SKIN, cause = e)
        } catch (e: SecurityException) {
            throw SkinException(SkinProblem.NOT_A_SKIN, cause = e)
        } ?: throw SkinException(SkinProblem.NOT_A_SKIN)
        install(input.use { SkinPackage.read(it) })
    }

    /** Puts [id] on, or the app's own look for null. */
    suspend fun apply(id: String?): Result<Unit> = attempt { switchTo(id?.let(::load)) }

    suspend fun remove(id: String): Result<Unit> = attempt {
        if (AppSettings.activeSkinId.value == id) switchTo(null)
        files.remove(id)
        list()
    }

    /**
     * Catches up with settings that were just replaced from a backup. The backup names a skin but doesn't carry
     * it: one that isn't installed here comes off again, putting back the settings it had stood in for.
     */
    suspend fun reconcile() = exclusively { bringBack() }

    /** Shows the skin the settings name. One that is gone or broken takes the player settings it made with it. */
    private fun bringBack() {
        val id = AppSettings.activeSkinId.value
        val skin = id?.let(::loadOrNull)
        if (id != null && skin == null) switchTo(null) else show(skin)
    }

    private fun install(skin: SkinPackage): SkinInfo {
        val id = skin.spec.id
        if (id in bundledIds()) throw SkinException(SkinProblem.ID_TAKEN, id)
        skin.spec.background?.let { background ->
            val bytes = skin.files.getValue(background.image)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw SkinException(SkinProblem.BAD_IMAGE, background.image)
        }
        checkFonts(skin)
        val wasActive = AppSettings.activeSkinId.value == id
        // Off before its files change: the old spec is what says which settings to put back.
        if (wasActive) switchTo(null)
        try {
            files.install(skin)
        } catch (e: IOException) {
            // The copy that was there is still there.
            if (wasActive) loadOrNull(id)?.let(::switchTo)
            throw SkinException(SkinProblem.STORAGE, cause = e)
        }
        if (wasActive) switchTo(load(id))
        list()
        return info(skin.spec, bundled = false)
    }

    /** A font Android can't read would only fail once text is drawn in it, so each is opened here first. */
    private fun checkFonts(skin: SkinPackage) {
        skin.spec.font?.files?.values?.distinct()?.forEach { path ->
            val file = File.createTempFile("skin", ".font", app.cacheDir)
            try {
                file.writeBytes(skin.files.getValue(path))
                if (!isFont(file)) throw SkinException(SkinProblem.BAD_FONT, path)
            } catch (e: IOException) {
                throw SkinException(SkinProblem.STORAGE, cause = e)
            } finally {
                file.delete()
            }
        }
    }

    private fun isFont(file: File): Boolean = runCatching { Typeface.Builder(file).build() }.getOrNull() != null

    private class Loaded(val spec: SkinSpec, val active: ActiveSkin)

    private fun load(id: String): Loaded {
        val bundled = id in bundledIds()
        val folder = if (bundled) null else files.folder(id) ?: throw SkinException(SkinProblem.MISSING_FILE, id)
        val spec = readSpec(id, folder)
        fun file(path: String) = folder?.let { File(it, path) }?.takeIf(File::isFile)
        return Loaded(
            spec,
            ActiveSkin(
                id = id,
                name = spec.name,
                dark = spec.dark?.let { resolveSkinColors(it, dark = true) },
                light = spec.light?.let { resolveSkinColors(it, dark = false) },
                corners = spec.corners,
                fonts = spec.font?.files.orEmpty().mapNotNull { (weight, path) ->
                    file(path)?.takeIf(::isFont)?.let { weight to it }
                }.toMap(),
                background = spec.background?.let { file(it.image) },
                dim = spec.background?.dim ?: 0f,
                blur = spec.background?.blur ?: 0f,
                stamp = folder?.let { File(it, SkinPackage.SPEC_FILE).lastModified() } ?: 0L,
            ),
        )
    }

    private fun loadOrNull(id: String): Loaded? = try {
        load(id)
    } catch (e: Exception) {
        // Whatever is wrong with it, a skin must never be what stops the app from starting.
        AppDiagnostics.record("Skin couldn't be loaded", e)
        null
    }

    private fun readSpec(id: String, folder: File?): SkinSpec = try {
        SkinPackage.parseSpec(
            folder?.let { File(it, SkinPackage.SPEC_FILE).readBytes() }
                ?: app.assets.open("$ASSETS/$id/${SkinPackage.SPEC_FILE}").use { it.readBytes() },
        )
    } catch (e: IOException) {
        throw SkinException(SkinProblem.MISSING_FILE, id, e)
    }

    /** Takes off whatever is on, then puts [next] on. Two skins never stack: the settings go home in between. */
    private fun switchTo(next: Loaded?) {
        AppSettings.skinRestore.value
            ?.let { runCatching { json.decodeFromString<SkinRestore>(it) }.getOrNull() }
            ?.let { writeLook(it.undo(currentLook())) }
        val written = next?.spec?.player?.toLook()
        AppSettings.setActiveSkin(
            id = next?.active?.id,
            // Saved ahead of the writes it undoes, so a process that dies between the two loses nothing.
            restore = written?.let { json.encodeToString(SkinRestore(before = currentLook(), written = it)) },
        )
        written?.let(::writeLook)
        show(next)
    }

    private fun show(skin: Loaded?) {
        // Shapes read this when they are next drawn; the theme redraws every one of them if it changed.
        SkinCorners.scale = skin?.active?.corners ?: 1f
        _active.value = skin?.active
    }

    private fun currentLook() = PlayerLook(
        layout = AppSettings.nowPlayingLayout.value,
        themes = NowPlayingLayout.entries.associateWith { AppSettings.playerThemeFor(it).value },
        lyricsStyle = AppSettings.lyricsStyle.value,
        liquidGlass = AppSettings.liquidGlass.value,
        vinyl = AppSettings.vinylAppearance.value,
        tapeDeck = AppSettings.tapeDeckAppearance.value,
        speaker = AppSettings.speakerAppearance.value,
    )

    private fun writeLook(look: PlayerLook) {
        look.layout?.let(AppSettings::setNowPlayingLayout)
        look.themes.forEach(AppSettings::setPlayerThemeFor)
        look.lyricsStyle?.let(AppSettings::setLyricsStyle)
        look.liquidGlass?.let(AppSettings::setLiquidGlass)
        look.vinyl?.let(AppSettings::setVinylAppearance)
        look.tapeDeck?.let(AppSettings::setTapeDeckAppearance)
        look.speaker?.let(AppSettings::setSpeakerAppearance)
    }

    private fun bundledIds(): List<String> = app.assets.list(ASSETS).orEmpty().toList()

    private fun list() {
        fun read(id: String, bundled: Boolean) = runCatching {
            info(readSpec(id, if (bundled) null else files.folder(id)), bundled)
        }.getOrNull()
        _skins.value = bundledIds().mapNotNull { read(it, bundled = true) } +
            files.ids().mapNotNull { read(it, bundled = false) }.sortedBy { it.name.lowercase() }
    }

    private fun info(spec: SkinSpec, bundled: Boolean) = SkinInfo(
        id = spec.id,
        name = spec.name,
        author = spec.author,
        dark = spec.dark?.let { resolveSkinColors(it, dark = true) },
        light = spec.light?.let { resolveSkinColors(it, dark = false) },
        bundled = bundled,
    )

    private suspend fun <T> exclusively(block: () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }

    /** [block]'s result, with every failure as a [SkinException] the page has words for. */
    private suspend fun <T> attempt(block: () -> T): Result<T> = try {
        Result.success(exclusively(block))
    } catch (e: CancellationException) {
        throw e
    } catch (e: SkinException) {
        Result.failure(e)
    } catch (e: Exception) {
        AppDiagnostics.record("Skin change failed", e)
        Result.failure(SkinException(SkinProblem.STORAGE, cause = e))
    }
}
