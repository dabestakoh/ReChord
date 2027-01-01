package com.music.bitchord.data.sources.qobuz

import android.content.Context
import android.content.SharedPreferences
import com.music.bitchord.data.settings.LibraryViewType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Dedicated preferences store for Qobuz Library UI state (sort, view type, pinned items,
 * and opt-in Favorites auto-sync toggles) so `AppSettings.kt` stays under its line budget.
 */
object QobuzLibraryPrefs {
    private const val PREFS_NAME = "qobuz_library_prefs"
    private const val KEY_VIEW_TYPE = "qobuz_view_type"
    private const val KEY_SORT = "qobuz_sort"
    private const val KEY_PINNED_ITEMS = "qobuz_pinned_items"
    private const val KEY_AUTO_SYNC = "qobuz_favorites_auto_sync"
    private const val KEY_WIFI_ONLY = "qobuz_favorites_wifi_only"

    private val lock = Any()
    @Volatile
    private var prefs: SharedPreferences? = null

    private val _viewType = MutableStateFlow(LibraryViewType.GRID)
    val viewType: StateFlow<LibraryViewType> = _viewType.asStateFlow()

    private val _sort = MutableStateFlow(QobuzSort.QOBUZ_ORDER)
    val sort: StateFlow<QobuzSort> = _sort.asStateFlow()

    private val _pinnedItems = MutableStateFlow<Set<String>>(emptySet())
    val pinnedItems: StateFlow<Set<String>> = _pinnedItems.asStateFlow()

    /** Opt-in (OFF by default) to avoid unrequested background pings to Qobuz. */
    private val _autoSyncEnabled = MutableStateFlow(false)
    val autoSyncEnabled: StateFlow<Boolean> = _autoSyncEnabled.asStateFlow()

    private val _wifiOnly = MutableStateFlow(true)
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    fun ensureHydrated(context: Context) {
        if (prefs != null) return
        val appContext = context.applicationContext ?: context
        synchronized(lock) {
            if (prefs != null) return
            val sp = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            _viewType.value = when (sp.getString(KEY_VIEW_TYPE, null)) {
                LibraryViewType.LIST.name -> LibraryViewType.LIST
                else -> LibraryViewType.GRID
            }
            _sort.value = runCatching {
                QobuzSort.valueOf(sp.getString(KEY_SORT, QobuzSort.QOBUZ_ORDER.name) ?: QobuzSort.QOBUZ_ORDER.name)
            }.getOrDefault(QobuzSort.QOBUZ_ORDER)
            _pinnedItems.value = sp.getStringSet(KEY_PINNED_ITEMS, emptySet()).orEmpty().toSet()
            _autoSyncEnabled.value = sp.getBoolean(KEY_AUTO_SYNC, false)
            _wifiOnly.value = sp.getBoolean(KEY_WIFI_ONLY, true)
        }
    }

    fun setViewType(context: Context, value: LibraryViewType) {
        ensureHydrated(context)
        _viewType.value = value
        prefs?.edit()?.putString(KEY_VIEW_TYPE, value.name)?.apply()
    }

    fun setSort(context: Context, value: QobuzSort) {
        ensureHydrated(context)
        _sort.value = value
        prefs?.edit()?.putString(KEY_SORT, value.name)?.apply()
    }

    fun togglePinned(context: Context, itemKey: String) {
        if (itemKey.isBlank() || itemKey == QobuzLibraryItem.FAVORITE_TRACKS_ID) return
        ensureHydrated(context)
        val updated = _pinnedItems.value.toMutableSet()
        if (!updated.add(itemKey)) updated.remove(itemKey)
        val frozen = updated.toSet()
        _pinnedItems.value = frozen
        prefs?.edit()?.putStringSet(KEY_PINNED_ITEMS, frozen)?.apply()
    }

    fun setAutoSyncEnabled(context: Context, enabled: Boolean) {
        ensureHydrated(context)
        _autoSyncEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_AUTO_SYNC, enabled)?.apply()
    }

    fun setWifiOnly(context: Context, wifiOnly: Boolean) {
        ensureHydrated(context)
        _wifiOnly.value = wifiOnly
        prefs?.edit()?.putBoolean(KEY_WIFI_ONLY, wifiOnly)?.apply()
    }
}
