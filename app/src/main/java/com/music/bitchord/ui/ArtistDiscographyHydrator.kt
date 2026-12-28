package com.music.bitchord.ui

import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.BrowseType
import com.music.bitchord.data.model.DetailPage
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.UiState
import com.music.bitchord.ui.navigation.ReleasePages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Hydrates an online YouTube Music artist's full song discography into its
 * [DetailPage], with per-artist deduplication. A load goes on while the page
 * waits under another tab, and is cancelled once no tab holds it.
 */
internal class ArtistDiscographyHydrator(
    private val scope: CoroutineScope,
    private val pages: ReleasePages<DetailPage>,
    private val fetch: suspend (
        page: DetailPage,
        baseSongs: List<Song>,
        onBatch: (List<Song>) -> Unit,
    ) -> List<Song> = { page, baseSongs, onBatch ->
        YtMusicRepository.artistAllSongs(page.browseId, baseSongs, page.sections, onBatch)
    },
) {
    private val _loading = MutableStateFlow<Set<String>>(emptySet())
    val loading: StateFlow<Set<String>> = _loading.asStateFlow()
    private val jobs = HashMap<String, Job>()

    init {
        scope.launch { pages.heldIds.collect(::keepOnly) }
    }

    private fun keepOnly(held: Set<String>) {
        val gone = jobs.keys - held
        gone.forEach { jobs.remove(it)?.cancel() }
        _loading.update { it - gone }
    }

    fun loadAll(browseId: String) {
        if (jobs[browseId]?.isActive == true) return
        val page = pages.last(browseId) ?: return
        if (page.type != BrowseType.ARTIST) return
        val baseSongs = (page.songs as? UiState.Success)?.data ?: return
        val hasReleases = page.sections.any { shelf ->
            shelf.items.any { it.browseId?.startsWith("MPREb") == true }
        }
        if (!hasReleases) return

        _loading.update { it + browseId }
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val hydrated = fetch(page, baseSongs) { batch ->
                    pages.edit { current ->
                        if (current.browseId == browseId && current.songs is UiState.Success) {
                            current.copy(songs = UiState.Success(batch))
                        } else {
                            current
                        }
                    }
                }
                if (hydrated.size > baseSongs.size) {
                    pages.edit { current ->
                        if (current.browseId == browseId && current.songs is UiState.Success) {
                            current.copy(songs = UiState.Success(hydrated))
                        } else {
                            current
                        }
                    }
                }
            } finally {
                if (jobs[browseId] === job) {
                    jobs.remove(browseId)
                    _loading.update { it - browseId }
                }
            }
        }
        jobs[browseId] = job
        job.start()
    }
}
