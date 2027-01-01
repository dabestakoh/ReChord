package com.music.bitchord.extension

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.music.bitchord.BuildConfig
import com.music.bitchord.data.AppDiagnostics
import com.music.bitchord.data.packages.PackageDownloader
import com.music.bitchord.data.packages.TooLargeException
import com.music.bitchord.data.packages.copyAtMost
import com.music.bitchord.extension.hook.HookEngine
import com.rechord.extension.MethodHooks
import com.rechord.extension.MethodInterceptor
import com.rechord.extension.RechordExtension
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.lang.ref.WeakReference
import java.lang.reflect.Executable

internal data class ExtensionsState(
    val isOn: Boolean = false,
    /** Set when ReChord turned them all off by itself, until they are turned on again. */
    val stoppedItself: Boolean = false,
    val installed: List<InstalledExtension> = emptyList(),
)

/** A file that has been looked at and waits for the user to say yes. */
internal class PendingInstall(
    val item: InstalledExtension,
    /** The one it would replace, or null for a new one. */
    val replaces: InstalledExtension?,
    /** The site it came from, or null for a file. */
    val site: String?,
    internal val staged: File,
)

/**
 * Extensions: compiled code from outside ReChord that runs inside it.
 *
 * Off until the user turns it on, and while it is off [start] looks for one
 * file and does nothing else: no code is loaded and nothing in the app changes.
 */
internal object ExtensionManager {
    private class Running(val extension: RechordExtension, val loader: ExtensionClassLoader, val host: ExtensionHostImpl)

    private lateinit var app: Application
    private lateinit var store: ExtensionStore
    private lateinit var guard: ExtensionCrashGuard
    private val hooks by lazy { ReleasingHooks(HookEngine(listOf(File(app.applicationInfo.sourceDir)), app.classLoader)) }

    /** Changed on the main thread only; read by the crash handler from any. */
    @Volatile private var running = emptyMap<String, Running>()
    private var activity = WeakReference<Activity>(null)
    private var watching = false

    /**
     * By the hash of the file, and kept while the app runs: Android lets a native library be loaded by one class
     * loader only, so an extension turned off and on again has to get its old one back.
     */
    private val loaders = HashMap<String, ExtensionClassLoader>()

    /** The extensions whose player layouts are on screen. A new one comes before the old one goes, so there can be two. */
    private val drawing = ArrayList<String>()

    /** One change to what is installed at a time. */
    private val changes = Mutex()
    private val main = Handler(Looper.getMainLooper())
    private val settled = Runnable { guard.settled() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(ExtensionsState())
    val state = _state.asStateFlow()

    /** Last in the app's start-up, so an extension finds everything in place and nothing drawn yet. */
    fun start(application: Application) {
        app = application
        val root = File(app.noBackupFilesDir, "extensions")
        store = ExtensionStore(root)
        guard = ExtensionCrashGuard(root, ::lastRunCrashed)
        if (!store.isOn) return
        try {
            startAll()
        } catch (failure: IOException) {
            // A full disk, most likely. ReChord opens without them rather than not at all.
            AppDiagnostics.record("Extensions didn't start", failure)
        }
        publish()
    }

    private fun startAll() {
        when (val verdict = guard.review()) {
            ExtensionCrashGuard.Verdict.Fine -> Unit
            is ExtensionCrashGuard.Verdict.Blame -> turnOff(verdict.id, ExtensionProblem.CRASHED, null)
            ExtensionCrashGuard.Verdict.TurnAllOff -> {
                store.isOn = false
                stoppedNote.createNewFile()
                return
            }
        }
        store.clearStaged()
        loadAll()
    }

    /** Reads what is installed, for the page. While extensions are off nothing has until now. */
    suspend fun refresh() = change { }

    suspend fun setOn(on: Boolean) = change {
        store.isOn = on
        stoppedNote.delete()
        val verified = if (on) verifyWaiting() else emptySet()
        withContext(Dispatchers.Main.immediate) { if (on) loadAll(verified) else running.keys.toList().forEach(::unload) }
    }

    suspend fun setEnabled(id: String, enabled: Boolean) = change {
        store.update(id) { it.copy(enabled = enabled, problem = null, problemDetail = null) }
        val verified = if (enabled) verifyWaiting() else emptySet()
        withContext(Dispatchers.Main.immediate) { if (enabled) loadAll(verified) else unload(id) }
    }

    suspend fun remove(id: String) = change {
        withContext(Dispatchers.Main.immediate) { unload(id) }
        store.remove(id)
    }

    /** Fetches and looks at an extension without running any of it. Throws [InstallException]. */
    suspend fun openLink(link: String): PendingInstall =
        open(site = Uri.parse(link.trim()).host) { out -> PackageDownloader().download(link, MAX_BYTES, out) }

    suspend fun openFile(source: Uri): PendingInstall = open(site = null) { out ->
        val input = app.contentResolver.openInputStream(source) ?: throw IOException("Can't be opened")
        input.use { it.copyAtMost(MAX_BYTES, out) }
    }

    private suspend fun open(site: String?, fill: (OutputStream) -> Unit): PendingInstall = withContext(Dispatchers.IO) {
        val staged = try {
            store.stage(fill)
        } catch (_: TooLargeException) {
            throw InstallException(InstallProblem.TOO_LARGE)
        } catch (failure: IOException) {
            throw InstallException(InstallProblem.UNREACHABLE, failure)
        } catch (failure: SecurityException) {
            throw InstallException(InstallProblem.UNREACHABLE, failure)
        }
        try {
            val item = ExtensionPackage.read(app, staged, BuildConfig.VERSION_CODE)
            val current = store.read().firstOrNull { it.id == item.id }
            if (current != null && current.signers != item.signers) throw InstallException(InstallProblem.OTHER_SIGNER)
            PendingInstall(item, current, site, staged)
        } catch (failure: Throwable) {
            staged.delete()
            throw failure
        }
    }

    suspend fun install(pending: PendingInstall) = change {
        withContext(Dispatchers.Main.immediate) { unload(pending.item.id) }
        try {
            store.install(pending.item, pending.staged)
        } catch (failure: Exception) {
            throw InstallException(InstallProblem.STORAGE, failure)
        } finally {
            // The new version, or the old one again if there was no room for it.
            val verified = verifyWaiting()
            withContext(Dispatchers.Main.immediate) { loadAll(verified) }
        }
    }

    /** The screen extensions were turned on from, which was there before anything was watching for one. */
    fun attach(screen: Context) {
        val current = generateSequence(screen) { (it as? ContextWrapper)?.baseContext }
            .firstNotNullOfOrNull { it as? Activity } ?: return
        activity = WeakReference(current)
    }

    fun discard(pending: PendingInstall) {
        pending.staged.delete()
    }

    /** [id] threw out of a call ReChord made to it. Turned off, or it would do so again. */
    fun fault(id: String, failure: Throwable) {
        AppDiagnostics.record("Extension failed", failure)
        scope.launch {
            change {
                turnOff(id, ExtensionProblem.CRASHED, failure)
                withContext(Dispatchers.Main.immediate) { unload(id) }
            }
        }
    }

    /** [id]'s player layout goes on screen, or off it. Main thread. */
    fun showing(id: String, shown: Boolean) {
        if (shown) drawing += id else drawing -= id
        noteDrawing(drawing.lastOrNull())
    }

    private fun noteDrawing(id: String?) {
        try {
            if (id != null) guard.drawing(id) else guard.notDrawing()
        } catch (failure: IOException) {
            // A full disk. Only the crash that may never come goes unexplained.
            AppDiagnostics.record("Extension's layout wasn't noted", failure)
        }
    }

    /** Finished even if the page that asked for it is closed: half a change would be worse than a late one. */
    private suspend fun change(block: suspend () -> Unit) = withContext(NonCancellable + Dispatchers.IO) {
        changes.withLock {
            try {
                block()
            } catch (failure: InstallException) {
                throw failure
            } catch (failure: IOException) {
                // Couldn't be saved. The page shows what is still so.
                AppDiagnostics.record("Extension change wasn't saved", failure)
            } finally {
                publish()
            }
        }
    }

    private fun publish() {
        _state.value = ExtensionsState(store.isOn, stoppedNote.exists(), store.read())
    }

    private val stoppedNote get() = File(app.noBackupFilesDir, "extensions/stopped")

    private fun turnOff(id: String, problem: ExtensionProblem, failure: Throwable?) {
        store.update(id) { it.copy(enabled = false, problem = problem, problemDetail = failure?.toString()?.take(500)) }
    }

    /** Verifies SHA-256 of waiting extensions off the main thread. */
    private fun verifyWaiting(): Set<String> {
        if (!store.isOn) return emptySet()
        val verified = HashSet<String>()
        for (item in store.read()) {
            if (!item.enabled || item.id in running || !item.runsOn(BuildConfig.VERSION_CODE)) continue
            val file = store.file(item)
            if (file.exists() && file.sha256() == item.sha256) {
                verified.add(item.id)
            } else {
                turnOff(item.id, ExtensionProblem.CHANGED, null)
            }
        }
        return verified
    }

    /** Starts every extension that should be running and isn't. Main thread. */
    private fun loadAll(preVerified: Set<String>? = null) {
        if (!store.isOn) return
        watchApp()
        val waiting = store.read().filter { it.enabled && it.id !in running && it.runsOn(BuildConfig.VERSION_CODE) }
        waiting.forEach { load(it, alreadyVerified = preVerified != null && it.id in preVerified) }
        // With no screen yet, the first one to come up starts this instead.
        if (waiting.isNotEmpty() && activity.get() != null) watchClosely()
    }

    /** A crash in the next few seconds counts against extensions. Main thread. */
    private fun watchClosely() {
        guard.opening()
        main.removeCallbacks(settled)
        main.postDelayed(settled, SETTLED_AFTER_MS)
    }

    private fun load(item: InstalledExtension, alreadyVerified: Boolean = false) {
        val file = store.file(item)
        if (!alreadyVerified && (!file.exists() || file.sha256() != item.sha256)) {
            turnOff(item.id, ExtensionProblem.CHANGED, null)
            return
        }
        guard.whileLoading(item.id) {
            var host: ExtensionHostImpl? = null
            try {
                val loader = loaders.getOrPut(item.sha256) { ExtensionClassLoader(file, app.classLoader) }
                val resources = app.resourcesOf(file, item.id)
                host = ExtensionHostImpl(
                    id = item.id,
                    application = app,
                    engine = hooks,
                    currentActivity = { activity.get() },
                    contextOver = { base -> ExtensionContext(base, resources, loader) },
                    dataDir = store.dataDir(item.id),
                    build = item.sha256,
                )
                val extension = loader.loadClass(item.entry).getDeclaredConstructor().newInstance() as RechordExtension
                extension.onLoad(host)
                running = running + (item.id to Running(extension, loader, host))
            } catch (failure: Throwable) {
                host?.close()
                AppDiagnostics.record("Extension didn't start", failure)
                turnOff(item.id, ExtensionProblem.FAILED, failure)
            }
        }
    }

    /** Main thread. Its classes stay in memory until the app is next started, but nothing calls them any more. */
    private fun unload(id: String) {
        val extension = running[id] ?: return
        running = running - id
        runCatching { extension.extension.onUnload() }
            .onFailure { AppDiagnostics.record("Extension didn't stop cleanly", it) }
        extension.host.close()
    }

    /** Once, and only when there is something to watch for. */
    private fun watchApp() {
        if (watching) return
        watching = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var opened = false
            private val visible = HashSet<Activity>()

            override fun onActivityCreated(created: Activity, savedInstanceState: Bundle?) {
                activity = WeakReference(created)
                if (opened || running.isEmpty()) return
                opened = true
                watchClosely()
            }

            override fun onActivityResumed(resumed: Activity) {
                activity = WeakReference(resumed)
            }

            override fun onActivityDestroyed(destroyed: Activity) {
                if (activity.get() === destroyed) activity.clear()
            }

            override fun onActivityStarted(started: Activity) {
                visible += started
                drawing.lastOrNull()?.let(::noteDrawing)
            }

            override fun onActivityPaused(activity: Activity) = Unit

            /** Being closed from the recent apps isn't a crash, but older versions of Android can't tell. */
            override fun onActivityStopped(stopped: Activity) {
                visible -= stopped
                if (visible.isEmpty() && drawing.isNotEmpty()) noteDrawing(null)
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            runCatching {
                val id = culprit(failure)
                if (id != null) {
                    turnOff(id, ExtensionProblem.CRASHED, failure)
                    guard.forgive()
                } else if (thread !== Looper.getMainLooper().thread) {
                    // Layouts are drawn on the main thread, so this wasn't the one on screen.
                    guard.notDrawing()
                }
            }
            previous?.uncaughtException(thread, failure)
        }
    }

    /** The extension whose code is nearest to where [failure] was thrown, if any is on the stack at all. */
    private fun culprit(failure: Throwable): String? =
        generateSequence(failure) { it.cause }.take(10)
            .flatMap { it.stackTrace.asSequence() }
            .firstNotNullOfOrNull { frame ->
                running.entries.firstOrNull { it.value.loader.owns(frame.className) }?.key
            }

    private fun lastRunCrashed(): Boolean {
        // Older versions of Android don't say, so every start that was cut short counts there.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return true
        // WebView's helper processes are on the list too, and end after the app they belonged to.
        val last = runCatching {
            app.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(null, 0, 0)
                .firstOrNull { it.processName == app.applicationInfo.processName }?.reason
        }.getOrNull() ?: return true
        return last == ApplicationExitInfo.REASON_CRASH ||
            last == ApplicationExitInfo.REASON_CRASH_NATIVE ||
            last == ApplicationExitInfo.REASON_ANR ||
            last == ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
    }

    /** Lets go of what hooking needs to look up, tens of megabytes, once no more hooks are being made. */
    private class ReleasingHooks(private val engine: HookEngine) : MethodHooks by engine {
        private val release = Runnable(engine::releaseIndex)

        override fun intercept(method: Executable, interceptor: MethodInterceptor): AutoCloseable {
            main.removeCallbacks(release)
            try {
                return engine.intercept(method, interceptor)
            } finally {
                main.postDelayed(release, RELEASE_AFTER_MS)
            }
        }
    }

    const val MAX_BYTES = 64L * 1024 * 1024
    private const val SETTLED_AFTER_MS = 10_000L
    private const val RELEASE_AFTER_MS = 3_000L
}
