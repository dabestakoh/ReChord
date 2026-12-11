package com.music.bitchord.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.music.bitchord.R
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder
import java.util.Locale

/**
 * Pure parser and local-library matcher for standard audio playlist files:
 * `.m3u`, `.m3u8`, `.pls`, `.xspf`, `.wpl`, `.zpl`, and `.cue` (both multi-file
 * and single-file album `.cue` sheets with `INDEX 01 MM:SS:FF` timestamps).
 */
internal object PlaylistFileParser {

    data class Entry(
        val location: String,
        val title: String? = null,
        val artist: String? = null,
        val trackNumber: Int? = null,
        val clipStartMs: Long? = null,
        val clipEndMs: Long? = null,
    )

    data class ParsedPlaylist(
        val title: String?,
        val entries: List<Entry>,
    )

    data class MatchResult(
        val title: String,
        val matched: List<Song>,
        val totalEntries: Int,
    )

    /** Parses [content] using [fileName] extension hint or content sniffing. */
    fun parse(content: String, fileName: String? = null): ParsedPlaylist {
        val cleaned = content.removePrefix("\uFEFF")
        val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        val trimmed = cleaned.trimStart()
        return when {
            ext == "cue" || looksLikeCue(trimmed) -> parseCue(cleaned)
            ext == "pls" || trimmed.startsWith("[playlist]", ignoreCase = true) -> parsePls(cleaned)
            ext == "xspf" || trimmed.contains("<playlist", ignoreCase = true) -> parseXspf(cleaned)
            ext == "wpl" || ext == "zpl" || trimmed.contains("<smil", ignoreCase = true) -> parseWpl(cleaned)
            else -> parseM3u(cleaned)
        }
    }

    private fun looksLikeCue(trimmed: String): Boolean {
        val head = trimmed.take(512)
        return Regex("""(?mi)^\s*FILE\s+.+\s+(WAVE|MP3|AIFF|FLAC|BINARY|MOTOROLA)\s*$""").containsMatchIn(head) &&
            Regex("""(?mi)^\s*TRACK\s+\d+\s+AUDIO\b""").containsMatchIn(trimmed)
    }

    internal fun parseM3u(content: String): ParsedPlaylist {
        var playlistTitle: String? = null
        var pendingTitle: String? = null
        var pendingArtist: String? = null
        val entries = mutableListOf<Entry>()

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                when {
                    line.startsWith("#PLAYLIST:", ignoreCase = true) -> {
                        playlistTitle = line.substringAfter(':').trim().takeIf { it.isNotEmpty() }
                    }
                    line.startsWith("#EXTINF:", ignoreCase = true) -> {
                        val meta = line.substringAfter(',', "").trim()
                        if (meta.isNotEmpty()) {
                            val sep = meta.indexOf(" - ")
                            if (sep > 0) {
                                pendingArtist = meta.substring(0, sep).trim().takeIf { it.isNotEmpty() }
                                pendingTitle = meta.substring(sep + 3).trim().takeIf { it.isNotEmpty() }
                            } else {
                                pendingArtist = null
                                pendingTitle = meta
                            }
                        }
                    }
                }
                continue
            }
            entries += Entry(
                location = line,
                title = pendingTitle,
                artist = pendingArtist,
            )
            pendingTitle = null
            pendingArtist = null
        }
        return ParsedPlaylist(playlistTitle, entries)
    }

    internal fun parsePls(content: String): ParsedPlaylist {
        var playlistTitle: String? = null
        val files = HashMap<Int, String>()
        val titles = HashMap<Int, String>()

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";") || line.startsWith("[")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            val value = line.substring(eq + 1).trim()
            if (value.isEmpty()) continue
            when {
                key.equals("PlaylistName", ignoreCase = true) ||
                    key.equals("X-GNOME-Title", ignoreCase = true) -> playlistTitle = value
                key.startsWith("File", ignoreCase = true) -> {
                    key.substring(4).toIntOrNull()?.let { files[it] = value }
                }
                key.startsWith("Title", ignoreCase = true) -> {
                    key.substring(5).toIntOrNull()?.let { titles[it] = value }
                }
            }
        }
        val entries = files.entries.sortedBy { it.key }.map { (idx, loc) ->
            val rawTitle = titles[idx]
            val sep = rawTitle?.indexOf(" - ") ?: -1
            val artist = if (sep > 0) rawTitle?.substring(0, sep)?.trim()?.takeIf { it.isNotEmpty() } else null
            val title = if (sep > 0) rawTitle?.substring(sep + 3)?.trim()?.takeIf { it.isNotEmpty() } else rawTitle
            Entry(location = loc, title = title, artist = artist)
        }
        return ParsedPlaylist(playlistTitle, entries)
    }

    internal fun parseXspf(content: String): ParsedPlaylist {
        val beforeTrackList = content.substringBefore("<trackList", content)
        val playlistTitle = extractXmlTag(beforeTrackList, "title")
        val entries = mutableListOf<Entry>()
        val trackRegex = Regex("""(?is)<track\b[^>]*>(.*?)</track>""")
        for (match in trackRegex.findAll(content)) {
            val body = match.groupValues[1]
            val location = extractXmlTag(body, "location") ?: continue
            entries += Entry(
                location = location,
                title = extractXmlTag(body, "title"),
                artist = extractXmlTag(body, "creator"),
            )
        }
        return ParsedPlaylist(playlistTitle, entries)
    }

    internal fun parseWpl(content: String): ParsedPlaylist {
        val head = content.substringBefore("</head>", "")
        val playlistTitle = extractXmlTag(head, "title")
        val entries = mutableListOf<Entry>()
        val mediaRegex = Regex("""(?is)<media\b[^>]*\bsrc\s*=\s*(?:"([^"]+)"|'([^']+)')""")
        for (match in mediaRegex.findAll(content)) {
            val rawSrc = match.groupValues[1].ifEmpty { match.groupValues[2] }
            val src = decodeXmlEntities(rawSrc).trim()
            if (src.isNotEmpty()) entries += Entry(location = src)
        }
        return ParsedPlaylist(playlistTitle, entries)
    }

    private data class RawCueTrack(
        var file: String,
        val trackNumber: Int,
        var title: String? = null,
        var performer: String? = null,
        var index01Ms: Long? = null,
        var hasIndex01: Boolean = false,
    )

    internal fun parseCue(content: String): ParsedPlaylist {
        var albumTitle: String? = null
        var albumPerformer: String? = null
        var currentFile: String? = null
        var currentTrack: RawCueTrack? = null
        val tracks = mutableListOf<RawCueTrack>()

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("REM ", ignoreCase = true)) continue
            when {
                line.startsWith("FILE ", ignoreCase = true) -> {
                    val newFile = parseCueFileTarget(line)
                    val active = currentTrack
                    if (active != null && !active.hasIndex01 && newFile != null) {
                        // EAC "gaps appended" sheets place FILE between a track's INDEX 00 and INDEX 01.
                        active.file = newFile
                    } else if (active != null) {
                        tracks += active
                        currentTrack = null
                    }
                    currentFile = newFile
                }
                line.startsWith("TRACK ", ignoreCase = true) -> {
                    currentTrack?.let { tracks += it; currentTrack = null }
                    val parts = line.split(Regex("""\s+"""))
                    val num = parts.getOrNull(1)?.toIntOrNull()
                    val kind = parts.getOrNull(2)
                    if (num != null && kind.equals("AUDIO", ignoreCase = true) && currentFile != null) {
                        currentTrack = RawCueTrack(file = currentFile, trackNumber = num)
                    }
                }
                line.startsWith("TITLE ", ignoreCase = true) -> {
                    val value = unquoteCue(line.substring(6))
                    if (currentTrack != null) currentTrack.title = value
                    else if (albumTitle == null) albumTitle = value
                }
                line.startsWith("PERFORMER ", ignoreCase = true) -> {
                    val value = unquoteCue(line.substring(10))
                    if (currentTrack != null) currentTrack.performer = value
                    else if (albumPerformer == null) albumPerformer = value
                }
                line.startsWith("INDEX ", ignoreCase = true) -> {
                    val t = currentTrack ?: continue
                    val parts = line.split(Regex("""\s+"""))
                    val idxNum = parts.getOrNull(1)?.toIntOrNull()
                    val ts = parts.getOrNull(2)?.let(::parseCueTimestampMs)
                    if (ts != null) {
                        if (idxNum == 1) {
                            t.index01Ms = ts
                            t.hasIndex01 = true
                        } else if (idxNum == 0 && !t.hasIndex01 && t.index01Ms == null) {
                            t.index01Ms = ts
                        }
                    }
                }
            }
        }
        currentTrack?.let { tracks += it }

        // Count tracks per FILE to distinguish single-file album sheets from multi-file sheets.
        val countByFile = tracks.groupingBy { it.file.lowercase(Locale.ROOT) }.eachCount()
        val entries = tracks.mapIndexed { i, track ->
            val sharedFile = (countByFile[track.file.lowercase(Locale.ROOT)] ?: 0) > 1
            val nextSameFile = tracks.getOrNull(i + 1)
                ?.takeIf { it.file.equals(track.file, ignoreCase = true) }
            val startMs = if (sharedFile) (track.index01Ms ?: 0L) else null
            val endMs = if (sharedFile) nextSameFile?.index01Ms?.takeIf { it > (startMs ?: 0L) } else null
            Entry(
                location = track.file,
                title = track.title,
                artist = track.performer ?: albumPerformer,
                trackNumber = track.trackNumber,
                clipStartMs = startMs,
                clipEndMs = endMs,
            )
        }
        return ParsedPlaylist(albumTitle, entries)
    }

    internal fun parseCueTimestampMs(mmssff: String): Long? {
        val parts = mmssff.trim().split(':')
        if (parts.size != 3) return null
        val mm = parts[0].toLongOrNull() ?: return null
        val ss = parts[1].toLongOrNull() ?: return null
        val ff = parts[2].toLongOrNull() ?: return null
        if (mm < 0 || ss !in 0..59 || ff !in 0..74) return null
        return (mm * 60L + ss) * 1000L + (ff * 1000L) / 75L
    }

    private fun parseCueFileTarget(line: String): String? {
        val rest = line.substring(5).trim()
        if (rest.startsWith('"')) {
            val end = rest.indexOf('"', 1)
            if (end > 1) return rest.substring(1, end).trim()
        }
        return rest.substringBeforeLast(' ').trim().takeIf { it.isNotEmpty() }
    }

    private fun unquoteCue(raw: String): String? =
        raw.trim().removeSurrounding("\"").trim().takeIf { it.isNotEmpty() }

    private fun extractXmlTag(xml: String, tag: String): String? {
        val match = Regex("""(?is)<$tag\b[^>]*>(.*?)</$tag>""").find(xml) ?: return null
        return decodeXmlEntities(match.groupValues[1]).trim().takeIf { it.isNotEmpty() }
    }

    private fun decodeXmlEntities(raw: String): String = raw
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace(Regex("""&#x([0-9a-fA-F]+);""")) { m ->
            val cp = m.groupValues[1].toIntOrNull(16)
            if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
        }
        .replace(Regex("""&#(\d+);""")) { m ->
            val cp = m.groupValues[1].toIntOrNull()
            if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else m.value
        }
        .replace("&amp;", "&")

    /**
     * Resolves parsed playlist entries against [library] by exact/relative normalized path,
     * unique path suffix (3-segment, then 2-segment), unique filename, and title/artist fallback.
     * Single-file `.cue` tracks receive unique `videoId`s (`"<baseId>#cue:<track>"`) and
     * `clipStartMs`/`clipEndMs` bounds.
     */
    fun matchAgainstLibrary(
        parsed: ParsedPlaylist,
        library: List<Song>,
        fallbackTitle: String,
        playlistParentPath: String? = null,
    ): MatchResult {
        val byFullPath = HashMap<String, Song>(library.size)
        val bySuffix3 = HashMap<String, Song?>(library.size)
        val bySuffix2 = HashMap<String, Song?>(library.size)
        val byFileName = HashMap<String, Song?>(library.size)
        val byTitleArtist = HashMap<String, Song>(library.size)
        val byTitle = HashMap<String, Song?>(library.size)

        fun putUnique(map: HashMap<String, Song?>, key: String, song: Song) {
            if (!map.containsKey(key)) {
                map[key] = song
                return
            }
            val existing = map[key] ?: return
            val existingPath = normalizeLocation(existing.localPath ?: existing.localUri.orEmpty())
            val songPath = normalizeLocation(song.localPath ?: song.localUri.orEmpty())
            if (existing.videoId != song.videoId && existingPath != songPath) {
                map[key] = null
            }
        }

        for (song in library) {
            val normalizedPath = normalizeLocation(song.localPath ?: song.localUri.orEmpty())
            if (normalizedPath.isNotEmpty()) {
                val canonical = canonicalizeSegments(normalizedPath)
                if (canonical.isNotEmpty()) {
                    byFullPath.putIfAbsent(canonical, song)
                }
                val segs = normalizedPath.split('/').filter { it.isNotEmpty() }
                if (segs.size >= 3) {
                    putUnique(bySuffix3, "${segs[segs.size - 3]}/${segs[segs.size - 2]}/${segs.last()}", song)
                }
                if (segs.size >= 2) {
                    putUnique(bySuffix2, "${segs[segs.size - 2]}/${segs.last()}", song)
                }
                if (segs.isNotEmpty()) {
                    putUnique(byFileName, segs.last(), song)
                }
            }
            val normTitle = song.title.trim().lowercase(Locale.ROOT)
            val normArtist = song.artist.trim().lowercase(Locale.ROOT)
            if (normTitle.isNotEmpty()) {
                if (normArtist.isNotEmpty()) {
                    byTitleArtist.putIfAbsent("$normTitle|$normArtist", song)
                }
                putUnique(byTitle, normTitle, song)
            }
        }

        val normParent = playlistParentPath?.takeIf { it.isNotBlank() }?.let(::normalizeLocation)
        val matched = mutableListOf<Song>()
        val usedCueIds = HashSet<String>()
        parsed.entries.forEachIndexed { idx, entry ->
            val normLoc = normalizeLocation(entry.location)
            val directCanonical = canonicalizeSegments(normLoc)
            val resolvedRelative = if (normParent != null && !isAbsoluteNormalized(normLoc)) {
                canonicalizeSegments("$normParent/$normLoc")
            } else {
                null
            }
            val segs = (resolvedRelative ?: directCanonical).split('/').filter { it.isNotEmpty() }
            val hit = byFullPath[directCanonical]
                ?: resolvedRelative?.let { byFullPath[it] }
                ?: (if (segs.size >= 3) bySuffix3["${segs[segs.size - 3]}/${segs[segs.size - 2]}/${segs.last()}"] else null)
                ?: (if (segs.size >= 2) bySuffix2["${segs[segs.size - 2]}/${segs.last()}"] else null)
                ?: segs.lastOrNull()?.let { byFileName[it] }
                ?: run {
                    val t = entry.title?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    val a = entry.artist?.trim()?.lowercase(Locale.ROOT).orEmpty()
                    when {
                        t.isNotEmpty() && a.isNotEmpty() -> byTitleArtist["$t|$a"]
                        t.isNotEmpty() -> byTitle[t]
                        else -> null
                    }
                }
                ?: return@forEachIndexed

            if (entry.clipStartMs != null) {
                val trackNum = entry.trackNumber ?: (idx + 1)
                var uniqueId = "${hit.videoId}#cue:$trackNum"
                if (!usedCueIds.add(uniqueId)) {
                    uniqueId = "${hit.videoId}#cue:${trackNum}_$idx"
                    usedCueIds.add(uniqueId)
                }
                val clipDurationText = entry.clipEndMs
                    ?.let { end -> formatDurationMs((end - entry.clipStartMs).coerceAtLeast(0L)) }
                    ?: hit.durationText
                matched += hit.copy(
                    videoId = uniqueId,
                    title = entry.title ?: hit.title,
                    artist = entry.artist ?: hit.artist,
                    trackNumber = trackNum,
                    durationText = clipDurationText,
                    clipStartMs = entry.clipStartMs,
                    clipEndMs = entry.clipEndMs,
                )
            } else {
                matched += hit
            }
        }

        val title = parsed.title?.takeIf { it.isNotBlank() }
            ?: fallbackTitle.substringBeforeLast('.').takeIf { it.isNotBlank() }
            ?: "Imported Playlist"
        return MatchResult(title = title, matched = matched, totalEntries = parsed.entries.size)
    }

    private fun normalizeLocation(raw: String): String {
        var path = raw.trim()
        if (path.startsWith("file://", ignoreCase = true)) {
            path = path.removePrefix("file://").removePrefix("FILE://")
            path = runCatching { URLDecoder.decode(path.replace("+", "%2B"), "UTF-8") }.getOrDefault(path)
        }
        return path.replace('\\', '/').lowercase(Locale.ROOT)
    }

    private fun isAbsoluteNormalized(path: String): Boolean =
        path.startsWith("/") || (path.length >= 3 && path[1] == ':' && path[2] == '/')

    private fun canonicalizeSegments(normalized: String): String {
        val leadingSlash = normalized.startsWith("/")
        val out = ArrayList<String>()
        for (seg in normalized.split('/')) {
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> when {
                    out.isNotEmpty() && out.last() != ".." -> out.removeAt(out.lastIndex)
                    !leadingSlash -> out.add("..")
                }
                else -> out.add(seg)
            }
        }
        val joined = out.joinToString("/")
        return if (leadingSlash) "/$joined" else joined
    }

    private fun formatDurationMs(ms: Long): String {
        val totalSec = ms / 1000L
        val m = totalSec / 60L
        val s = totalSec % 60L
        return "%d:%02d".format(Locale.ROOT, m, s)
    }

    private const val MAX_PLAYLIST_BYTES = 4 * 1024 * 1024

    /** Extensions eligible for automatic scan-time playlist import (`.cue` is intentionally excluded). */
    val AUTO_IMPORT_PLAYLIST_EXTENSIONS: Set<String> = setOf("m3u", "m3u8", "pls", "xspf", "wpl")

    /**
     * Auto-imports discovered `.m3u/.m3u8/.pls/.xspf/.wpl` files into [OfflinePlaylists]
     * after a local scan completes. Skips `.cue` files, dismissed sources, and unchanged files.
     */
    suspend fun autoImportDiscovered(
        context: Context,
        playlistFiles: List<LocalMediaRepository.DiscoveredPlaylistFile>,
        library: List<Song>,
    ): Int = withContext(Dispatchers.IO) {
        if (playlistFiles.isEmpty() || library.isEmpty()) return@withContext 0
        var imported = 0
        for (item in playlistFiles) {
            val ext = item.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (ext !in AUTO_IMPORT_PLAYLIST_EXTENSIONS) continue
            val sourceKey = item.path ?: item.uri
            if (OfflinePlaylists.isSourceDismissed(sourceKey)) continue
            val existing = OfflinePlaylists.findBySource(sourceKey)
            if (existing != null && (existing.userModified || item.lastModifiedMs <= 0L || existing.sourceModifiedMs == item.lastModifiedMs)) {
                continue
            }
            val bytes = readBoundedPlaylistBytes(context, item.path, item.uri) ?: continue
            val content = decodePlaylistBytes(bytes)
            val parsed = parse(content, item.displayName)
            val parentDir = item.path?.replace('\\', '/')?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() }
            val result = matchAgainstLibrary(parsed, library, item.displayName, playlistParentPath = parentDir)
            if (result.matched.isEmpty()) continue
            if (OfflinePlaylists.upsertAutoImported(
                    sourceKey = sourceKey,
                    sourceModifiedMs = item.lastModifiedMs,
                    title = result.title,
                    songs = result.matched,
                ) != null
            ) {
                imported++
            }
        }
        imported
    }

    private fun readBoundedPlaylistBytes(context: Context, path: String?, uri: String): ByteArray? {
        val stream = runCatching {
            val f = path?.let(::File)?.takeIf { it.exists() && it.isFile && it.canRead() }
            if (f != null) {
                if (f.length() > MAX_PLAYLIST_BYTES) return null
                f.inputStream()
            } else {
                context.contentResolver.openInputStream(Uri.parse(uri))
            }
        }.getOrNull() ?: return null
        return runCatching {
            stream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > MAX_PLAYLIST_BYTES) return@use null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        }.getOrNull()
    }

    /** Serializes [songs] as standard UTF-8 `#EXTM3U` lines with `#EXTINF` metadata. */
    fun formatM3u8(songs: List<Song>): String = buildString {
        append("#EXTM3U\n")
        for (song in songs) {
            val location = song.localPath?.takeIf { it.isNotBlank() }
                ?: song.localUri?.takeIf { it.isNotBlank() }
                ?: continue
            val durationSec = parseDurationSeconds(song.durationText) ?: -1
            val artist = song.artist.replace('\n', ' ').replace('\r', ' ').trim()
            val title = song.title.replace('\n', ' ').replace('\r', ' ').trim()
            append("#EXTINF:").append(durationSec).append(',').append(artist).append(" - ").append(title).append('\n')
            append(location.replace('\n', ' ').replace('\r', ' ')).append('\n')
        }
    }

    /** Writes [songs] as UTF-8 `.m3u8` to a user-picked SAF document [uri]. */
    suspend fun exportToUri(context: Context, uri: Uri, songs: List<Song>): Boolean = withContext(Dispatchers.IO) {
        val payload = formatM3u8(songs)
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
                out.flush()
                true
            } ?: false
        }.getOrDefault(false)
    }

    private fun parseDurationSeconds(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val parts = text.trim().split(':').mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    internal fun decodePlaylistBytes(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        val utf8Decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        return try {
            utf8Decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (_: java.nio.charset.CharacterCodingException) {
            String(bytes, java.nio.charset.Charset.forName("windows-1252"))
        }
    }

    /** Reads [uri] on [Dispatchers.IO], matches against [LocalLibraryIndex.songs], and saves to [OfflinePlaylists]. */
    suspend fun importFromUri(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val fileName = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "Playlist"
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > MAX_PLAYLIST_BYTES) return@use null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        }.getOrNull() ?: return@withContext context.getString(R.string.import_playlist_failed)

        val content = decodePlaylistBytes(bytes)
        val parsed = parse(content, fileName)
        val result = matchAgainstLibrary(parsed, LocalLibraryIndex.songs.value, fileName)
        if (result.matched.isEmpty()) {
            return@withContext context.getString(R.string.import_playlist_empty, result.title)
        }
        val created = OfflinePlaylists.create(result.title, result.matched)
        context.getString(R.string.import_playlist_success, result.title, created.songs.size, result.totalEntries)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
