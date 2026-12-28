package com.music.bitchord.data.aifilter

import com.music.bitchord.data.Http
import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.lyrics.LyricsTranslation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit

/**
 * Parsed AiSList index supporting:
 * - exact YouTube `@handles` (lowercased),
 * - compact `@handles` (punctuation/hyphens/underscores stripped, for artist-name & Topic-channel matching),
 * - `UC...` channel IDs.
 */
internal data class AiBlocklistIndex(
    val handles: Set<String> = emptySet(),
    val compactHandles: Set<String> = emptySet(),
    val channelIds: Set<String> = emptySet(),
) {
    val isEmpty: Boolean get() = handles.isEmpty() && channelIds.isEmpty()
    val totalCount: Int get() = handles.size + channelIds.size
}

/** Resolved uploader identity for a YouTube video (either `@handle` or `UC...` channel ID). */
internal data class UploaderIdentity(
    val handle: String = "",
    val channelId: String = "",
) {
    val isEmpty: Boolean get() = handle.isEmpty() && channelId.isEmpty()

    /** Canonical key stored in `uploader_cache.tsv` and allowlists. */
    fun toStorageKey(): String = when {
        handle.isNotEmpty() -> "@$handle"
        channelId.isNotEmpty() -> channelId
        else -> ""
    }

    companion object {
        val EMPTY = UploaderIdentity()

        fun fromStorageKey(raw: String): UploaderIdentity {
            val trimmed = raw.trim()
            return when {
                trimmed.startsWith("@") && trimmed.length > 1 ->
                    UploaderIdentity(handle = trimmed.substring(1).lowercase())
                AiMusicFilter.isYouTubeChannelId(trimmed) ->
                    UploaderIdentity(channelId = trimmed)
                else -> EMPTY
            }
        }
    }
}

/**
 * Clean-room AI music filter engine for ReChord.
 *
 * Combines:
 * 1. Dual-key matching (`@handle`, compact artist/handle matching, and `UC...` channel IDs)
 *    against the public AiSList dataset (CC BY-NC 4.0), enabling instant zero-network matches
 *    for Artist cards, Topic-channel songs, and `UC...` IDs, plus lightweight YouTube oEmbed
 *    lookup for `@handle` resolution.
 * 2. Personal "Not AI" allowlist overrides so listeners can immediately un-hide and un-badge
 *    false positives without disabling the filter.
 */
object AiMusicFilter {

    /** Master toggle; owned and persisted by `AppSettings`. Off by default. */
    val enabled = MutableStateFlow(false)

    /** Personal allowlist of normalized `@handle`, `UC...` channel ID, or `video:<id>` keys. */
    val allowlistedKeys = MutableStateFlow<Set<String>>(emptySet())

    private val _flaggedVideoIds = MutableStateFlow<Set<String>>(emptySet())
    /** Video IDs currently flagged as AI-generated (excluding allowlisted entries). Drives UI badges. */
    val flaggedVideoIds: StateFlow<Set<String>> = _flaggedVideoIds.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val listMutex = Mutex()
    private val cacheMutex = Mutex()
    private val oembedPermits = Semaphore(OEMBED_CONCURRENCY)
    private val json = Json { ignoreUnknownKeys = true }

    private val listHttpClient by lazy {
        Http.client.newBuilder()
            .callTimeout(LIST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }
    private val oembedHttpClient by lazy {
        Http.client.newBuilder()
            .callTimeout(OEMBED_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    @Volatile
    internal var index: AiBlocklistIndex = AiBlocklistIndex()

    @Volatile
    private var lastListCheckMs: Long = 0L

    @Volatile
    private var listSourceHash: Int = 0

    /** Cached videoId -> resolved [UploaderIdentity] (EMPTY when checked and no handle/channel found). */
    internal val uploaderCache = ConcurrentHashMap<String, UploaderIdentity>()

    /** Cached videoId -> known `UC...` channel IDs lifted from Song metadata. */
    private val knownChannelIds = ConcurrentHashMap<String, List<String>>()

    /** Cached videoId -> compact artist keys (`>= 5` alphanumeric chars) lifted from Song metadata. */
    private val knownArtistKeys = ConcurrentHashMap<String, List<String>>()

    @Volatile
    internal var uploaderFetcher: suspend (String) -> UploaderIdentity? = { fetchUploaderIdentity(it) }

    @Volatile
    internal var listLoaderOverride: (suspend () -> Unit)? = null

    private val cacheDir: File?
        get() = LyricsTranslation.cacheDir?.let { File(it, CACHE_DIR_NAME) }

    fun isFlagged(videoId: String?): Boolean =
        enabled.value && videoId != null && videoId in _flaggedVideoIds.value

    /**
     * Single write owner for the master toggle.
     * Turning OFF immediately clears visible badges; turning ON recomputes from
     * cache and warms the blocklist in the background.
     */
    fun setEnabled(value: Boolean) {
        enabled.value = value
        if (!value) {
            _flaggedVideoIds.value = emptySet()
            return
        }
        recomputeFlagged()
        warmUp()
    }

    /** Updates the personal allowlist and immediately recomputes flagged badges. */
    fun setAllowlist(keys: Set<String>) {
        allowlistedKeys.value = keys.mapNotNull(::normalizeAllowKey).toSet()
        recomputeFlagged()
    }

    /**
     * Returns the best allowlist keys for [videoId] (its resolved `@handle`, `UC...` channel IDs,
     * and compact artist keys, falling back to `video:<videoId>` if none are known).
     */
    fun allowKeysFor(
        videoId: String,
        channelIds: Collection<String> = emptyList(),
        artistNames: Collection<String> = emptyList(),
    ): Set<String> {
        val keys = LinkedHashSet<String>()
        uploaderCache[videoId]?.toStorageKey()?.takeIf { it.isNotEmpty() }?.let { keys += it }
        channelIds.filter(::isYouTubeChannelId).forEach { keys += it }
        knownChannelIds[videoId]?.filter(::isYouTubeChannelId)?.forEach { keys += it }
        extractCompactArtistKeys(artistNames).forEach { keys += "@$it" }
        knownArtistKeys[videoId]?.forEach { keys += "@$it" }
        if (keys.isEmpty() && isLikelyYouTubeVideoId(videoId)) {
            keys += "$VIDEO_KEY_PREFIX$videoId"
        }
        return keys
    }

    /** Preloads the cached blocklist and refreshes it in the background if stale. */
    fun warmUp() {
        if (!enabled.value) return
        scope.launch { runCatching { ensureListLoaded() } }
    }

    /** Clears in-memory lookup caches on low-memory callbacks without deleting disk state. */
    fun trimMemory() {
        knownChannelIds.clear()
        knownArtistKeys.clear()
        if (uploaderCache.size > MAX_MEMORY_UPLOADERS) {
            uploaderCache.clear()
            lastListCheckMs = 0L
        }
    }

    /**
     * Filters [items] when [enabled] is true.
     *
     * 1. Ensures the blocklist is loaded (retrying automatically if a previous fetch failed).
     * 2. Checks `channelIdsOf(item)` and compact `artistNamesOf(item)` immediately (zero network).
     * 3. Looks up remaining unknown valid YouTube video IDs via oEmbed up to [waitMs].
     * 4. Fails open on timeout/offline/non-YouTube IDs so valid music is never silently dropped.
     */
    suspend fun <T> filterList(
        items: List<T>,
        waitMs: Long = FILTER_WAIT_MS,
        videoIdOf: (T) -> String?,
        channelIdsOf: (T) -> List<String> = { emptyList() },
        artistNamesOf: (T) -> List<String> = { emptyList() },
    ): List<T> {
        if (!enabled.value || items.isEmpty()) return items
        recordMetadata(items, videoIdOf, channelIdsOf, artistNamesOf)

        val validIds = items.mapNotNull(videoIdOf).filter(::isLikelyYouTubeVideoId).distinct()
        if (waitMs > 0L) {
            val completed = withTimeoutOrNull(waitMs) {
                if (validIds.isNotEmpty()) resolveVideoIds(validIds) else ensureListLoaded()
                true
            } != null
            if (!completed && validIds.isNotEmpty()) {
                val remaining = validIds.filterNot { uploaderCache.containsKey(it) }
                if (remaining.isNotEmpty()) prefetchBadges(remaining)
            }
        } else {
            if (validIds.isNotEmpty()) prefetchBadges(validIds)
        }
        recomputeFlagged()

        val currentIndex = index
        val allow = allowlistedKeys.value
        val flagged = _flaggedVideoIds.value
        return items.filter { item ->
            val vid = videoIdOf(item)
            val channels = channelIdsOf(item).filter(::isYouTubeChannelId)
            val artistKeys = extractCompactArtistKeys(artistNamesOf(item))
            !isItemBlocked(vid, channels, artistKeys, currentIndex, allow, flagged)
        }
    }

    /** Background lookup for badges on unfiltered screens (Library, Playlists, Album, Artist). */
    fun prefetchBadges(
        videoIds: Collection<String>,
        channelIdsByVideo: Map<String, List<String>> = emptyMap(),
        artistNamesByVideo: Map<String, List<String>> = emptyMap(),
    ) {
        if (!enabled.value) return
        channelIdsByVideo.forEach { (vid, chs) ->
            val valid = chs.filter(::isYouTubeChannelId)
            if (valid.isNotEmpty()) knownChannelIds[vid] = valid
        }
        artistNamesByVideo.forEach { (vid, names) ->
            val keys = extractCompactArtistKeys(names)
            if (keys.isNotEmpty()) knownArtistKeys[vid] = keys
        }
        val validIds = videoIds.filter(::isLikelyYouTubeVideoId).distinct()
        if (validIds.isEmpty()) return
        scope.launch { runCatching { resolveVideoIds(validIds) } }
    }

    private fun <T> recordMetadata(
        items: List<T>,
        videoIdOf: (T) -> String?,
        channelIdsOf: (T) -> List<String>,
        artistNamesOf: (T) -> List<String>,
    ) {
        items.forEach { item ->
            val vid = videoIdOf(item) ?: return@forEach
            val validChannels = channelIdsOf(item).filter(::isYouTubeChannelId)
            if (validChannels.isNotEmpty()) knownChannelIds[vid] = validChannels
            val artistKeys = extractCompactArtistKeys(artistNamesOf(item))
            if (artistKeys.isNotEmpty()) knownArtistKeys[vid] = artistKeys
        }
    }

    private suspend fun resolveVideoIds(videoIds: Collection<String>) = withContext(Dispatchers.IO) {
        if (!enabled.value) return@withContext
        ensureListLoaded()
        if (!enabled.value) return@withContext
        val unknown = videoIds.filter { isLikelyYouTubeVideoId(it) && !uploaderCache.containsKey(it) }.distinct()
        if (unknown.isEmpty()) {
            recomputeFlagged()
            return@withContext
        }
        val resolved = ConcurrentLinkedQueue<Pair<String, UploaderIdentity>>()
        try {
            coroutineScope {
                unknown.map { id ->
                    async {
                        if (!enabled.value) return@async
                        val identity = oembedPermits.withPermit {
                            if (!enabled.value) null else uploaderFetcher(id)
                        }
                        if (identity != null) {
                            uploaderCache[id] = identity
                            resolved.add(id to identity)
                        }
                    }
                }.awaitAll()
            }
        } finally {
            // Persist any lookups that completed before a filterList timeout cancelled the batch.
            val batch = resolved.toList()
            if (batch.isNotEmpty()) {
                withContext(NonCancellable) {
                    cacheMutex.withLock { persistUploaderEntries(batch) }
                    recomputeFlagged()
                }
            }
        }
    }

    internal fun isItemBlocked(
        videoId: String?,
        channelIds: List<String>,
        artistKeys: List<String> = emptyList(),
        blocklist: AiBlocklistIndex,
        allowlist: Set<String>,
        flagged: Set<String>,
    ): Boolean {
        if (blocklist.isEmpty) return false
        if (videoId != null && "$VIDEO_KEY_PREFIX$videoId" in allowlist) return false

        val identity = videoId?.let { uploaderCache[it] }
        if (identity != null) {
            if (identity.handle.isNotEmpty() && "@${identity.handle}" in allowlist) return false
            if (identity.channelId.isNotEmpty() && identity.channelId in allowlist) return false
        }
        if (channelIds.any { it in allowlist }) return false
        if (artistKeys.any { "@$it" in allowlist }) return false

        if (videoId != null && videoId in flagged) return true
        if (channelIds.any { it in blocklist.channelIds }) return true
        if (artistKeys.any { it in blocklist.handles || it in blocklist.compactHandles }) return true
        if (identity != null) {
            if (identity.handle.isNotEmpty() && identity.handle in blocklist.handles) return true
            if (identity.channelId.isNotEmpty() && identity.channelId in blocklist.channelIds) return true
        }
        return false
    }

    internal fun recomputeFlagged() {
        val currentIndex = index
        if (!enabled.value || currentIndex.isEmpty) {
            _flaggedVideoIds.value = emptySet()
            return
        }
        val allow = allowlistedKeys.value
        val result = HashSet<String>()

        for ((vid, identity) in uploaderCache) {
            if ("$VIDEO_KEY_PREFIX$vid" in allow) continue
            if (identity.handle.isNotEmpty() && "@${identity.handle}" in allow) continue
            if (identity.channelId.isNotEmpty() && identity.channelId in allow) continue
            val hit = (identity.handle.isNotEmpty() && identity.handle in currentIndex.handles) ||
                (identity.channelId.isNotEmpty() && identity.channelId in currentIndex.channelIds)
            if (hit) result += vid
        }
        for ((vid, channels) in knownChannelIds) {
            if ("$VIDEO_KEY_PREFIX$vid" in allow) continue
            if (channels.any { it in allow }) continue
            if (channels.any { it in currentIndex.channelIds }) result += vid
        }
        for ((vid, keys) in knownArtistKeys) {
            if ("$VIDEO_KEY_PREFIX$vid" in allow) continue
            if (keys.any { "@$it" in allow }) continue
            if (keys.any { it in currentIndex.handles || it in currentIndex.compactHandles }) result += vid
        }
        _flaggedVideoIds.value = result
    }

    // ── Blocklist & disk cache ───────────────────────────────────────────

    private suspend fun ensureListLoaded() {
        listLoaderOverride?.let {
            it()
            return
        }
        listMutex.withLock {
        val now = System.currentTimeMillis()
        if (!index.isEmpty && lastListCheckMs != 0L && now - lastListCheckMs < LIST_TTL_MS) return@withLock
        if (lastListCheckMs == 0L) loadUploaderCacheFromDisk()

        val dir = cacheDir
        val listFile = dir?.let { File(it, LIST_FILE_NAME) }
        val etagFile = dir?.let { File(it, ETAG_FILE_NAME) }
        val savedText = listFile?.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
        val etagAgeOk = etagFile?.takeIf { it.isFile }?.let { now - it.lastModified() < LIST_TTL_MS } == true

        val resolvedText = if (savedText != null && etagAgeOk) {
            savedText
        } else {
            val savedEtag = if (savedText != null && etagFile?.isFile == true) {
                runCatching { etagFile.readText().trim() }.getOrNull()
            } else {
                null
            }
            when (val fetch = fetchRemoteBlocklist(savedEtag)) {
                is FetchResult.Updated -> {
                    listFile?.let { writeAtomically(it, fetch.body) }
                    etagFile?.let { writeAtomically(it, fetch.etag.orEmpty()) }
                    fetch.body
                }
                FetchResult.NotModified -> {
                    etagFile?.let { runCatching { it.setLastModified(now) } }
                    savedText
                }
                FetchResult.Failed -> savedText // Offline or error: keep saved copy, retry next time.
            }
        }

        if (resolvedText != null) {
            val hash = resolvedText.hashCode()
            if (hash != listSourceHash) {
                index = parseAiBlocklist(resolvedText)
                listSourceHash = hash
            }
            // Only stamp lastListCheckMs when we actually have a loaded blocklist;
            // a failed first download must retry on the next call instead of locking empty for 24h.
            if (!index.isEmpty) lastListCheckMs = now
        }
        recomputeFlagged()
        }
    }

    private sealed interface FetchResult {
        data class Updated(val body: String, val etag: String?) : FetchResult
        data object NotModified : FetchResult
        data object Failed : FetchResult
    }

    private fun fetchRemoteBlocklist(etag: String?): FetchResult = runCatching {
        val req = Request.Builder()
            .url(AISLIST_URL)
            .apply { if (!etag.isNullOrBlank()) header("If-None-Match", etag) }
            .build()
        listHttpClient.newCall(req).execute().use { resp ->
            when {
                resp.code == 304 -> FetchResult.NotModified
                resp.isSuccessful -> {
                    val body = resp.body?.string() ?: return@use FetchResult.Failed
                    if (body.length > MAX_LIST_CHARS) return@use FetchResult.Failed
                    FetchResult.Updated(body, resp.header("ETag"))
                }
                else -> FetchResult.Failed
            }
        }
    }.onFailure {
        TrackLog.w(TAG, "AI blocklist fetch failed: ${it.message}")
    }.getOrDefault(FetchResult.Failed)

    private fun fetchUploaderIdentity(videoId: String): UploaderIdentity? = runCatching {
        val req = Request.Builder()
            .url("https://www.youtube.com/oembed?format=json&url=https://www.youtube.com/watch?v=$videoId")
            .build()
        oembedHttpClient.newCall(req).execute().use { resp ->
            when {
                resp.isSuccessful -> {
                    val body = resp.body?.string() ?: return@use null
                    val authorUrl = json.parseToJsonElement(body)
                        .jsonObject["author_url"]?.jsonPrimitive?.contentOrNull
                    extractUploaderIdentity(authorUrl)
                }
                resp.code in PERMANENT_OEMBED_ERRORS -> UploaderIdentity.EMPTY
                else -> null
            }
        }
    }.getOrNull()

    private fun loadUploaderCacheFromDisk() {
        val file = cacheDir?.let { File(it, UPLOADERS_FILE_NAME) } ?: return
        if (!file.isFile) return
        runCatching {
            file.useLines { lines ->
                lines.forEach { line ->
                    val tab = line.indexOf('\t')
                    if (tab > 0) {
                        val vid = line.substring(0, tab)
                        val key = line.substring(tab + 1)
                        uploaderCache[vid] = UploaderIdentity.fromStorageKey(key)
                    }
                }
            }
        }
    }

    private fun persistUploaderEntries(entries: List<Pair<String, UploaderIdentity>>) {
        val dir = cacheDir ?: return
        runCatching {
            dir.mkdirs()
            val file = File(dir, UPLOADERS_FILE_NAME)
            if (uploaderCache.size > MAX_DISK_UPLOADERS) {
                val trimmed = uploaderCache.entries.take(MAX_DISK_UPLOADERS)
                    .joinToString("\n") { (k, v) -> "$k\t${v.toStorageKey()}" } + "\n"
                writeAtomically(file, trimmed)
            } else {
                file.appendText(
                    entries.joinToString("") { (k, v) -> "$k\t${v.toStorageKey()}\n" },
                )
            }
        }
    }

    private fun writeAtomically(target: File, content: String) {
        runCatching {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(content)
            if (!tmp.renameTo(target)) {
                target.writeText(content)
                tmp.delete()
            }
        }
    }

    // ── Pure parsers (internal for unit tests) ───────────────────────────

    /** Parses AiSList text containing `@handle` and/or `UC...` channel ID entries. */
    internal fun parseAiBlocklist(raw: String): AiBlocklistIndex {
        val handles = HashSet<String>()
        val compactHandles = HashSet<String>()
        val channelIds = HashSet<String>()
        raw.lineSequence().forEach { line ->
            val token = line.trim()
            if (token.isEmpty() || token.startsWith("!") || token.startsWith("#")) return@forEach
            when {
                token.startsWith("@") && token.length > 1 -> {
                    val h = token.substring(1).lowercase()
                    handles += h
                    val compact = compactHandleKey(h)
                    if (compact.length >= MIN_COMPACT_NAME_LEN) compactHandles += compact
                }
                isYouTubeChannelId(token) ->
                    channelIds += token
            }
        }
        return AiBlocklistIndex(
            handles = handles,
            compactHandles = compactHandles,
            channelIds = channelIds,
        )
    }

    /** Strips spaces and punctuation, lowercasing to match handle-style identifiers. */
    internal fun compactHandleKey(raw: String): String =
        buildString(raw.length) {
            raw.forEach { ch -> if (ch.isLetterOrDigit()) append(ch.lowercaseChar()) }
        }

    /** Splits multi-part subtitles (`"Artist • 50K plays"`) and returns compact keys `>= 5` chars. */
    internal fun extractCompactArtistKeys(names: Collection<String>): List<String> {
        if (names.isEmpty()) return emptyList()
        val out = ArrayList<String>(names.size)
        names.forEach { raw ->
            raw.split('•', '·', '|').forEach { part ->
                val compact = compactHandleKey(part)
                if (compact.length >= MIN_COMPACT_NAME_LEN) out += compact
            }
        }
        return out
    }

    /** Extracts `@handle` or `/channel/UC...` from a YouTube oEmbed `author_url`. */
    internal fun extractUploaderIdentity(authorUrl: String?): UploaderIdentity {
        if (authorUrl.isNullOrBlank()) return UploaderIdentity.EMPTY
        val afterHandle = authorUrl.substringAfter("/@", "")
        if (afterHandle.isNotEmpty()) {
            val rawHandle = afterHandle.substringBefore('/').substringBefore('?')
            val decoded = runCatching { URLDecoder.decode(rawHandle, "UTF-8") }.getOrDefault(rawHandle)
            val normalized = decoded.trim().lowercase()
            if (normalized.isNotEmpty()) return UploaderIdentity(handle = normalized)
        }
        val afterChannel = authorUrl.substringAfter("/channel/", "")
        if (afterChannel.isNotEmpty()) {
            val candidate = afterChannel.substringBefore('/').substringBefore('?')
            if (isYouTubeChannelId(candidate)) return UploaderIdentity(channelId = candidate)
        }
        return UploaderIdentity.EMPTY
    }

    internal fun normalizeAllowKey(raw: String): String? {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("@") && trimmed.length > 1 -> "@${trimmed.substring(1).lowercase()}"
            isYouTubeChannelId(trimmed) -> trimmed
            trimmed.startsWith(VIDEO_KEY_PREFIX) && trimmed.length > VIDEO_KEY_PREFIX.length -> trimmed
            else -> null
        }
    }

    internal fun isLikelyYouTubeVideoId(id: String?): Boolean {
        if (id == null || id.length != 11) return false
        return id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }
    }

    internal fun isYouTubeChannelId(id: String?): Boolean {
        if (id == null || !id.startsWith("UC") || id.length != 24) return false
        return id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }
    }

    private const val TAG = "AiMusicFilter"
    private const val AISLIST_URL =
        "https://raw.githubusercontent.com/Override92/AiSList/main/AiSList/aislist_blocklist.txt"
    private const val CACHE_DIR_NAME = "ai_filter"
    private const val LIST_FILE_NAME = "blocklist.txt"
    private const val ETAG_FILE_NAME = "blocklist.etag"
    private const val UPLOADERS_FILE_NAME = "uploader_cache.tsv"
    private const val VIDEO_KEY_PREFIX = "video:"
    private const val MIN_COMPACT_NAME_LEN = 5
    private const val LIST_TTL_MS = 24L * 60 * 60 * 1000
    private const val LIST_TIMEOUT_MS = 120_000L
    private const val OEMBED_TIMEOUT_MS = 10_000L
    private const val FILTER_WAIT_MS = 6_000L
    private const val OEMBED_CONCURRENCY = 8
    private const val MAX_LIST_CHARS = 5_000_000
    private const val MAX_DISK_UPLOADERS = 5_000
    private const val MAX_MEMORY_UPLOADERS = 2_000
    private val PERMANENT_OEMBED_ERRORS = setOf(400, 401, 403, 404)
}
