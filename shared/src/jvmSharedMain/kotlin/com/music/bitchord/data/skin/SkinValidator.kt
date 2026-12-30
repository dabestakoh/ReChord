package com.music.bitchord.data.skin

/** Why a skin was refused. The app words each one; [SkinException.detail] is the field or file at fault. */
enum class SkinProblem {
    /** Not a zip, cut short, or without a readable `skin.json`. */
    NOT_A_SKIN,
    TOO_NEW,
    TOO_LARGE,
    BAD_ID,

    /** The id belongs to a skin that ships with the app. */
    ID_TAKEN,
    NO_COLORS,
    BAD_COLOR,

    /** A dark palette that isn't dark, or a light one that isn't light. */
    WRONG_MODE,
    UNREADABLE,
    MISSING_FILE,
    BAD_IMAGE,
    BAD_FONT,

    /** The link didn't answer, or not over HTTPS. */
    DOWNLOAD,
    STORAGE,
}

class SkinException(val problem: SkinProblem, val detail: String? = null, cause: Throwable? = null) :
    Exception(listOfNotNull(problem.name, detail).joinToString(": "), cause)

/** Decides whether a skin can be used, and tidies the numbers of one that can. */
object SkinValidator {

    /** Also a folder name, hence no slashes and no leading dot. */
    private val ID = Regex("[a-z0-9][a-z0-9._-]{2,79}")
    private val FILE = Regex("[A-Za-z0-9][A-Za-z0-9 ._-]*(/[A-Za-z0-9][A-Za-z0-9 ._-]*)*")
    private const val MAX_TEXT = 80

    fun isValidId(id: String): Boolean = ID.matches(id)

    /** Whether [path] stays inside the folder it is unpacked into. */
    fun isSafePath(path: String): Boolean = path.length <= 120 && FILE.matches(path) && ".." !in path

    /** [spec] with its numbers brought into range. Throws [SkinException] for one that can't be used. */
    fun validate(spec: SkinSpec): SkinSpec {
        if (spec.format > SKIN_FORMAT) throw SkinException(SkinProblem.TOO_NEW)
        if (!isValidId(spec.id)) throw SkinException(SkinProblem.BAD_ID, spec.id.take(MAX_TEXT))
        if (spec.dark == null && spec.light == null) throw SkinException(SkinProblem.NO_COLORS)
        spec.dark?.let { check(it, dark = true) }
        spec.light?.let { check(it, dark = false) }
        spec.player?.let(::check)
        spec.files.firstOrNull { !isSafePath(it) }?.let { throw SkinException(SkinProblem.MISSING_FILE, it.take(MAX_TEXT)) }
        return spec.copy(
            name = spec.name.trim().take(MAX_TEXT).ifEmpty { spec.id },
            author = spec.author.trim().take(MAX_TEXT),
            version = spec.version.trim().take(MAX_TEXT),
            corners = spec.corners.inRange(0f, 2f, fallback = 1f),
            background = spec.background?.let {
                it.copy(dim = it.dim.inRange(0f, 0.9f, fallback = 0.5f), blur = it.blur.inRange(0f, 40f, fallback = 0f))
            },
        )
    }

    private fun Float.inRange(min: Float, max: Float, fallback: Float) = if (isFinite()) coerceIn(min, max) else fallback

    private fun check(palette: SkinPalette, dark: Boolean) {
        val mode = if (dark) "dark" else "light"
        mapOf(
            "background" to palette.background,
            "onBackground" to palette.onBackground,
            "surface" to palette.surface,
            "onSurface" to palette.onSurface,
            "surfaceVariant" to palette.surfaceVariant,
            "onSurfaceVariant" to palette.onSurfaceVariant,
            "primary" to palette.primary,
            "onPrimary" to palette.onPrimary,
            "secondary" to palette.secondary,
            "tertiary" to palette.tertiary,
            "outline" to palette.outline,
            "menu" to palette.menu,
            "glass" to palette.glass,
            "switchOn" to palette.switchOn,
        ).forEach { (name, value) -> color("$mode.$name", value) }

        val colors = resolveSkinColors(palette, dark)
        // The menus, the glass and the status bar icons all pick light or dark off these.
        mapOf("background" to colors.background, "surface" to colors.surface).forEach { (name, color) ->
            if ((skinLuminance(color) < 0.5) != dark) throw SkinException(SkinProblem.WRONG_MODE, "$mode.$name")
        }
        fun readable(name: String, ink: Int, paper: Int, least: Double) {
            if (skinContrast(ink, paper) < least) throw SkinException(SkinProblem.UNREADABLE, "$mode.$name")
        }
        // Lighter than the page in dark and darker in light, too: AMOLED swaps the page for black underneath it.
        fun text(name: String, ink: Int, paper: Int) {
            readable(name, ink, paper, MIN_TEXT_CONTRAST)
            if ((skinLuminance(ink) > skinLuminance(paper)) != dark) throw SkinException(SkinProblem.UNREADABLE, "$mode.$name")
        }
        text("onBackground", colors.onBackground, colors.background)
        text("onSurface", colors.onSurface, colors.surface)
        text("onBackground", colors.onBackground, colors.surfaceVariant)
        readable("onSurfaceVariant", colors.onSurfaceVariant, colors.surface, MIN_ACCENT_CONTRAST)
        readable("primary", colors.primary, colors.background, MIN_ACCENT_CONTRAST)
        readable("onPrimary", colors.onPrimary, colors.primary, MIN_ACCENT_CONTRAST)
        colors.menu?.let { readable("menu", menuLabel(dark), it, MIN_TEXT_CONTRAST) }
    }

    private fun check(player: SkinPlayer) {
        color("player.vinyl.color", player.vinyl?.color)
        color("player.vinyl.secondaryColor", player.vinyl?.secondaryColor)
        color("player.tapeDeck.color", player.tapeDeck?.color)
        color("player.speaker.color", player.speaker?.color)
    }

    private fun color(name: String, value: String?) {
        if (value != null && parseSkinColor(value) == null) throw SkinException(SkinProblem.BAD_COLOR, name)
    }
}
