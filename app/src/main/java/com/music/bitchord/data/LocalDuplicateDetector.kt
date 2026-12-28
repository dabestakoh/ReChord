package com.music.bitchord.data

import androidx.compose.runtime.Immutable
import com.music.bitchord.data.model.Song
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Pure, stateless duplicate audio file detector for Local Music scans.
 *
 * Groups physical local files by normalized `(title, artist)` and runtime proximity (`±2s`),
 * ranks copies from highest to lowest audio fidelity, and recommends keeping the top copy
 * while pre-selecting lower-quality copies for user review.
 */
internal object LocalDuplicateDetector {

    private const val MAX_DURATION_DELTA_SEC = 2
    private const val UNKNOWN_ARTIST_MAX_SIZE_RATIO_DELTA = 0.02
    private val WHITESPACE_REGEX = Regex("\\s+")

    private val LOSSLESS_TOKENS = setOf(
        "flac", "alac", "apple lossless", "wav", "wave", "aiff", "aif", "aifc",
        "pcm", "dsd", "dsf", "dff", "wv", "wavpack", "ape", "tta", "tak",
    )

    private val LOSSY_TOKENS = setOf(
        "opus", "aac", "mp4a", "mp3", "mpeg", "ogg", "oga", "vorbis", "wma", "mpc", "amr",
    )

    private val UNKNOWN_ARTIST_PLACEHOLDERS = setOf(
        "",
        "unknown artist",
        "<unknown>",
        "unknown",
        "null",
    )

    @Immutable
    data class DuplicateGroup(
        val signature: String,
        val title: String,
        val artist: String,
        val recommendedKeep: Song,
        val duplicates: List<Song>,
    ) {
        val allCopies: List<Song> get() = listOf(recommendedKeep) + duplicates
        val reclaimableBytes: Long
            get() = duplicates.sumOf { it.normalizedFileSizeBytes() ?: 0L }
    }

    data class DeletionPlan(
        val songsToDelete: List<Song>,
        val survivorReplacements: List<Pair<Song, Song>>,
    )

    private data class Candidate(
        val song: Song,
        val stableKey: String,
        val physicalIdentity: String,
        val normTitle: String,
        val normArtist: String,
        val normAlbum: String,
        val artistUnknown: Boolean,
        val durationSec: Int?,
        val sizeBytes: Long?,
    )

    /**
     * Finds duplicate groups among [songs], excluding split `.cue` virtual tracks,
     * self-duplicate URIs/paths, and any group whose exact [DuplicateGroup.signature]
     * is present in [dismissedSignatures].
     */
    fun findDuplicates(
        songs: List<Song>,
        dismissedSignatures: Set<String> = emptySet(),
    ): List<DuplicateGroup> {
        if (songs.size < 2) return emptyList()

        val seenPhysical = HashSet<String>(songs.size)
        val seenStableKeys = HashSet<String>(songs.size)
        val buckets = LinkedHashMap<String, MutableList<Candidate>>()

        for (song in songs) {
            // Split .cue tracks share one multi-track container file and cannot be deleted individually.
            if (song.clipStartMs != null || song.clipEndMs != null) continue
            if (song.localUri.isNullOrBlank() && song.localPath.isNullOrBlank()) continue

            val stableKey = LocalLibraryIndex.songStableKey(song)
            val physicalId = canonicalPhysicalIdentity(song)
            if (!seenPhysical.add(physicalId) || !seenStableKeys.add(stableKey)) continue

            val normTitle = normalizeText(song.title)
            if (normTitle.isEmpty()) continue

            val normArtist = normalizeText(song.artist)
            val normAlbum = normalizeText(song.albumName)
            val unknownArtist = normArtist in UNKNOWN_ARTIST_PLACEHOLDERS

            val bucketKey = when {
                !unknownArtist -> "$normTitle\u0000$normArtist"
                normAlbum.isNotEmpty() -> "$normTitle\u0000\u0001album:$normAlbum"
                else -> "$normTitle\u0000\u0001untagged"
            }

            buckets.getOrPut(bucketKey) { ArrayList(2) }.add(
                Candidate(
                    song = song,
                    stableKey = stableKey,
                    physicalIdentity = physicalId,
                    normTitle = normTitle,
                    normArtist = normArtist,
                    normAlbum = normAlbum,
                    artistUnknown = unknownArtist,
                    durationSec = parseDurationSeconds(song.durationText)?.takeIf { it > 0 },
                    sizeBytes = song.normalizedFileSizeBytes(),
                ),
            )
        }

        val groups = ArrayList<DuplicateGroup>()
        for (bucket in buckets.values) {
            if (bucket.size < 2) continue
            // MediaStore populates missing ALBUM tags with the parent folder name (e.g. "CD1", "Download"),
            // so always require tight byte-size proximity whenever the artist is unknown.
            val requireTightSize = bucket.first().artistUnknown
            for (cluster in clusterCandidates(bucket, requireTightSize)) {
                if (cluster.size < 2) continue
                val allSongs = rankByQuality(cluster.map { it.song })
                val sig = signatureOf(allSongs)
                if (sig in dismissedSignatures) continue
                val keep = allSongs.first()
                groups.add(
                    DuplicateGroup(
                        signature = sig,
                        title = keep.title.trim().ifEmpty { keep.normalizedFilename() },
                        artist = keep.artist.trim(),
                        recommendedKeep = keep,
                        duplicates = allSongs.drop(1),
                    ),
                )
            }
        }

        return groups.sortedWith(
            compareByDescending<DuplicateGroup> { it.reclaimableBytes }
                .thenBy { it.title.lowercase(Locale.ROOT) }
                .thenBy { it.signature },
        )
    }

    /**
     * Filters [groups] against currently indexed [liveLibrarySongs] so copies removed externally
     * while the dialog is open are dropped immediately, and any group left with < 2 live copies
     * is omitted.
     */
    fun filterLiveGroups(
        groups: List<DuplicateGroup>,
        liveLibrarySongs: List<Song>,
    ): List<DuplicateGroup> {
        if (groups.isEmpty()) return emptyList()
        if (liveLibrarySongs.isEmpty()) return emptyList()
        val liveByKey = liveLibrarySongs.associateBy { LocalLibraryIndex.songStableKey(it) }
        val out = ArrayList<DuplicateGroup>(groups.size)
        for (g in groups) {
            val survivingCopies = rankByQuality(
                g.allCopies.mapNotNull { liveByKey[LocalLibraryIndex.songStableKey(it)] },
            )
            if (survivingCopies.size >= 2) {
                out.add(
                    DuplicateGroup(
                        signature = signatureOf(survivingCopies),
                        title = g.title,
                        artist = g.artist,
                        recommendedKeep = survivingCopies.first(),
                        duplicates = survivingCopies.drop(1),
                    ),
                )
            }
        }
        return out
    }

    /**
     * Reconciles checked song keys when [groups] updates, keeping any file the user explicitly
     * unchecked (`userUncheckedKeys`) or previously saw as kept (`previouslySeenKeys`) unchecked,
     * and pre-checking only newly discovered non-best copies.
     */
    fun reconcileCheckedKeys(
        groups: List<DuplicateGroup>,
        previousCheckedKeys: Set<String>,
        userUncheckedKeys: Set<String>,
        hadPriorState: Boolean,
        previouslySeenKeys: Set<String> = emptySet(),
    ): List<String> {
        val result = ArrayList<String>()
        for (g in groups) {
            val keepKey = LocalLibraryIndex.songStableKey(g.recommendedKeep)
            val groupKeys = g.allCopies.map { LocalLibraryIndex.songStableKey(it) }
            val checked = groupKeys.filter { key ->
                if (!hadPriorState) {
                    key != keepKey
                } else {
                    key in previousCheckedKeys ||
                        (key !in previouslySeenKeys && key !in userUncheckedKeys && key != keepKey)
                }
            }
            // Never allow reconciliation after an external removal to silently leave 0 survivors.
            val safeChecked = if (checked.size == groupKeys.size) {
                checked.filterNot { it == keepKey }
            } else {
                checked
            }
            result.addAll(safeChecked)
        }
        return result
    }

    /**
     * Builds the validated deletion list and `(deleted -> survivor)` playlist migration pairs
     * for [groups] and [checkedKeys]. Copies are ranked highest-quality first, so the first
     * unchecked copy in a group becomes the playlist survivor.
     */
    fun planDeletion(
        groups: List<DuplicateGroup>,
        checkedKeys: Set<String>,
    ): DeletionPlan {
        val toDelete = ArrayList<Song>()
        val replacements = ArrayList<Pair<Song, Song>>()
        for (g in groups) {
            val rankedCopies = g.allCopies
            val survivor = rankedCopies.firstOrNull { LocalLibraryIndex.songStableKey(it) !in checkedKeys }
            for (copy in rankedCopies) {
                if (LocalLibraryIndex.songStableKey(copy) in checkedKeys) {
                    toDelete.add(copy)
                    if (survivor != null) {
                        replacements.add(copy to survivor)
                    }
                }
            }
        }
        return DeletionPlan(songsToDelete = toDelete, survivorReplacements = replacements)
    }

    internal fun signatureOf(songs: Collection<Song>): String =
        songs.map { LocalLibraryIndex.songStableKey(it) }
            .sorted()
            .joinToString("\n")

    internal fun normalizeText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .trim()
            .replace(WHITESPACE_REGEX, " ")
    }

    internal fun canonicalPhysicalIdentity(song: Song): String {
        val path = song.localPath?.trim()?.takeIf { it.isNotEmpty() }
        if (path != null) {
            val normalizedSlashes = path.replace('\\', '/').trimEnd('/')
            val canonicalized = when {
                normalizedSlashes.startsWith("/sdcard/", ignoreCase = true) ->
                    "/storage/emulated/0/" + normalizedSlashes.substring("/sdcard/".length)
                else -> normalizedSlashes
            }
            return "path:" + canonicalized.lowercase(Locale.ROOT)
        }
        val uri = song.localUri?.trim()?.takeIf { it.isNotEmpty() }
        if (uri != null) {
            return "uri:$uri"
        }
        return "id:${song.videoId}"
    }

    private fun clusterCandidates(
        candidates: List<Candidate>,
        requireTightSize: Boolean,
    ): List<List<Candidate>> {
        val withDuration = ArrayList<Candidate>(candidates.size)
        val withoutDuration = ArrayList<Candidate>()
        for (c in candidates) {
            if (c.durationSec != null) withDuration.add(c) else withoutDuration.add(c)
        }

        val clusters = ArrayList<List<Candidate>>()

        if (withDuration.size >= 2) {
            val sorted = withDuration.sortedWith(
                compareBy<Candidate> { it.durationSec ?: 0 }
                    .thenBy { it.sizeBytes ?: 0L }
                    .thenBy { it.physicalIdentity },
            )
            val used = BooleanArray(sorted.size)
            for (i in sorted.indices) {
                if (used[i]) continue
                val anchor = sorted[i]
                val anchorDur = anchor.durationSec!!
                val group = ArrayList<Candidate>()
                group.add(anchor)
                used[i] = true
                for (j in (i + 1) until sorted.size) {
                    if (used[j]) continue
                    val next = sorted[j]
                    val nextDur = next.durationSec!!
                    if (nextDur - anchorDur > MAX_DURATION_DELTA_SEC) break
                    if (requireTightSize && !areSizesWithinRatio(anchor.sizeBytes, next.sizeBytes)) {
                        continue
                    }
                    group.add(next)
                    used[j] = true
                }
                if (group.size >= 2) clusters.add(group)
            }
        }

        if (withoutDuration.size >= 2) {
            // When duration is unknown/0, only group files that share an exact non-zero byte size.
            val byExactSize = LinkedHashMap<Long, MutableList<Candidate>>()
            for (c in withoutDuration) {
                val sz = c.sizeBytes?.takeIf { it > 0L } ?: continue
                byExactSize.getOrPut(sz) { ArrayList(2) }.add(c)
            }
            for (sameSize in byExactSize.values) {
                if (sameSize.size >= 2) clusters.add(sameSize)
            }
        }

        return clusters
    }

    private fun areSizesWithinRatio(a: Long?, b: Long?): Boolean {
        val sa = a?.takeIf { it > 0L } ?: return false
        val sb = b?.takeIf { it > 0L } ?: return false
        val diff = abs(sa - sb).toDouble()
        val denom = max(sa, sb).toDouble()
        return (diff / denom) <= UNKNOWN_ARTIST_MAX_SIZE_RATIO_DELTA
    }

    internal fun formatTier(song: Song): Int {
        val rawFormat = song.localFormat?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val ext = song.normalizedFilename().substringAfterLast('.', "").trim().lowercase(Locale.ROOT)

        if (rawFormat.isNotEmpty()) {
            if (rawFormat in LOSSLESS_TOKENS || LOSSLESS_TOKENS.any { it.length >= 3 && rawFormat.contains(it) }) {
                return 2
            }
            if (rawFormat in LOSSY_TOKENS || LOSSY_TOKENS.any { it.length >= 3 && rawFormat.contains(it) }) {
                return 1
            }
        }

        if (ext in LOSSLESS_TOKENS) return 2
        if (ext == "m4a") {
            // .m4a containers hold either ALAC or AAC; distinguish via bit depth + estimated bitrate when localFormat is unset.
            val bps = song.normalizedBitsPerSample() ?: 0
            val kbps = estimatedBitrateKbps(song) ?: 0
            return if (bps >= 16 && kbps >= 450) 2 else 1
        }
        if (ext in LOSSY_TOKENS) return 1
        return 0
    }

    internal fun estimatedBitrateKbps(song: Song): Int? {
        val bytes = song.normalizedFileSizeBytes() ?: return null
        val dur = parseDurationSeconds(song.durationText)?.takeIf { it > 0 } ?: return null
        val kbps = ((bytes * 8L) / dur / 1_000L).toInt()
        return kbps.takeIf { it in 8..50_000 }
    }

    internal fun displayFormatLabel(song: Song): String {
        val raw = song.localFormat?.trim()?.takeIf { it.isNotEmpty() }
        if (raw != null) return raw.uppercase(Locale.ROOT)
        val ext = song.normalizedFilename().substringAfterLast('.', "").trim()
        return if (ext.isNotEmpty() && ext.length <= 6) ext.uppercase(Locale.ROOT) else "AUDIO"
    }

    /** Formats a concise audio-quality summary line (e.g. `FLAC · 24-bit / 96 kHz` or `MP3 · 320 kbps`). */
    fun formatSpecsLabel(song: Song): String {
        val parts = ArrayList<String>(3)
        parts.add(displayFormatLabel(song))

        val bps = song.normalizedBitsPerSample()
        val sr = song.normalizedSampleRateHz()
        val tier = formatTier(song)
        if (tier >= 2 && (bps != null || sr != null)) {
            val srText = sr?.let { hz ->
                if (hz % 1_000 == 0) "${hz / 1_000} kHz"
                else String.format(Locale.US, "%.1f kHz", hz / 1_000.0)
            }
            val hiResPart = when {
                bps != null && srText != null -> "${bps}-bit / $srText"
                srText != null -> srText
                bps != null -> "${bps}-bit"
                else -> null
            }
            if (hiResPart != null) parts.add(hiResPart)
        } else {
            val kbps = estimatedBitrateKbps(song)
            if (kbps != null) {
                parts.add("$kbps kbps")
            } else if (sr != null) {
                val srText = if (sr % 1_000 == 0) "${sr / 1_000} kHz"
                else String.format(Locale.US, "%.1f kHz", sr / 1_000.0)
                parts.add(srText)
            }
        }
        return parts.joinToString(" · ")
    }

    /**
     * Ranks [songs] from highest to lowest audio quality using a strictly transitive total order
     * on probed specs, then deterministically inserts any unprobed lossless files by byte size
     * so ranking is 100% invariant to input scan order and never violates `TimSort` transitivity.
     */
    internal fun rankByQuality(songs: List<Song>): List<Song> {
        if (songs.size <= 1) return songs
        fun sizeOf(s: Song): Long = s.normalizedFileSizeBytes() ?: 0L
        val (unprobedLossless, probedOrLossy) = songs.partition { s ->
            formatTier(s) >= 2 &&
                (s.normalizedBitsPerSample() == null || s.normalizedSampleRateHz() == null)
        }
        val ranked = probedOrLossy.sortedWith(::compareProbedQualityDescending).toMutableList()
        if (unprobedLossless.isEmpty()) return ranked

        val sortedUnprobed = unprobedLossless.sortedWith(
            compareByDescending<Song> { sizeOf(it) }
                .thenByDescending { it.normalizedBitsPerSample() ?: 0 }
                .thenByDescending { it.normalizedSampleRateHz() ?: 0 }
                .thenBy { it.normalizedDateAddedSeconds() ?: Long.MAX_VALUE }
                .thenBy { it.localPath ?: it.localUri ?: it.videoId },
        )
        for (song in sortedUnprobed) {
            val songSize = sizeOf(song)
            val insertAt = ranked.indexOfFirst { existing ->
                formatTier(existing) < 2 ||
                    ((existing.normalizedBitsPerSample() ?: 0) <= 16 &&
                        (existing.normalizedSampleRateHz() ?: 0) <= 48_000 &&
                        songSize > sizeOf(existing))
            }
            ranked.add(if (insertAt < 0) ranked.size else insertAt, song)
        }
        return ranked
    }

    /** Strictly transitive total order over songs with known specs (or lossy files). */
    internal fun compareProbedQualityDescending(a: Song, b: Song): Int {
        val tierA = formatTier(a)
        val tierB = formatTier(b)
        val tierCmp = tierB.compareTo(tierA)
        if (tierCmp != 0) return tierCmp

        if (tierA >= 2) {
            val bpsCmp = (b.normalizedBitsPerSample() ?: 0).compareTo(a.normalizedBitsPerSample() ?: 0)
            if (bpsCmp != 0) return bpsCmp

            val srCmp = (b.normalizedSampleRateHz() ?: 0).compareTo(a.normalizedSampleRateHz() ?: 0)
            if (srCmp != 0) return srCmp

            val sizeCmp = (b.normalizedFileSizeBytes() ?: 0L).compareTo(a.normalizedFileSizeBytes() ?: 0L)
            if (sizeCmp != 0) return sizeCmp
        } else {
            val kbpsA = estimatedBitrateKbps(a) ?: 0
            val kbpsB = estimatedBitrateKbps(b) ?: 0
            val kbpsCmp = kbpsB.compareTo(kbpsA)
            if (kbpsCmp != 0) return kbpsCmp

            val sizeCmp = (b.normalizedFileSizeBytes() ?: 0L).compareTo(a.normalizedFileSizeBytes() ?: 0L)
            if (sizeCmp != 0) return sizeCmp

            val srCmp = (b.normalizedSampleRateHz() ?: 0).compareTo(a.normalizedSampleRateHz() ?: 0)
            if (srCmp != 0) return srCmp
        }

        val addedA = a.normalizedDateAddedSeconds() ?: Long.MAX_VALUE
        val addedB = b.normalizedDateAddedSeconds() ?: Long.MAX_VALUE
        val addedCmp = addedA.compareTo(addedB)
        if (addedCmp != 0) return addedCmp

        val idA = a.localPath ?: a.localUri ?: a.videoId
        val idB = b.localPath ?: b.localUri ?: b.videoId
        return idA.compareTo(idB)
    }
}
