package com.antenna.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.antenna.data.Channel
import com.antenna.data.ChannelAbout
import com.antenna.data.ChannelTab
import com.antenna.data.SubscriptionStore
import com.antenna.data.YouTubeItem
import com.antenna.data.YouTubeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler

/** What one of a channel's tabs has loaded. */
data class TabItems(
    val items: List<YouTubeItem> = emptyList(),
    /** Its first page loading, or the next. */
    val loading: Boolean = false,
    /** Why its first page didn't load. */
    val error: String? = null,
    val canLoadMore: Boolean = false,
    /** The next page didn't load: why. The list ends with it, and Try again. */
    val moreError: String? = null,
)

data class ChannelUiState(
    /** The channel shown; null before one is opened. */
    val channel: Channel? = null,
    /** Its subscriber count and description; null until its page has loaded. */
    val about: ChannelAbout? = null,
    /** The tabs its page has (of those shown here), in YouTube's order; none until it's loaded. */
    val tabs: List<ChannelTab> = emptyList(),
    /** The tab shown. */
    val tab: ChannelTab = ChannelTab.Videos,
    /** What each tab has loaded: Videos comes with the page, the others when they're first shown. */
    val lists: Map<ChannelTab, TabItems> = emptyMap(),
    /** The page loading: who the channel is, and its videos. */
    val loading: Boolean = false,
    /** Pulled down: the page loading again, while what it showed stays. */
    val refreshing: Boolean = false,
    /** Why the page didn't load; with the page shown, why it didn't load again (refresh). */
    val error: String? = null,
) {
    /** What the tab shown has. */
    val shown: TabItems get() = lists[tab] ?: TabItems()
}

/**
 * One channel's page (ChannelScreen): who it is, and its tabs (Videos, Shorts, Live,
 * Playlists), each loaded when it's first shown and a page at a time as you scroll.
 */
class ChannelViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SubscriptionStore.get(app)
    val subscriptions: StateFlow<List<Channel>> = store.channels

    private val _state = MutableStateFlow(ChannelUiState())
    val state: StateFlow<ChannelUiState> = _state.asStateFlow()

    /** What fetches each of the page's tabs. */
    private var handlers: Map<ChannelTab, ListLinkHandler> = emptyMap()

    /** Each tab's next page; none at its end, or before it's loaded. */
    private val nextPages = HashMap<ChannelTab, Page>()

    /** The page loading (opened, or pulled down). */
    private var job: Job? = null

    /** Each tab's page loading. */
    private val tabJobs = HashMap<ChannelTab, Job>()

    /** When the page shown loaded (SystemClock.elapsedRealtime). */
    private var loadedAt = 0L

    /**
     * Shows [channel]: straight away with what the list it was tapped in knew (name and
     * avatar), then with its page once that loads. Opening the one already shown keeps it, on
     * the tab it was left on, unless it failed to load, or loaded more than [FRESH_FOR_MS]
     * ago (it has new uploads, maybe).
     */
    fun open(channel: Channel) {
        val current = _state.value
        val fresh = current.loading || current.refreshing || SystemClock.elapsedRealtime() - loadedAt < FRESH_FOR_MS
        if (current.channel?.url == channel.url && current.error == null && fresh) return
        cancelLoading()
        handlers = emptyMap()
        nextPages.clear()
        _state.value = ChannelUiState(channel = channel, loading = true)
        job = viewModelScope.launch { load(channel) }
    }

    /**
     * Pulled down: loads the page again, for the uploads since it loaded (and the subscriber
     * count as it is now), and the tab shown. What it shows stays until the new page comes,
     * which then takes its place, from the top: the videos further down load again as you
     * scroll to them, and the other tabs when they're shown. Nothing to do while the page is
     * loading the first time.
     */
    fun refresh() {
        val current = _state.value
        val channel = current.channel ?: return
        if (current.refreshing || (current.loading && current.about == null)) return
        cancelLoading() // the tabs' next pages: they'd go after the old ones
        _state.update { s -> s.copy(refreshing = true, loading = false, lists = s.lists.mapValues { (_, l) -> l.copy(loading = false) }) }
        job = viewModelScope.launch { load(channel) }
    }

    /** Loads [channel]'s page and shows it; if it doesn't come, what was shown stays, with why. */
    private suspend fun load(channel: Channel) {
        try {
            val page = YouTubeRepository.channel(channel.url)
            tabJobs.values.forEach { it.cancel() }
            tabJobs.clear()
            handlers = page.tabs
            nextPages.clear()
            page.nextPage?.let { nextPages[ChannelTab.Videos] = it }
            loadedAt = SystemClock.elapsedRealtime()
            val tabs = page.tabs.keys.toList()
            _state.update {
                it.copy(
                    channel = page.channel,
                    about = page.about,
                    tabs = tabs,
                    // The tab it was on, if the channel still has it; else its first.
                    tab = it.tab.takeIf { tab -> tab in tabs } ?: tabs.firstOrNull() ?: ChannelTab.Videos,
                    lists = if (page.videosTab == null) emptyMap()
                    else mapOf(ChannelTab.Videos to TabItems(page.videos, canLoadMore = page.nextPage != null)),
                    loading = false,
                    refreshing = false,
                    error = null,
                )
            }
            // Another tab shown (pulled down on it, or the channel has no videos): its first page.
            loadTab(_state.value.tab)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, refreshing = false, error = e.readable()) }
        }
    }

    /** Shows [tab], loading its first page if it hasn't been. */
    fun showTab(tab: ChannelTab) {
        if (tab !in _state.value.tabs) return
        _state.update { it.copy(tab = tab) }
        loadTab(tab)
    }

    /** Try again, after the tab shown didn't load. */
    fun retryTab() = loadTab(_state.value.tab)

    /** Loads [tab]'s first page, unless it's loaded or loading. */
    private fun loadTab(tab: ChannelTab) {
        val s = _state.value
        val list = s.lists[tab]
        if (list != null && list.error == null) return
        val channel = s.channel ?: return
        val handler = handlers[tab] ?: return
        _state.update { it.copy(lists = it.lists + (tab to TabItems(loading = true))) }
        tabJobs[tab] = viewModelScope.launch {
            try {
                val page = YouTubeRepository.channelTab(channel, tab, handler)
                page.next?.let { nextPages[tab] = it } ?: nextPages.remove(tab)
                _state.update { it.copy(lists = it.lists + (tab to TabItems(page.items, canLoadMore = page.next != null))) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(lists = it.lists + (tab to TabItems(error = e.readable()))) }
            }
        }
    }

    /** The tab shown's next page. */
    fun loadMore() {
        val s = _state.value
        val tab = s.tab
        val channel = s.channel ?: return
        val handler = handlers[tab] ?: return
        val page = nextPages[tab] ?: return
        val list = s.lists[tab] ?: return
        if (list.loading || s.loading || s.refreshing) return
        _state.update { it.copy(lists = it.lists + (tab to list.copy(loading = true, moreError = null))) }
        tabJobs[tab] = viewModelScope.launch {
            try {
                val more = YouTubeRepository.channelTab(channel, tab, handler, page)
                more.next?.let { nextPages[tab] = it } ?: nextPages.remove(tab)
                _state.update { st ->
                    val now = st.lists[tab] ?: TabItems()
                    val items = (now.items + more.items).distinctBy { it.url }
                    st.copy(lists = st.lists + (tab to now.copy(items = items, loading = false, canLoadMore = more.next != null)))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The page to load stays, for Try again.
                _state.update { st ->
                    val now = st.lists[tab] ?: TabItems()
                    st.copy(lists = st.lists + (tab to now.copy(loading = false, moreError = e.readable())))
                }
            }
        }
    }

    private fun cancelLoading() {
        job?.cancel()
        tabJobs.values.forEach { it.cancel() }
        tabJobs.clear()
    }

    fun toggleSubscribe() {
        val channel = _state.value.channel ?: return
        if (store.isSubscribed(channel.url)) store.unsubscribe(channel.url) else store.subscribe(channel)
    }
}

/** A channel page opened again within this keeps what it shows: 15 minutes. */
private const val FRESH_FOR_MS = 15 * 60 * 1000L
