package com.antenna.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.antenna.data.PlaylistItem
import com.antenna.data.VideoItem
import com.antenna.data.YouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

data class PlaylistUiState(
    /** The playlist shown; null before one is opened. */
    val playlist: PlaylistItem? = null,
    /** Its description (empty when it has none); null until its page has loaded. */
    val description: String? = null,
    val items: List<VideoItem> = emptyList(),
    val loading: Boolean = false,
    /** Why the playlist didn't load. */
    val error: String? = null,
    val canLoadMore: Boolean = false,
    /** The next page didn't load: why. The list ends with it, and Try again. */
    val moreError: String? = null,
)

/** One playlist's page (PlaylistScreen): its videos, in its order, loaded a page at a time as you scroll. */
class PlaylistViewModel : ViewModel() {

    private val _state = MutableStateFlow(PlaylistUiState())
    val state: StateFlow<PlaylistUiState> = _state.asStateFlow()

    private var nextPage: Page? = null
    private var job: Job? = null

    /**
     * Shows [playlist]: straight away with what the list it was tapped in knew (its name, who
     * made it, its thumbnail), then with its page once that loads. Opening the one shown keeps
     * it, unless it failed to load.
     */
    fun open(playlist: PlaylistItem) {
        val current = _state.value
        if (current.playlist?.url == playlist.url && current.error == null) return
        job?.cancel()
        nextPage = null
        _state.value = PlaylistUiState(playlist = playlist, loading = true)
        job = viewModelScope.launch {
            try {
                val page = YouTubeRepository.playlist(playlist.url)
                nextPage = page.nextPage
                val got = page.playlist
                _state.update {
                    it.copy(
                        // What the list knew, where the page leaves something out; and the link
                        // it was opened with, which says it's the same one.
                        playlist = PlaylistItem(
                            url = playlist.url,
                            name = got.name.ifBlank { playlist.name },
                            uploader = got.uploader.ifBlank { playlist.uploader },
                            uploaderUrl = got.uploaderUrl ?: playlist.uploaderUrl,
                            videoCount = got.videoCount.takeIf { n -> n >= 0 } ?: playlist.videoCount,
                            thumbnailUrl = got.thumbnailUrl ?: playlist.thumbnailUrl,
                        ),
                        description = page.description,
                        items = page.videos,
                        loading = false,
                        error = null,
                        canLoadMore = page.nextPage != null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.readable()) }
            }
        }
    }

    fun loadMore() {
        val playlist = _state.value.playlist ?: return
        val page = nextPage ?: return
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, moreError = null) }
        job = viewModelScope.launch {
            try {
                val (items, next) = YouTubeRepository.playlistMore(playlist.url, page)
                nextPage = next
                _state.update { s ->
                    s.copy(items = (s.items + items).distinctBy { it.url }, loading = false, canLoadMore = next != null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The page to load stays, for Try again.
                _state.update { it.copy(loading = false, moreError = e.readable()) }
            }
        }
    }
}
