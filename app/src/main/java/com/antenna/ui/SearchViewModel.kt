package com.antenna.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.antenna.data.VideoItem
import com.antenna.data.YouTubeItem
import com.antenna.data.YouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

data class SearchUiState(
    /** Videos, channels and playlists ([newestFirst]). */
    val items: List<YouTubeItem> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val canLoadMore: Boolean = false,
    /** The next page didn't load: why. The results end with it, and Try again. */
    val moreError: String? = null,
    /** What YouTube suggests for the query being typed. */
    val suggestions: List<String> = emptyList(),
    /** Whether the search box has the focus: the suggestions show instead of the results. */
    val editing: Boolean = false,
)

private const val SUGGEST_DELAY_MS = 150L
private const val STATE_QUERY = "search_query"
private const val MAX_SUGGESTIONS = 10

class SearchViewModel(private val saved: SavedStateHandle) : ViewModel() {

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    /** What's typed in the search box. */
    val query = TextFieldState()

    private var activeQuery = ""
    private var nextPage: Page? = null
    private var job: Job? = null
    private var suggestJob: Job? = null

    init {
        // Back after Android closed the app in the background: the search it showed, again
        // (the results aren't saved, only what was searched for).
        saved.get<String>(STATE_QUERY)?.takeIf { it.isNotEmpty() }?.let(::searchFor)
        // Suggestions for what's being typed: not for a search put in the box (a suggestion
        // picked, or the one coming back), which isn't being typed.
        viewModelScope.launch {
            snapshotFlow { query.text.toString() }.collect { q ->
                if (_state.value.editing || q.isEmpty()) suggest(q.trim())
            }
        }
    }

    fun onEditingChange(editing: Boolean) = _state.update { it.copy(editing = editing) }

    /** A suggestion was picked: search for it. */
    fun searchFor(q: String) {
        query.setTextAndPlaceCursorAtEnd(q)
        search()
    }

    /**
     * Fetches suggestions for what's typed, once typing pauses for a moment. They're only
     * nice to have, so a failure just leaves the last ones.
     */
    private fun suggest(q: String) {
        suggestJob?.cancel()
        if (q.isEmpty()) {
            _state.update { it.copy(suggestions = emptyList()) }
            return
        }
        suggestJob = viewModelScope.launch {
            delay(SUGGEST_DELAY_MS)
            val list = try {
                YouTubeRepository.suggestions(q)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@launch
            }
            _state.update { it.copy(suggestions = list.take(MAX_SUGGESTIONS)) }
        }
    }

    fun search() {
        val q = query.text.trim().toString()
        if (q.isEmpty()) return
        job?.cancel()
        activeQuery = q
        saved[STATE_QUERY] = q
        nextPage = null
        _state.update { it.copy(items = emptyList(), loading = true, error = null, canLoadMore = false, moreError = null) }
        job = viewModelScope.launch {
            try {
                val page = YouTubeRepository.search(q)
                nextPage = page.nextPage
                _state.update {
                    it.copy(items = page.items.newestFirst(), loading = false, canLoadMore = page.nextPage != null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.readable()) }
            }
        }
    }

    /**
     * The results were closed: the search box empty again, with no results and nothing loading.
     * Whether it's being typed in stays as it is.
     */
    fun clear() {
        job?.cancel()
        suggestJob?.cancel()
        activeQuery = ""
        nextPage = null
        saved.remove<String>(STATE_QUERY)
        query.clearText()
        _state.update { SearchUiState(editing = it.editing) }
    }

    fun loadMore() {
        val page = nextPage ?: return
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, moreError = null) }
        job = viewModelScope.launch {
            try {
                val more = YouTubeRepository.searchMore(activeQuery, page)
                nextPage = more.nextPage
                _state.update { s ->
                    s.copy(
                        items = (s.items + more.items).distinctBy { it.url }.newestFirst(),
                        loading = false,
                        canLoadMore = more.nextPage != null,
                    )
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

/**
 * Results with their videos newest first. YouTube no longer sorts search results by upload
 * date (it ignores that filter), so the app does, for the results loaded so far: a page that
 * loads while scrolling is merged in by date. Ties and unknown dates (last) keep YouTube's
 * order. Channels and playlists have no date: they stay where YouTube put them, and the
 * videos go around them.
 */
internal fun List<YouTubeItem>.newestFirst(): List<YouTubeItem> {
    val videos = filterIsInstance<VideoItem>().sortedByDescending { it.uploadedAtMs }.iterator()
    return map { if (it is VideoItem) videos.next() else it }
}

private const val LIMITED = "YouTube is limiting requests from this network. Wait a while, or switch networks."

/** An error message for people, for the errors YouTube and the network commonly cause. */
internal fun Throwable.readable(): String = when {
    isLimited() -> LIMITED
    else -> readableReason()
}

/**
 * YouTube is limiting requests from this network: a captcha, "sign in to confirm you're not
 * a bot", or a web page where its API's JSON should be (what it sends a network it's
 * blocking). It passes; nothing's wrong with what was asked for.
 */
internal fun Throwable.isLimited(): Boolean =
    this is ReCaptchaException || this is SignInConfirmNotBotException ||
        (this is ParsingException && message.orEmpty().startsWith("Got HTML document"))

private fun Throwable.readableReason(): String = when (this) {
    is AgeRestrictedContentException -> "This video is age-restricted, which needs a signed-in account."
    is GeographicRestrictionException -> "This video isn't available in your country."
    is PaidContentException ->
        if (isMembersOnly()) "Only the channel's paying members can watch this video."
        else "This video has to be bought or rented on YouTube."
    is YoutubeMusicPremiumContentException -> "This video is only for YouTube Music Premium subscribers."
    is PrivateContentException -> "This video is private."
    // YouTube's own reason is quoted in the message: "This video is unavailable", "…removed by the uploader"
    is ContentNotAvailableException ->
        message?.let { Regex("\"(.+)\"").find(it)?.groupValues?.get(1) } ?: "This video isn't available."
    is UnknownHostException, is ConnectException, is SocketTimeoutException ->
        "Can't reach YouTube. Check your internet connection."
    else -> "${javaClass.simpleName}: ${message ?: "unknown error"}"
}

/**
 * YouTube said only the channel's paying members can watch the video. NewPipe throws the same
 * exception for videos you have to buy or rent, with another message.
 */
internal fun Throwable.isMembersOnly(): Boolean =
    this is PaidContentException && message.orEmpty().contains("members", ignoreCase = true)

/**
 * The connection failed (there's none, or it dropped or timed out) rather than YouTube saying
 * no: worth trying again once the device is back online. The network layer throws
 * IOExceptions for those (now and then inside another); YouTube's answers come as NewPipe's own.
 */
internal fun Throwable.isConnectionProblem(): Boolean = generateSequence(this) { it.cause }.any { it is IOException }

/**
 * Whether trying again might help: not when YouTube said this video can't be watched without
 * an account or payment, or here at all (members only, private, age-restricted…).
 */
internal fun Throwable.canRetry(): Boolean = when (this) {
    is PaidContentException, is YoutubeMusicPremiumContentException, is PrivateContentException,
    is AgeRestrictedContentException, is GeographicRestrictionException -> false
    else -> true
}
