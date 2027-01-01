package com.music.bitchord.download

import android.os.SystemClock
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.music.bitchord.data.DebugLog as Log
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.music.bitchord.data.local.FastAudioTagReader
import com.music.bitchord.data.local.LocalLibraryIndex
import com.music.bitchord.data.ReChordStoreBridge
import com.music.bitchord.data.StartupGate
import com.music.bitchord.data.innertube.StreamResolver
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.durationMillis
import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.DownloadQuality
import com.music.bitchord.data.sources.MusicSource
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.data.sources.SourceResolver
import com.music.bitchord.data.sources.SourceStream
import com.music.bitchord.data.sources.StreamFormat
import com.music.bitchord.data.sources.TrackMatcher
import com.music.bitchord.playback.cache.AudioCache
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import uniffi.rechord_core.FfiKvWriteOp
import uniffi.rechord_core.StoreHandle
import java.io.OutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.Locale
import java.util.concurrent.TimeUnit


internal fun Downloads.scheduleRecoveryImpl(context: Context) {
    runCatching {
        val work = WorkManager.getInstance(context)
        work.enqueueUniqueWork(
            RECOVERY_WORK,
            // REPLACE resets a stale backoff left by a previous process.
            // KEEP would let a background start that Android refused keep
            // the work delayed after the app is visible and able to start
            // the download service again.
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<DownloadRecoveryWorker>()
                // Recovery starts a foreground service. Expedited work is
                // allowed to do that on Android 12+; ordinary background
                // work is not. If the expedited quota is exhausted, the
                // OS falls back rather than dropping the job.
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.SECONDS)
                .build(),
        )
        work.enqueueUniquePeriodicWork(
            RECOVERY_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DownloadRecoveryWorker>(15, TimeUnit.MINUTES).build(),
        )
    }.onFailure { Log.w(TAG, "could not schedule download recovery: ${it.message}") }
}

// ---- Asking -------------------------------------------------------------


internal fun Downloads.enqueueNowImpl(app: Context, song: Song, from: String?, origin: DownloadOrigin?) {
    enqueueBatchNow(app, listOf(song), from, origin)
}

/**
 * Enqueues [songs] in one batched pass: 1 saved-copy snapshot, 1 JSON persist/commit,
 * 1 [DownloadSession] update, 1 WorkManager schedule, and 1 `startForegroundService` call.
 *
 * Avoids the `O(N^2)` SharedPreferences/JSON serialization and IPC storm that crashed
 * large playlists (such as Spotify Liked Songs with thousands of tracks).
 */
internal fun Downloads.enqueueBatchNowImpl(
    app: Context,
    songs: List<Song>,
    from: String?,
    origin: DownloadOrigin?,
) {
    if (songs.isEmpty()) return
    if (!startupGate.awaitReady()) return
    val uniqueSongs = LinkedHashMap<String, Song>(songs.size)
    for (song in songs) uniqueSongs.putIfAbsent(song.videoId, song)

    val currentCopies = _savedCopies.value
    val displayNames = displayNamesByUri(currentCopies)
    val currentMetadata = _savedMetadata.value
    val wifiAllowed = AppSettings.downloadsAllowedNow

    val wifiRefused = ArrayList<Song>()
    val candidates = ArrayList<Song>(uniqueSongs.size)

    for (song in uniqueSongs.values) {
        val id = song.videoId
        val targetFolder = targetFolderFor(song, origin)
        // A track already on disk in any folder under the active storage location is never
        // re-downloaded; if it matched under a different YouTube ID, alias it directly.
        val existing = existingCopy(
            song = song,
            preferredFolder = targetFolder,
            copies = currentCopies,
            metadata = currentMetadata,
        ) { DownloadStore.exists(app, it.toUri(), displayNames[it]) }
        if (existing != null) {
            adoptExistingCopy(song, existing, origin)
            continue
        }
        // A copy straight out of the song cache spends no data, so the Wi-Fi
        // rule has nothing to say about it.
        if (!wifiAllowed && !servableFromCache(id)) {
            val inFlight = _active.value[id]
            if (inFlight !is DownloadState.Queued && inFlight !is DownloadState.Running) {
                wifiRefused.add(song)
            }
            continue
        }
        candidates.add(song)
    }

    if (wifiRefused.isNotEmpty()) {
        DownloadSession.queuedBatch(wifiRefused, from, origin)
        failBatch(wifiRefused.map { it.videoId }, WIFI_ONLY_REFUSAL)
    }
    if (candidates.isEmpty()) return

    val newlyQueued = ArrayList<Song>(candidates.size)
    synchronized(lock) {
        for (song in candidates) {
            val id = song.videoId
            if (id in pending || id in running) continue
            pending[id] = Downloads.QueuedItem(song, origin)
            pendingJobs[id] = PendingDownload.from(song, from, origin)
            newlyQueued.add(song)
        }
        if (newlyQueued.isNotEmpty()) persistPendingLocked()
    }
    if (newlyQueued.isEmpty()) return

    _active.update { active ->
        val updated = LinkedHashMap<String, DownloadState>(active.size + newlyQueued.size)
        updated.putAll(active)
        for (song in newlyQueued) updated[song.videoId] = DownloadState.Queued
        updated
    }
    DownloadSession.queuedBatch(newlyQueued, from, origin)
    serviceStartRequestedAtMs = SystemClock.elapsedRealtime()
    scheduleRecovery(app)

    runCatching {
        ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java))
    }.onFailure {
        serviceStartRequestedAtMs = 0L
        Log.w(TAG, "could not start the download service: ${it.message}")
        val ids = newlyQueued.map { it.videoId }
        synchronized(lock) {
            for (id in ids) pending.remove(id)
        }
        failBatch(ids, "Downloads can't start right now")
    }
}

/**
 * Tracks asked for from the Cached songs folder, which are saved from the
 * cache's own complete copy when it holds one — see [AudioCache.completeCopyOf].
 *
 * Kept apart from every other download on purpose. Anywhere else the
 * listener is asking for the Download quality setting, which can be a
 * lossless file a source holds; from the folder they are asking for the
 * song they already have, and taking that copy is instant and works
 * offline. Any download still falls back to the cache when the network
 * route fails — see [prepare].
 */


/**
 * Drop [videoId] from the queue, or stop it if it is one of the ones
 * running.
 *
 * Dropping it from [running] is what makes this safe in the gap between a
 * track being dequeued and its job existing: a cancel landing in that
 * window finds no job to stop, but [onRunning] then finds the id it was
 * told to run is no longer wanted, and stops it on arrival.
 */
internal fun Downloads.cancelImpl(videoId: String) {
    val job = synchronized(lock) {
        pending.remove(videoId)
        if (videoId !in running) return@synchronized null
        running.remove(videoId)
    }
    job?.cancel()
    clear(videoId)
    // A download the user called off is not something they need reminding to
    // check on, so it leaves the manager rather than sitting in it as a
    // permanent "cancelled" row.
    DownloadSession.forget(videoId)
}

internal const val QOBUZ_DOWNLOAD_PACING_MS = 2_500L

/**
 * Limits batch downloads to 1 track at a time when Qobuz is active for downloads,
 * keeping account request patterns calm and downloader-like.
 */
internal fun batchWorkersFor(activeDownloadSources: List<MusicSource>): Int =
    if (activeDownloadSources.any { it.kind == SourceKind.QOBUZ }) 1 else Downloads.BATCH_WORKERS

/**
 * Fetch [songs] here and now, for a caller with no window to start
 * [DownloadService] from: Android refuses a background job that, so
 * [PlaylistSync] does the work inside the job itself instead.
 *
 * Claims the tracks in [running] rather than queueing them in [pending], so
 * the service can't pick up a track only to have it die with this job. They
 * still show in the manager, and [cancel] still stops them.
 *
 * Holds its caller until every track has settled, and cancelling the caller
 * abandons what is unfinished without trace.
 *
 * @return the ids nobody needs to come back to: saved, called off by the
 *   listener, or already in flight from a tap. A track that failed, or was
 *   never reached, is not among them.
 */
internal suspend fun Downloads.downloadNowImpl(
    context: Context,
    songs: List<Song>,
    from: String?,
    origin: DownloadOrigin? = null,
    handledOut: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet(),
    stillAllowed: () -> Boolean = { AppSettings.downloadsAllowedNow },
): Set<String> {
    val handled = handledOut
    val claimed = synchronized(lock) {
        songs.filter { song ->
            val id = song.videoId
            if (id in pending || id in running) {
                // Do not mark an in-flight download from elsewhere as handled:
                // if it fails later, PlaylistSync must retry it on the next check.
                false
            } else {
                running[id] = null
                true
            }
        }
    }
    claimed.forEach { song ->
        _active.update { it + (song.videoId to DownloadState.Queued) }
        DownloadSession.queued(song, from, origin)
    }
    val workers = batchWorkersFor(SourceRegistry.activeForDownload())
    val qobuzPaced = workers == 1
    val slots = Semaphore(workers)
    val remaining = AtomicInteger(claimed.size)
    try {
        coroutineScope {
            claimed.forEach { song ->
                launch {
                    slots.withPermit {
                        val id = song.videoId
                        if (synchronized(lock) { id !in running }) {
                            remaining.decrementAndGet()
                            handled += id
                            return@withPermit
                        }
                        if (!stillAllowed()) {
                            remaining.decrementAndGet()
                            return@withPermit
                        }
                        val job = launch { run(context, song, origin) }
                        onRunning(id, job)
                        job.join()
                        val calledOff = synchronized(lock) { id !in running }
                        if (calledOff || id in _saved.value) handled += id
                        if (qobuzPaced && remaining.decrementAndGet() > 0 && stillAllowed()) {
                            delay(QOBUZ_DOWNLOAD_PACING_MS)
                        }
                    }
                }
            }
        }
    } finally {
        claimed.forEach { song ->
            val id = song.videoId
            onIdle(id)
            val state = _active.value[id]
            if (state is DownloadState.Queued || state is DownloadState.Running) {
                clear(id)
                DownloadSession.forget(id)
            }
        }
    }
    return handled
}

// ---- The record ---------------------------------------------------------


/**
 * The next track to fetch, or null when the queue is empty.
 *
 * Claims it as running under the same lock that removed it, so there is no
 * instant where a track is in neither the queue nor the running slot and a
 * [cancel] for it would quietly do nothing.
 */
internal fun Downloads.takeNextImpl(): Downloads.QueuedItem? = synchronized(lock) {
    val entry = pending.entries.firstOrNull() ?: return null
    pending.remove(entry.key)
    running[entry.key] = null
    entry.value
}

/** Attach the job fetching [videoId], unless it has been cancelled meanwhile. */
internal fun Downloads.onRunningImpl(videoId: String, job: Job) {
    val cancelled = synchronized(lock) {
        if (videoId !in running) return@synchronized true
        running[videoId] = job
        false
    }
    if (cancelled) job.cancel()
}

/** [videoId] is finished, one way or another, and no longer holds a worker. */
internal fun Downloads.onIdleImpl(videoId: String) {
    synchronized(lock) { running.remove(videoId) }
}

/** Whether anything is still queued or in flight — see [DownloadService]'s workers. */
internal fun Downloads.busyImpl(): Boolean = synchronized(lock) { pending.isNotEmpty() || running.isNotEmpty() }

/**
 * The service is gone, so nothing is running any more.
 *
 * Distinct from [onIdle], which is one worker reporting one finished track.
 * This is the whole drain going away at once — every claim in [running] is
 * void, and leaving one behind would have [enqueue] refuse that track
 * forever as already in flight.
 *
 * A track with a durable job is put back in the queue rather than declared
 * failed: a service can be destroyed by the system while the process stays
 * alive, and until the platform takes the process too the next start must
 * be able to drain that work. Its row stays queued and recovery is
 * scheduled; discarding the journal here would make a normal shutdown
 * indistinguishable from a completed download. Work without a durable job
 * (see [downloadNow]) has nowhere to be restored from and is reported as
 * interrupted as before.
 */
internal fun Downloads.onStoppedImpl(context: Context) {
    val (recoverable, abandoned) = synchronized(lock) {
        val ids = LinkedHashSet(pending.keys)
        ids += running.keys
        pending.clear()
        running.clear()
        // Restore the queue in the journal's order. pendingJobs is a
        // LinkedHashMap and survives both this call and process death, so
        // the restarted drain picks up where this one stopped rather than
        // in whatever order the old workers happened to be holding.
        val durable = recoverableDownloads(ids, pendingJobs)
        durable.forEach { job -> pending[job.videoId] = Downloads.QueuedItem(job.toSong(), job.origin) }
        durable to (ids - durable.map { it.videoId }.toSet())
    }
    if (recoverable.isNotEmpty()) {
        recoverable.forEach { job ->
            _active.update { it + (job.videoId to DownloadState.Queued) }
            DownloadSession.queued(job.toSong(), job.from, job.origin)
        }
        scheduleRecovery(context.applicationContext)
        Log.d(TAG, "kept ${recoverable.size} interrupted download(s) for recovery")
    }
    abandoned.forEach { fail(it, "Download stopped — tap to retry") }
}

/**
 * Fetch one track, start to finish.
 *
 * Two halves, and the split is what lets a queue go at any speed: [prepare]
 * decides where the bytes come from and [transfer] moves them. Everything
 * that can go wrong past the point of reserving a destination has to
 * unreserve it — a cancelled or failed download must not leave a partial
 * file behind pretending to be a whole one, which is what
 * [DownloadStore.Pending] exists to make hard to get wrong.
 *
 * Pinned to [Dispatchers.IO] here rather than trusted to arrive on it.
 * Resolving a stream blocks on HTTP and runs YouTube's player JavaScript
 * through Rhino, and [DownloadService] drives this from a main-thread scope
 * so its notification work stays where it belongs — inheriting that would
 * put every network call in the resolve on the main thread, where they
 * don't fail loudly so much as fail *uniformly*: `NetworkOnMainThreadException`
 * is caught by the same per-client `runCatching` that exists to tolerate a
 * client being turned away, so every client appears to be refused and the
 * whole thing reads as a network outage.
 *
 * Several of these run at once — see [DownloadService]. Nothing in here is
 * shared between them but the two state flows, and both are written through
 * atomic updates for exactly that reason.
 */
internal suspend fun Downloads.runImpl(
    context: Context,
    song: Song,
    origin: DownloadOrigin? = null,
) = withContext(Dispatchers.IO) {
    val id = song.videoId
    _active.update { it + (id to DownloadState.Running(0f)) }
    DownloadSession.running(id, 0f)

    try {
        val plan = prepare(context, song, origin)
        DownloadSession.retitle(id, plan.track)
        transfer(context, song, plan, origin)
    } catch (e: CancellationException) {
        if (serviceAlive || synchronized(lock) { id !in pendingJobs }) clear(id)
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "download failed for $id: ${e.message}", e)
        fail(id, e.friendly())
    }
}

internal suspend fun Downloads.prepareImpl(
    context: Context,
    song: Song,
    origin: DownloadOrigin? = null,
): Downloads.Prepared = withContext(Dispatchers.IO) {
    val track = song
    val quality = AppSettings.downloadQuality.value
    val targetFolder = targetFolderFor(track, origin)

    // Record-first duplicate check: never re-download a song that already has a valid copy
    // anywhere under the active storage location (same ID or same recording).
    val currentCopies = _savedCopies.value
    val displayNames = displayNamesByUri(currentCopies)
    existingCopy(
        song = song,
        preferredFolder = targetFolder,
        copies = currentCopies,
        metadata = _savedMetadata.value,
    ) { DownloadStore.exists(context, it.toUri(), displayNames[it]) }?.let { match ->
        return@withContext Downloads.Prepared(
            videoId = song.videoId,
            track = track,
            route = null,
            alreadyAt = match.copy.uri.toUri(),
            alreadyFolder = match.copy.relativeFolder,
            alreadyFormat = _savedMetadata.value[match.matchedVideoId]?.downloadFormat,
            alreadyArtwork = _savedMetadata.value[match.matchedVideoId]?.thumbnailUrl,
            alreadySameVideoId = match.sameVideoId,
            alreadyDisplayName = match.copy.displayName,
        )
    }

    LOSSLESS_EXTENSIONS.firstNotNullOfOrNull { extension ->
        val targetPath = DownloadStore.pathFor(
            song = track,
            extension = extension,
            explicitAlbumArtist = track.localAlbumArtist,
            playlistTitle = origin?.takeIf { it.isPlaylist }?.title,
            trackNumber = track.trackNumber,
            isPlaylist = origin?.isPlaylist == true,
        )
        DownloadStore.existing(context, targetPath.fileName, targetPath.relativeFolder)
    }?.takeIf { uri -> isOwnedDownload(song.videoId, uri.toString(), _saved.value, _savedCopies.value) }?.let { uri ->
        return@withContext Downloads.Prepared(song.videoId, track, route = null, alreadyAt = uri)
    }

    // Asked for from the Cached songs folder: the copy already on disk is
    // the answer, if it is whole. See [fromCache].
    if (fromCache.remove(song.videoId)) {
        AudioCache.completeCopyOf(song.videoId)?.let(::cachedRoute)?.let { route ->
            Log.d(TAG, "downloading ${song.videoId} from the song cache as .${route.extension}")
            return@withContext Downloads.Prepared(song.videoId, track, route = route, alreadyAt = null)
        }
    }
    val route = try {
        routeFor(context, track, quality)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // No connection, or nothing would resolve. A complete copy in the
        // song cache is still the song, and better saved than refused.
        AudioCache.completeCopyOf(song.videoId)?.let(::cachedRoute)
            ?.also { Log.w(TAG, "${song.videoId} could not be fetched (${e.message}); saving the cached copy") }
            ?: throw e
    }
    Log.d(TAG, "downloading ${song.videoId} as .${route.extension} (${route.describe}, ${quality.label})")
    Downloads.Prepared(song.videoId, track, route = route, alreadyAt = null)
}


internal suspend fun Downloads.transfer(
    context: Context,
    song: Song,
    plan: Downloads.Prepared,
    origin: DownloadOrigin? = null,
) {
    val id = song.videoId
    val track = plan.track
    val targetFolder = targetFolderFor(track, origin)

    // Already there from a previous run or another folder — adopt it
    // rather than writing a second copy beside it. When the same videoId
    // already owns the copy, keep its original collection ownership intact.
    plan.alreadyAt?.let { uri ->
        if (!plan.alreadySameVideoId) {
            remember(
                asked = song,
                fetched = track,
                uri = uri,
                downloadFormat = plan.alreadyFormat,
                artworkUri = plan.alreadyArtwork,
                relativeFolder = plan.alreadyFolder ?: targetFolder,
                collectionId = origin?.collectionId,
                displayName = plan.alreadyDisplayName ?: DownloadStore.displayNameOf(context, uri),
            )
        }
        DownloadSession.done(id)
        clear(id)
        return
    }
    val route = plan.route ?: error("Nothing to download")

    var pending: DownloadStore.Pending? = null
    var lyrics: Deferred<LyricsTag.Embeddable?>? = null
    var artwork: Deferred<MediaTagger.Artwork?>? = null
    try {
        coroutineScope {
            // Started before the transfer rather than after it, so four lyric
            // services are being raced while the bytes are already moving. Done
            // after the commit instead, every download would pay the slowest of
            // them in dead time — and it is a *suspending* wait, so it would sit
            // in the one stretch of this function that has no way back: past the
            // commit, [pending] is null and a cancellation there would abandon a
            // finished file that nothing has recorded yet. Awaited below while
            // there is still a pending destination to abort.
            //
            // [LyricsTag.forTrack] is contracted not to throw for anything but
            // cancellation, and that contract is load-bearing here: this is a
            // plain child of the scope, so a failure inside it would cancel the
            // download it was only meant to decorate.
            // HLS has no tag container, but its private offline package has
            // sidecars for exactly the same lyrics and full-resolution cover.
            if (route.taggable && (route.offlineHls != null || MediaTagger.carriesTags(route.extension))) {
                lyrics = async { LyricsTag.forTrack(track) }
                artwork = async { MediaTagger.artworkFor(context, track) }
            }

            val rendered = DownloadStore.pathFor(
                song = track,
                extension = route.extension,
                explicitAlbumArtist = track.localAlbumArtist,
                playlistTitle = origin?.takeIf { it.isPlaylist }?.title,
                trackNumber = track.trackNumber,
                isPlaylist = origin?.isPlaylist == true,
            )
            val name = rendered.fileName
            val relativeFolder = rendered.relativeFolder
            val alreadyThere = DownloadStore.existing(context, name, relativeFolder)
            if (alreadyThere != null && isOwnedDownload(id, alreadyThere.toString(), _saved.value, _savedCopies.value)) {
                // Only this song's own earlier file may be adopted. Two
                // different recordings can sanitise to the same name.
                Log.d(TAG, "${rendered.relativePath} is already in Music; adopting it")
                remember(
                    song,
                    track,
                    alreadyThere,
                    relativeFolder = relativeFolder,
                    collectionId = origin?.collectionId,
                    displayName = DownloadStore.displayNameOf(context, alreadyThere),
                )
                DownloadSession.done(id)
                clear(id)
                return@coroutineScope
            }

            val manifest = route.offlineHls
            if (manifest != null) {
                val onSegment: (Long, Long) -> Unit = { written, total ->
                    val fraction = written.toFloat() / total
                    _active.update { it + (id to DownloadState.Running(fraction)) }
                    DownloadSession.running(id, fraction)
                }
                val savedUri = if (manifest.dash) {
                    OfflineDash.save(
                        context = context,
                        id = id,
                        url = manifest.url,
                        headers = manifest.headers,
                        onProgress = onSegment,
                        lyrics = lyrics?.await(),
                        artwork = artwork?.await(),
                    )
                } else {
                    OfflineHls.save(
                        context = context,
                        id = id,
                        url = manifest.url,
                        headers = manifest.headers,
                        onProgress = onSegment,
                        lyrics = lyrics?.await(),
                        artwork = artwork?.await(),
                    )
                }
                remember(
                    song,
                    track,
                    savedUri,
                    route.downloadFormat,
                    relativeFolder = "",
                    collectionId = origin?.collectionId,
                )
                DownloadSession.done(id)
                clear(id)
                Log.d(TAG, "saved offline ${if (manifest.dash) "DASH" else "HLS"} package for $name")
                return@coroutineScope
            }

            // Reservation and allocation happen together, so two workers
            // finishing the same artist/title cannot choose one name.
            val destination = DownloadStore.reserveAndBegin(context, name, route.mimeType, relativeFolder)
            pending = destination
            destination.openStream().use { sink ->
                var checkedAt = 0L
                route.write(sink) { written, total ->
                    val fraction = written.toFloat() / total
                    _active.update { it + (id to DownloadState.Running(fraction)) }
                    DownloadSession.running(id, fraction)
                    // The length is known here, so the remainder is exact
                    // rather than estimated: this is the one place a doomed
                    // transfer can be stopped with a real number to report.
                    if (written - checkedAt >= SPACE_RECHECK_BYTES) {
                        checkedAt = written
                        DownloadStore.requireTransferSpace(
                            context,
                            (total - written).takeIf { it > 0 },
                        )
                    }
                }
            }
            val words = lyrics?.await()
            val cover = artwork?.await()
            // Publish only after metadata is part of the file. This keeps
            // concurrent album workers from exposing untagged tracks.
            MediaTagger.embed(
                context,
                destination.tagUri,
                track,
                route.extension,
                words,
                cover,
                albumArtist = DownloadPathTemplate.albumArtistFor(track),
            )
            val artworkUri = MediaTagger.persistArtwork(context, track.thumbnailUrl, cover)
            val savedUri = destination.commit()
            pending = null
            remember(
                song,
                track,
                savedUri,
                route.downloadFormat,
                artworkUri,
                relativeFolder = relativeFolder,
                collectionId = origin?.collectionId,
                displayName = DownloadStore.displayNameOf(context, savedUri),
            )
            DownloadSession.done(id)
            clear(id)
            Log.d(TAG, "saved $name")
        }
    } catch (e: Throwable) {
        pending?.abort()
        throw e
    } finally {
        // Every exit needs this, not just the failing ones: the adopt-it
        // path above returns with the lookup still in flight, and
        // [coroutineScope] does not return while a child of it is running —
        // so an unwaited job would hold the whole queue up for the length of
        // a lyrics search per already-downloaded track.
        lyrics?.cancel()
        artwork?.cancel()
    }
}


/**
 * Where this download's bytes are coming from.
 *
 * A row picked from a source — the Addons search, or anything queued from
 * one — is fetched from that source first, as the row it is. Everything
 * else, and a row whose source has nothing, is matched by title across the
 * configured sources, and YouTube is what happens when none of them can
 * serve it — see [SourceResolver.forDownload] for what "can" means, which
 * is narrower here than it is for playback.
 *
 * Never YouTube for a source row, though. Its id is not a video id, so the
 * resolve could only fail — and before this, that failure was what saved
 * the playback cache's copy in its place, whatever that happened to be.
 *
 * @param quality read once by the caller and passed down, so that a setting
 *   changed while this track is in the queue applies to the next one rather
 *   than to the middle of this one. [Downloader.fetch] resolves again after
 *   a mid-download refusal and has to ask for the same rung it started on.
 */
internal suspend fun Downloads.routeFor(context: Context, track: Song, quality: DownloadQuality): Downloads.Route {
    val row = SourceRegistry.parseTrackKey(track.videoId)
    row?.let { (configId, trackId) ->
        fromRow(track, configId, trackId, quality)?.let { kept ->
            sourceRoute(context, track, kept)?.let { return it }
        }
    }
    fromSources(track, quality)?.let { kept ->
        sourceRoute(context, track, kept)?.let { return it }
    }
    if (row != null) {
        val name = SourceRegistry.config(row.first)?.displayName ?: "its source"
        error("Couldn't download this song from $name — check that it's still connected")
    }
    // MediaStore.Audio refuses audio/webm on affected Android versions.
    // Keep Opus for app-private downloads, but pin exported downloads to
    // AAC-in-MP4 for both the initial resolve and any mid-transfer retry.
    val requireM4a = AppSettings.downloadsUseVisibleStorage
    val stream = StreamResolver.resolveForDownload(track.videoId, quality.maxKbps, requireM4a)
    return Downloads.Route(
        extension = stream.downloadExtension,
        mimeType = stream.downloadMimeType,
        describe = "${stream.kbps}kbps ${stream.mimeType}",
        downloadFormat = youtubeDownloadBadge(stream.downloadExtension, stream.kbps),
        write = { sink, onProgress ->
            Downloader.fetch(track.videoId, stream, quality.maxKbps, requireM4a, sink, onProgress)
        },
    )
}

/**
 * A source's stream, with what [Downloader.probe] found at the end of it.
 *
 * The two travel together because the probe is what names the file. Read
 * off the source's own label instead, a manifest was written into
 * something called `.flac` — which is what a `.mpd` did until [OfflineDash]
 * existed, and what the reference addon's extensionless HLS still did.
 */
internal class Kept(val stream: SourceStream, val probe: Downloader.Probe)

/** How to write [kept], or null when it can't be filed where downloads go. */
internal fun Downloads.sourceRoute(context: Context, track: Song, kept: Kept): Downloads.Route? {
    val stream = kept.stream
    return when (val probe = kept.probe) {
        is Downloader.Probe.File -> Downloads.Route(
            extension = probe.container.extension,
            mimeType = probe.container.mimeType,
            describe = stream.format.summary,
            downloadFormat = stream.format.downloadBadge(),
            write = { sink, onProgress ->
                Downloader.fetchDirect(stream.url, stream.headers, sink, onProgress)
            },
        )
        is Downloader.Probe.Manifest -> {
            val dash = probe.dash
            val assembled = DownloadStore.storable(stream.format.codec)
                ?.takeIf { it.extension in ManifestFile.EXTENSIONS }
            when {
                // A manifest's segments are joined back into one ordinary
                // file — see [ManifestFile] — exported or not, so a lossless
                // download is a `.flac` wherever it lands. Exports used to
                // decline manifests instead, which meant YouTube: Tidal
                // serves every lossless tier as a manifest, so an exporting
                // user heard FLAC and saved 131kbps AAC.
                assembled != null -> Downloads.Route(
                    extension = assembled.extension,
                    mimeType = assembled.mimeType,
                    describe = "${stream.format.summary} (assembled from ${if (dash) "DASH" else "HLS"})",
                    downloadFormat = stream.format.downloadBadge(),
                    write = { sink, onProgress ->
                        ManifestFile.write(
                            context.cacheDir, stream.url, stream.headers, dash,
                            assembled.extension, sink, onProgress,
                        )
                    },
                )
                // Only a codec the assembler can't file gets this far, and
                // [keepable] has already kept it out of an export.
                AppSettings.downloadsUseVisibleStorage -> {
                    Log.d(TAG, "can't export a ${stream.format.summary} manifest for ${track.videoId}")
                    null
                }
                // DASH is saved *as* HLS — see [OfflineDash] for why — so
                // both kinds land as the same package and are named for
                // what was written rather than for what was fetched.
                else -> Downloads.Route(
                    extension = "m3u8",
                    mimeType = "application/vnd.apple.mpegurl",
                    describe = stream.format.summary,
                    downloadFormat = offlinePackageBadge(dash),
                    offlineHls = Downloads.Manifest(stream.url, stream.headers, dash = dash),
                    write = { sink, onProgress ->
                        Downloader.fetchDirect(stream.url, stream.headers, sink, onProgress)
                    },
                )
            }
        }
    }
}

/**
 * A route that copies [copy] out of the song cache instead of fetching
 * anything, or null when it cannot be filed where downloads go: exported
 * downloads are pinned away from WebM for the same MediaStore reason
 * [routeFor] gives.
 */
internal fun Downloads.cachedRoute(copy: AudioCache.CompleteCopy): Downloads.Route? {
    if (copy.extension == "webm" && AppSettings.downloadsUseVisibleStorage) return null
    return Downloads.Route(
        extension = copy.extension,
        mimeType = copy.mimeType,
        describe = "song cache, ${copy.length} bytes",
        downloadFormat = if (copy.extension == "flac") "FLAC" else null,
        write = { sink, onProgress -> AudioCache.copyOut(copy, sink, onProgress) },
    )
}

/**
 * The stream to keep for [track] from a configured source, with how to file
 * it — or null, which is not a failure, just YouTube's turn.
 *
 * Usually a bit-exact one; not always. [SourceResolver.forDownload] falls
 * back to the best lossy copy any enabled source holds when nothing has the
 * recording losslessly, and only gives up on the sources entirely when what
 * they offer would not beat YouTube's own AAC. Which of those happened is
 * the resolver's business — from here it is a URL and a codec either way.
 *
 * Bounded, because a module search waits on every backend it has (see
 * `ModuleSource.SEARCH_PATIENT_MS`) and does that once per query the matcher
 * offers. The bound is handed *to* the resolver rather than wrapped round
 * it: wrapped, running out of time threw away every answer already in hand
 * along with the slow one, and a JioSaavn 320 found in the first second
 * went to YouTube's Opus because an addon was still thinking.
 *
 * Whether a candidate can become a file at all is [keepable]'s question,
 * and the resolver asks it of every candidate before one may win — see
 * [SourceResolver.forDownload]'s `keep`.
 *
 * @param quality pinned by [run] for the whole of this track. Passed on to
 *   the resolver rather than left to it, so that the twenty seconds this may
 *   spend searching cannot be a window in which the setting changes and the
 *   two halves of one decision disagree.
 */
internal suspend fun Downloads.fromSources(track: Song, quality: DownloadQuality): Kept? {
    val target = TrackMatcher.targetOf(track)
    val probes = java.util.concurrent.ConcurrentHashMap<String, Downloader.Probe>()
    // The resolver keeps to [SOURCE_LOOKUP_MS] on its own. This outer bound
    // is only the backstop for a request that ignores cancellation, and
    // landing on it is worth a line in the log, because it means the
    // inner one didn't hold.
    var timedOut = true
    val stream = withTimeoutOrNull(SOURCE_LOOKUP_MS + LOOKUP_BACKSTOP_MS) {
        try {
            SourceResolver.forDownload(
                target,
                SourceResolver.requestForDownload(quality),
                keep = { candidate ->
                    keepable(candidate, target.durationSec)
                        ?.also { probes[it.stream.url] = it.probe }
                        ?.stream
                },
                budgetMs = SOURCE_LOOKUP_MS,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "source lookup failed for ${track.videoId}: ${e.message}")
            null
        }.also { timedOut = false }
    }
    if (timedOut) {
        Log.w(TAG, "source lookup for ${track.videoId} overran its own budget; downloading it from YouTube")
    }
    stream ?: return null
    return probes[stream.url]?.let { Kept(stream, it) }
}

/**
 * [track] from the source it is a row of, as itself — see
 * [SourceResolver.forDownloadOfRow] — or null to match it elsewhere.
 */
internal suspend fun Downloads.fromRow(track: Song, configId: String, trackId: String, quality: DownloadQuality): Kept? {
    val stream = try {
        SourceResolver.forDownloadOfRow(
            configId,
            trackId,
            track.sourceQuality,
            SourceResolver.requestForDownload(quality),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "row lookup failed for ${track.videoId}: ${e.message}")
        null
    }
    if (stream == null) {
        Log.d(TAG, "${track.videoId}: its own source has nothing to download; matching it elsewhere")
        return null
    }
    return keepable(stream, TrackMatcher.targetOf(track).durationSec)
}

/**
 * [stream] as something a download can keep, described by its bytes — or
 * null when it can't be kept.
 *
 * Three things come out of the probe that the source's label couldn't be
 * trusted with:
 *
 *  - **The container.** An addon's `aac` or `mp3` used to have no file
 *    type to land in at all, so it went to YouTube — while JioSaavn, which
 *    always says `mp4`, never did. That asymmetry was the whole of "with an
 *    addon connected it still downloads JioSaavn or Opus".
 *  - **Whether it is a manifest.** Labels lie about this one in particular;
 *    see [Downloader.probe].
 *  - **A codec and bitrate where the source stated neither.** Playback
 *    accepts an undescribed stream and lets the decoder work it out. A
 *    download has to name the file and judge it against YouTube first, so
 *    the codec comes from the bytes and the bitrate from the file's length
 *    over the track's — marked inferred, as an addon's tier-derived 320 is.
 */
internal suspend fun Downloads.keepable(stream: SourceStream, durationSec: Int?): Kept? {
    val probe = Downloader.probe(stream.url, stream.headers, stream.format.codec)
    if (probe == null) {
        Log.d(TAG, "${stream.format.summary}: not a file a download can keep; passing")
        return null
    }
    val export = AppSettings.downloadsUseVisibleStorage
    return when (probe) {
        is Downloader.Probe.Manifest -> {
            val assembles = DownloadStore.storable(stream.format.codec)?.extension in ManifestFile.EXTENSIONS
            if (export && !assembles) {
                Log.d(TAG, "${stream.format.summary}: a manifest an export can't file; passing")
                return null
            }
            Kept(stream, probe)
        }
        is Downloader.Probe.File -> {
            val container = probe.container
            // MediaStore.Audio refuses audio/webm on affected Android
            // versions — the same reason YouTube's route pins exports to AAC.
            if (export && container == Downloader.Container.WEBM) {
                Log.d(TAG, "${stream.format.summary}: WebM can't be exported; passing")
                return null
            }
            val described = stream.format.copy(
                codec = container.codec ?: stream.format.codec ?: container.extension,
            )
            val measured = estimatedKbps(probe.totalBytes, stream.durationSec ?: durationSec)
                ?.takeIf { described.kbps == null && described.isLossless != true }
            val format = if (measured != null) {
                described.copy(kbps = measured, kbpsInferred = true)
            } else {
                described
            }
            Kept(stream.copy(format = format), probe)
        }
    }
}

/** A file's average bitrate from its size and running time, when both are known. */
internal fun Downloads.estimatedKbpsImpl(totalBytes: Long?, durationSec: Int?): Int? {
    if (totalBytes == null || durationSec == null || durationSec <= 0) return null
    return (totalBytes * 8 / 1000 / durationSec).toInt().takeIf { it > 0 }
}

/** Back to "not downloaded" — used for success, where [saved] takes over, and for cancellation. */
internal fun Downloads.clear(videoId: String) {
    synchronized(lock) {
        pendingJobs.remove(videoId)
        persistPendingLocked()
    }
    _active.update { it - videoId }
}

internal fun Downloads.fail(videoId: String, reason: String) {
    failBatch(listOf(videoId), reason)
}

internal fun Downloads.failBatch(videoIds: Collection<String>, reason: String) {
    if (videoIds.isEmpty()) return
    synchronized(lock) {
        var removedAny = false
        for (id in videoIds) {
            if (pendingJobs.remove(id) != null) removedAny = true
        }
        if (removedAny) persistPendingLocked()
    }
    val state = DownloadState.Failed(reason)
    _active.update { active ->
        val updated = LinkedHashMap<String, DownloadState>(active.size + videoIds.size)
        updated.putAll(active)
        for (id in videoIds) updated[id] = state
        updated
    }
    DownloadSession.failedBatch(videoIds, reason)
}

/**
 * A failure a user can read. The message on an [error] raised in this
 * package is already written for them; anything else is a network fault
 * with a class name for a message.
 *
 * [IllegalArgumentException] is in here because of one that wasn't: the
 * media store throws it for a MIME type it won't accept, and for a while
 * every download on this device failed that way and reported itself as a
 * connection problem. The message it carries is not written for a user, but
 * `Unsupported MIME type audio/webm` at least sends someone looking in the
 * right direction.
 */
internal fun Exception.friendly(): String = storageFailureMessage(this) ?: when {
    (this is IllegalStateException || this is IllegalArgumentException) &&
        !message.isNullOrBlank() -> message!!
    else -> "Download failed — check your connection"
}

/**
 * How long the source lookup may hold a download up before it goes to
 * YouTube regardless.
 *
 * **This has to clear `ModuleSource.SEARCH_PATIENT_MS`, and for a long time
 * it didn't.** It was 20s against a patient window of 25s, which made the
 * arithmetic decide the outcome: [SourceResolver.forDownload] asks every
 * source with `waitForAll = true`, that flag buys each module the full 25s
 * patient window, and this timeout fired five seconds before the window it
 * was waiting on could even close. Every track whose modules were not
 * unusually quick came back null — not "no source has it", but "nobody was
 * asked for long enough" — and null here means YouTube. So a Lossless
 * setting reliably produced YouTube's AAC, and it looked like a bulk-only
 * fault because it *was* one: a single download runs with the engines to
 * itself and lands inside 20s, while four workers sharing three interpreter
 * engines per module (`QuickJsExecutor.ENGINES_PER_MODULE`) do not.
 *
 * Sized off what it actually bounds, therefore, rather than off the playback
 * timeout it used to be matched to. One patient search is 25s, the matcher
 * offers up to three queries (`TrackMatcher.queries` — the third only for a
 * kana title, in the other script), and [streamBest] may then open up to
 * `STREAM_ATTEMPTS` stream endpoints on the winner. Eighty-five seconds
 * covers a slow-but-working index; it is still finite, because the
 * alternative is the queue stalled per track on modules that simply do not
 * have the recording.
 *
 * The comparison with playback is no longer the right one and is worth
 * stating plainly: `PlaybackService.SUBSTITUTE_TIMEOUT_MS` is short because
 * a listener is staring at a paused player. Nothing is waiting here, the
 * answer becomes a permanent file, and re-fetching it later costs the whole
 * download again.
 *
 * It bounds the lossy half of that lookup too, which is why
 * [SourceResolver.forDownload] runs both halves at once rather than in
 * turn: a fast source queued behind a slow one would spend this budget
 * waiting for a module and never be asked.
 *
 * The resolver keeps to it itself (`budgetMs`), deciding on whatever has
 * answered when it runs out — see [fromSources] for why that matters.
 */
private const val SOURCE_LOOKUP_MS = 85_000L

/** How far past [SOURCE_LOOKUP_MS] the outer backstop in [fromSources] waits. */
private const val LOOKUP_BACKSTOP_MS = 15_000L

/**
 * The extensions a file in Music can carry that say, on their own, that a
 * lossless request has already been answered.
 *
 * `m4a` is deliberately absent even though an ALAC download is filed as
 * one: an `.m4a` in this folder is just as likely to be the AAC a
 * download at the High rung wrote, and there is nothing in the name to
 * separate them. Guessing wrong there would answer a request for lossless
 * with a transcode and never fetch the real thing.
 */
private val LOSSLESS_EXTENSIONS = listOf("flac", "wav")

/**
 * Why a download didn't start, when the reason is a setting rather than a
 * fault.
 *
 * Names the switch, because a refusal that only says no leaves the user
 * looking for a network problem that isn't there. Shared with the callers
 * that show it as a toast so the two cannot drift apart.
 */
internal const val WIFI_ONLY_REFUSAL = "Downloads are set to Wi-Fi only"

/** As `DownloadService.WORKERS`, whose reasoning is the same here. */


/** Dropped when the sheet is reopened; a failure is worth showing once. */
internal fun Downloads.dismissFailureImpl(videoId: String) {
    if (_active.value[videoId] is DownloadState.Failed) clear(videoId)
}

