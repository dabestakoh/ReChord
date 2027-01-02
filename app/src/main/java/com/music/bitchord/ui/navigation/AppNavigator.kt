package com.music.bitchord.ui.navigation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.ui.screens.settings.SettingsCategory
import com.music.bitchord.ui.screens.settings.SettingsChoiceKind

/**
 * A page pushed over the tabs: Settings and every page under it, and the
 * handful of pages a tab opens that are not a release.
 *
 * Album, artist and playlist pages are not routes. They live on
 * [com.music.bitchord.ui.MainViewModel.detailStack], which loads them and
 * updates them in place, and [AppNavigator] interleaves the two stacks into
 * one — see [RouteEntry.detailDepth].
 */
sealed interface AppRoute {
    data object Settings : AppRoute
    data object AccountScrobbling : AppRoute
    data object Sources : AppRoute
    data object ListenTogether : AppRoute
    data object WearOs : AppRoute
    data object TvCompanion : AppRoute
    data object Equalizer : AppRoute

    /** Settings → Extensions. */
    data object Extensions : AppRoute

    /** A page one of them has added. */
    data class ExtensionPage(val extensionId: String, val pageId: String) : AppRoute
    data object Replay : AppRoute
    data object History : AppRoute
    data object Discord : AppRoute
    data object Spotify : AppRoute
    data object Downloads : AppRoute
    data object Explore : AppRoute
    data object Radio : AppRoute

    /** Settings → Backup and Restore → Google Drive backup. */
    data object DriveBackup : AppRoute

    /** Google Drive backup → which device this phone backs up or restores as. */
    data object DriveDevices : AppRoute

    /** A Library shelf's "Show all" — its own cards laid out again as a grid. */
    data class LibraryShowAll(val shelf: HomeShelf) : AppRoute

    /**
     * An artist page's "Show all" for one shelf. Not a page of its own: the
     * artist page draws the shelf in place, so this only records that it is
     * open — which is what lets an album opened from it come back to it.
     */
    data class ArtistShelf(val browseId: String, val shelf: HomeShelf) : AppRoute

    /** Find Your Mood's Show all: every mood and activity, as a grid. */
    data object Moods : AppRoute

    /** One category of Settings, opened from its row on the main Settings page. */
    data class SettingsSection(val category: SettingsCategory) : AppRoute

    /** A Settings choice with more options than its row can show, as a page. */
    data class SettingsChoice(val choice: SettingsChoiceKind) : AppRoute

    /** How an extension's player layout looks, by the key a choice of it is saved as. */
    data class LayoutAppearance(val layoutKey: String) : AppRoute

    /** The Equalizer's list of preset curves. */
    data object EqualizerPresets : AppRoute
}

/**
 * One route on the stack.
 *
 * @property id unique for the life of the process, so two visits to the same
 *   route never share saved state — see [AppDestination.key].
 * @property detailDepth how many release pages were open when this was pushed.
 *   Release pages above that number were opened from this route and sit over
 *   it; those at or below it were open before it and sit under it.
 */
data class RouteEntry(val id: Long, val route: AppRoute, val detailDepth: Int)

/**
 * The one back stack the whole app navigates by.
 *
 * Every page used to be a flag of its own, with a back handler per flag and
 * each handler guessing from the other flags whether its page was the one on
 * top. Two pages could be up at once, back could close the page underneath
 * the one on screen, and a flag no one remembered to clear survived a tab
 * switch and covered the tab. Here there is a single order instead: whatever
 * was opened last is on screen, and back undoes exactly that.
 *
 * Release pages stay on the view model's stack and are interleaved by depth
 * rather than copied in here, because that stack is also their data — pages
 * fill in, reload and are removed in place there.
 *
 * The order is per tab. Only the tab on screen has its trail on the stack;
 * [switchTab] sets it aside with its release pages (see [ReleasePages]) and
 * puts back the one the other tab was left with.
 */
@Stable
class AppNavigator(
    private val detailDepth: () -> Int,
    private val popDetail: () -> Boolean,
    private val clearDetails: () -> Unit,
    /** Sets the release pages at `from` up to `until` aside under a tab; none stay open. */
    private val parkDetails: (tab: Int, from: Int, until: Int) -> Unit = { _, _, _ -> clearDetails() },
    /** Opens the release pages set aside under a tab, in place of any open. */
    private val restoreDetails: (tab: Int) -> Unit = {},
    /** Forgets the release pages set aside under a tab, or under all of them for null. */
    private val dropParkedDetails: (tab: Int?) -> Unit = {},
) {
    private val stack = mutableStateListOf<RouteEntry>()

    /** The routes of every tab that is not on screen, by tab. */
    private val parked = mutableStateMapOf<Int, List<RouteEntry>>()

    /**
     * How many of the lowest routes and release pages on the stack were opened
     * for a listener or a mode since left. They stay up until they are walked
     * away from, but only what was opened over them is worth coming back to.
     */
    private var staleRoutes = 0
    private var stalePages = 0

    // Seeded from the clock rather than zero: page state is saved under these
    // ids, and that survives process death while this navigator does not, so a
    // fresh one counting from zero would hand a new page an old one's state.
    private var nextId = System.currentTimeMillis()

    /** Every route on the stack, bottom first. */
    val entries: List<RouteEntry> get() = stack

    /** [entries], and after them every route parked under another tab. */
    val allEntries: List<RouteEntry> get() = stack + parked.values.flatten()

    /** The route on screen, or null when a release page or the tab itself is. */
    fun visibleEntry(depth: Int = detailDepth()): RouteEntry? =
        stack.lastOrNull()?.takeIf { depth <= it.detailDepth }

    fun visibleRoute(depth: Int = detailDepth()): AppRoute? = visibleEntry(depth)?.route

    /** Whether [route] is anywhere on the stack, on screen or under something. */
    operator fun contains(route: AppRoute): Boolean = stack.any { it.route == route }

    /** Opens [route] over whatever is on screen. Already on screen, it stays put. */
    fun push(route: AppRoute) {
        val depth = detailDepth()
        if (visibleRoute(depth) == route) return
        stack += RouteEntry(nextId++, route, depth)
    }

    /**
     * Opens a path of routes, each over the one before — Settings and then one
     * of its pages, say. Skipped when the last of them is already on screen,
     * and starts from whichever of them is.
     */
    fun pushAll(vararg routes: AppRoute) {
        if (routes.isEmpty() || visibleRoute() == routes.last()) return
        routes.forEach(::push)
    }

    /**
     * One step back: the release page or route on top is closed. False when
     * nothing is pushed and the tab itself is what is on screen.
     */
    fun pop(): Boolean {
        val top = stack.lastOrNull()
        val popped = when {
            detailDepth() > (top?.detailDepth ?: 0) -> popDetail()
            top == null -> false
            else -> {
                stack.removeAt(stack.lastIndex)
                true
            }
        }
        staleRoutes = minOf(staleRoutes, stack.size)
        stalePages = minOf(stalePages, detailDepth())
        return popped
    }

    /** Back to the bare tab: every route and every release page closed. */
    fun clear() {
        stack.clear()
        clearDetails()
        staleRoutes = 0
        stalePages = 0
    }

    /**
     * Leaves the tab [from] for [to] and returns [to]. [to] comes back as it
     * was left, or bare when [fresh]; [fresh] on the tab already on screen
     * takes it back to its own first page.
     *
     * Settings and Downloads are about the app rather than the tab they were
     * opened over, so they and whatever was opened from them are closed on the
     * way out: a tab is never come back to with Settings covering it. So are
     * the pages [forgetTrails] left standing.
     */
    fun switchTab(from: Int, to: Int, fresh: Boolean = false): Int {
        if (from == to) {
            if (fresh) clear()
            return to
        }
        val cut = stack.indexOfFirst { it.route == AppRoute.Settings || it.route == AppRoute.Downloads }
        val routesEnd = if (cut < 0) stack.size else cut
        val pagesEnd = if (cut < 0) detailDepth() else stack[cut].detailDepth
        val left = stack.take(routesEnd).drop(staleRoutes)
            .map { it.copy(detailDepth = it.detailDepth - stalePages) }
        val arriving = parked.remove(to).orEmpty()
        stack.clear()
        parkDetails(from, stalePages, pagesEnd)
        parked[from] = left
        staleRoutes = 0
        stalePages = 0
        if (fresh) {
            dropParkedDetails(to)
        } else {
            restoreDetails(to)
            stack += arriving
        }
        return to
    }

    /**
     * Who is listening, or to what, has changed: forgets what every other tab
     * was left on, and what is open on this one too once it is left.
     */
    fun forgetTrails() {
        parked.clear()
        dropParkedDetails(null)
        staleRoutes = stack.size
        stalePages = detailDepth()
    }

    /**
     * Drops routes and release pages parked under inactive tabs to reclaim
     * memory under OS pressure, leaving the active tab on screen untouched.
     */
    fun trimParked() {
        parked.clear()
        dropParkedDetails(null)
    }

    /** Clears everything, then opens [routes] from the bare tab. */
    fun reset(vararg routes: AppRoute) {
        clear()
        routes.forEach(::push)
    }

    /**
     * Release pages can go without back being pressed — a playlist deleted
     * while its page is open, say. A route that counted them under it would
     * then hide the next release opened over it, so its count comes down with
     * the stack.
     */
    fun onDetailStackShrunk(depth: Int) {
        for (i in stack.indices) {
            val entry = stack[i]
            if (entry.detailDepth > depth) stack[i] = entry.copy(detailDepth = depth)
        }
        stalePages = minOf(stalePages, depth)
    }

    /**
     * One release page was taken out from anywhere in a trail — [tab]'s, or the
     * one on screen for null. Every route opened over it now has one fewer
     * page under it; unlike [onDetailStackShrunk] this says which routes those
     * are, so a page opened over one of them stays on top.
     */
    fun onPageRemoved(tab: Int?, index: Int) {
        fun RouteEntry.lowered() = if (detailDepth > index) copy(detailDepth = detailDepth - 1) else this
        if (tab == null) {
            for (i in stack.indices) stack[i] = stack[i].lowered()
            if (index < stalePages) stalePages -= 1
        } else {
            parked[tab]?.let { trail -> parked[tab] = trail.map { it.lowered() } }
        }
    }
}

/** What a tap on the Search tab does to its field. */
enum class SearchTap { KEEP, FOCUS, CLEAR_AND_FOCUS }

/**
 * Coming back to Search finds it as it was left, with the keyboard up only
 * when there is nothing there to read. Tapping it [again] first closes what is
 * open over the results, and then, on the results, starts a new search.
 */
fun searchTapFor(again: Boolean, wasAtRoot: Boolean, landsAtRoot: Boolean, queryBlank: Boolean): SearchTap = when {
    again && wasAtRoot -> SearchTap.CLEAR_AND_FOCUS
    !again && landsAtRoot && queryBlank -> SearchTap.FOCUS
    else -> SearchTap.KEEP
}

/** What fills the page area: the key the page switcher animates between. */
sealed interface AppDestination {
    /** Also what the page's saved state is held under while it is on the stack. */
    val key: String

    /** Combined stack depth used to distinguish push vs pop slide directions. */
    val depth: Int

    data class Tab(val index: Int) : AppDestination {
        override val key: String get() = "tab:$index"
        override val depth: Int get() = 0
    }

    class Route(val entry: RouteEntry, override val depth: Int = 1) : AppDestination {
        override val key: String get() = "route:${entry.id}"

        // Identity is strictly the slot key; depth only steers push/pop when
        // moving to a different slot, never to re-trigger a transition in place.
        override fun equals(other: Any?): Boolean = other is Route && other.entry.id == entry.id
        override fun hashCode(): Int = entry.id.hashCode()
    }

    /** Keyed by browse id alone, as the page's hoisted list state is. */
    class Release(val browseId: String, override val depth: Int = 1) : AppDestination {
        override val key: String get() = browseId

        override fun equals(other: Any?): Boolean = other is Release && other.browseId == browseId
        override fun hashCode(): Int = browseId.hashCode()
    }
}
