package com.antenna.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import com.antenna.data.Popular
import com.antenna.data.deviceCountry
import kotlinx.coroutines.flow.map
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.antenna.data.Channel
import com.antenna.data.FeedRepository
import com.antenna.data.ForYouFeedbackStore
import com.antenna.data.HiddenChannel
import com.antenna.data.NotInterested
import com.antenna.data.Outcome
import com.antenna.data.Recommendations
import com.antenna.data.Recommender
import com.antenna.data.ShownInForYou
import com.antenna.data.YouTubeRepository
import com.antenna.data.toVideoItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asStateFlow
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import com.antenna.data.SubscriptionStore
import com.antenna.data.VideoItem
import com.antenna.data.WatchEntry
import com.antenna.data.WatchHistoryStore
import com.antenna.data.WatchLogStore
import com.antenna.data.videoIdOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ForYouViewModel(app: Application) : AndroidViewModel(app) {

    private val history = WatchHistoryStore.get(app)
    private val watchLog = WatchLogStore.get(app)
    private val subscriptions = SubscriptionStore.get(app)
    private val feedbackStore = ForYouFeedbackStore.get(app)
    private val shownStore = ShownInForYou.get(app)

    /** The list as it last loaded ([ListLoad]); null until the history, the watch log and what was shown are read. */
    private val load = MutableStateFlow<ListLoad?>(null)

    /** Recent uploads from the channels you watch most (Recommender.favouriteChannels). */
    private val channelUploads = MutableStateFlow<List<VideoItem>>(emptyList())
    private var uploadsFetchedAt = 0L
    private var uploadsJob: Job? = null

    /** When the tab went off the screen (another tab, or another app); 0 while it's on. */
    private var awaySince = 0L

    /** What the list is built from, passed on only when that changes the list ([sameForRecommendations]). */
    private val inputs = combine(load, history.entries, watchLog.spans) { l, h, spans ->
        l?.let { ListInputs(h, Recommender.outcomes(h, spans, System.currentTimeMillis()), it) }
    }.distinctUntilChanged(::sameForRecommendations)

    /** The recommendations; null until the history has loaded. */
    val list: StateFlow<Recommendations?> =
        combine(inputs, subscriptions.channels, channelUploads, feedbackStore.feedback) { input, channels, uploads, feedback ->
            input?.let {
                val built = Recommender.build(
                    it.history, channels.map { c -> c.name }.toSet(), it.load.seed, uploads,
                    outcomes = it.outcomes, feedback = feedback, shown = it.load.shown, more = it.load.more,
                )
                built.copy(videos = built.videos.withAvatars(it.history, channels))
            }
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _more = MutableStateFlow(MorePages())

    /** How loading the list's next page is going (loadMore). */
    val more: StateFlow<MorePages> = _more.asStateFlow()
    private var moreJob: Job? = null

    /** Pages in a row that fetched up next lists and still added nothing. */
    private var emptyPages = 0

    /**
     * Up next lists fetched for further pages, by video id, the [UP_NEXT_KEPT] used last: a
     * reload's pages use them again rather than fetch them again.
     */
    private val upNext = object : LinkedHashMap<String, List<VideoItem>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<VideoItem>>) = size > UP_NEXT_KEPT
    }

    init {
        viewModelScope.launch {
            // All of it first: a list built from part of it would change as the rest came in.
            history.awaitLoaded()
            watchLog.awaitLoaded()
            shownStore.awaitLoaded()
            reload()
            history.entries.first { it.isNotEmpty() }
            fetchChannelUploads()
        }
    }

    /** YouTube's popular lists as last fetched, for when the list is empty ([popular]). */
    private val popularLists = MutableStateFlow(PopularLists())
    private var popularJob: Job? = null

    /** The country whose popular lists are fetched ([deviceCountry]). */
    private val country by lazy { deviceCountry(app) }

    /**
     * What's popular on YouTube, for when the list is empty (nothing watched yet, or nothing to
     * suggest from what was): mixed with the list's shuffle, without the videos you've opened,
     * marked Not interested, or whose channel you said not to recommend. Fetched once it's
     * wanted ([wantPopular]).
     */
    val popular: StateFlow<PopularList> =
        combine(popularLists, load, feedbackStore.feedback, history.entries.map { it.keys }.distinctUntilChanged()) { fetched, l, feedback, opened ->
            PopularList(
                videos = Popular.mix(fetched.lists, l?.seed ?: 0L) { id, v -> id in opened || feedback.hides(id, v) },
                loading = fetched.loading || !fetched.done,
                error = fetched.error,
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PopularList())

    /** Pull to refresh: the list loads afresh, and new uploads (or what's popular) are fetched if the last fetch is a while ago. */
    fun reshuffle() {
        if (load.value != null) reload()
        fetchChannelUploads()
        if (list.value?.videos?.isEmpty() == true) wantPopular()
    }

    /**
     * The list is empty, and what's popular is shown instead: YouTube's lists of it are fetched,
     * unless they were in the last [POPULAR_MAX_AGE_MS]. One that's older stays on the screen
     * until the new ones come, and if they don't.
     */
    fun wantPopular() {
        val was = popularLists.value
        if (popularJob?.isActive == true || (was.lists.isNotEmpty() && System.currentTimeMillis() - was.fetchedAt < POPULAR_MAX_AGE_MS)) return
        popularLists.value = was.copy(loading = true, error = null)
        popularJob = viewModelScope.launch {
            popularLists.value = try {
                PopularLists(YouTubeRepository.popular(country), fetchedAt = System.currentTimeMillis(), done = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                popularLists.value.copy(loading = false, error = e.readable(), done = true)
            }
        }
    }

    /** A new shuffle, with what you've passed over so far counting against it. */
    private fun reload() {
        moreJob?.cancel()
        _more.value = MorePages()
        emptyPages = 0
        load.value = ListLoad(seed = System.currentTimeMillis(), shown = shownStore.counts())
    }

    /**
     * The end of the list is on screen: its next page. From the suggestions left out of it,
     * when there are a page's worth; otherwise with more of them, from the up next lists of
     * its top videos you haven't opened (YouTube's own "more like this"), [EXPAND_PER_PAGE] a
     * page. A page that fetched some and still added nothing happens [MAX_EMPTY_PAGES] times
     * in a row at most: then the list ends there, until it loads again.
     */
    fun loadMore() {
        val current = load.value ?: return
        val now = list.value ?: return
        if (moreJob?.isActive == true || _more.value.ended || now.pages != current.more.size) return
        _more.value = MorePages(loading = true)
        moreJob = viewModelScope.launch {
            try {
                val (expanded, lists) = if (now.left >= Recommender.PAGE_SIZE) emptyList<String>() to emptyList()
                else expand(now.videos, current.expanded)
                if (expanded.isEmpty() && now.left == 0) {
                    _more.value = MorePages(ended = true) // nothing left, and nothing to ask for more of
                    return@launch
                }
                if (load.value !== current) return@launch // loaded again meanwhile
                val next = current.withPage(expanded, lists)
                load.value = next
                val built = list.first { it != null && it.pages == next.more.size }!!
                // Also a page whose picks all couldn't be had: that's not to go on for long.
                emptyPages = if (expanded.isNotEmpty() && built.videos.size <= now.videos.size) emptyPages + 1 else 0
                _more.value = MorePages(ended = emptyPages >= MAX_EMPTY_PAGES)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _more.value = MorePages(error = e.readable())
            }
        }
    }

    /**
     * The first [EXPAND_PER_PAGE] of [videos] not expanded yet ([expanded]) and not opened
     * (their up next lists are in the history already), and their up next lists. One whose
     * list doesn't come (gone, age-restricted…) is passed over. When none comes for want of a
     * connection, or with YouTube limiting requests, what went wrong with the first is thrown,
     * and Try again asks for the same ones; when none can be had at all, they're passed over too.
     */
    private suspend fun expand(videos: List<VideoItem>, expanded: Set<String>): Pair<List<String>, List<List<VideoItem>>> =
        coroutineScope {
            val opened = history.entries.value
            val picks = videos.asSequence()
                .mapNotNull { v -> videoIdOf(v.url)?.let { it to v } }
                .filter { (id, _) -> id !in expanded && id !in opened }
                .take(EXPAND_PER_PAGE)
                .toList()
            val got = picks.map { (id, v) -> async { runCatching { upNextOf(id, v) } } }.awaitAll()
            val errors = got.mapNotNull { it.exceptionOrNull() }
            if (got.isNotEmpty() && errors.size == got.size && errors.any { it.isConnectionProblem() || it.isLimited() }) throw errors.first()
            picks.map { it.first } to got.mapNotNull { it.getOrNull() }
        }

    /** [video]'s up next list ([id] is its id): kept from before, or fetched with its details (then opening it is quick). */
    private suspend fun upNextOf(id: String, video: VideoItem): List<VideoItem> {
        upNext[id]?.let { return it }
        val info = YouTubeRepository.details(video.url).info
        return info.relatedItems.filterIsInstance<StreamInfoItem>().map { it.toVideoItem() }
            .also { upNext[id] = it }
    }

    /** The tab is on the screen. Back after [RELOAD_AFTER_MS] or more, the list loads afresh, like YouTube's home page. */
    fun onTabShown() {
        val away = awaySince
        awaySince = 0
        if (away > 0 && System.currentTimeMillis() - away >= RELOAD_AFTER_MS) reshuffle()
    }

    /** The tab went off the screen: another tab, or another app. */
    fun onTabHidden() {
        awaySince = System.currentTimeMillis()
    }

    /** [video] came on the screen: passed over, unless it's opened. */
    fun onShown(video: VideoItem) {
        videoIdOf(video.url)?.let(shownStore::shown)
    }

    fun notInterested(video: VideoItem): NotInterested? = feedbackStore.notInterested(video)

    fun hideChannel(video: VideoItem): HiddenChannel? = feedbackStore.hideChannel(video)

    fun undo(said: NotInterested) = feedbackStore.forget(said)

    fun undo(said: HiddenChannel) = feedbackStore.showAgain(said)

    /**
     * New uploads from your favourite channels you're not subscribed to, from their RSS
     * feeds (one small request each, like the Subscriptions tab). A channel that fails keeps
     * the uploads it had. When they all do (offline, say), they're asked for again the next
     * time the list loads, not only after [UPLOADS_MAX_AGE_MS].
     */
    private fun fetchChannelUploads() {
        val now = System.currentTimeMillis()
        if (uploadsJob?.isActive == true || now - uploadsFetchedAt < UPLOADS_MAX_AGE_MS) return
        uploadsJob = viewModelScope.launch {
            val subscribed = subscriptions.channels.value.map { it.url }.toSet()
            val favourites = withContext(Dispatchers.Default) {
                val h = history.entries.value
                Recommender.favouriteChannels(
                    h, now, exclude = subscribed,
                    outcomes = Recommender.outcomes(h, watchLog.spans.value, now),
                    feedback = feedbackStore.feedback.value,
                )
            }
            if (favourites.isEmpty()) return@launch
            val got = FeedRepository.fetch(favourites)
            channelUploads.value = got.itemsKeeping(channelUploads.value)
            if (got.failedUrls.size < favourites.size) uploadsFetchedAt = now
        }
    }

    private companion object {
        const val UPLOADS_MAX_AGE_MS = 30 * 60 * 1000L
        const val RELOAD_AFTER_MS = 30 * 60 * 1000L

        /** What's popular changes by the hour; the lists are fetched again after this (pulling the list down, say). */
        const val POPULAR_MAX_AGE_MS = 30 * 60 * 1000L

        /** Videos whose up next lists are fetched for a page, when the suggestions left aren't enough for it. */
        const val EXPAND_PER_PAGE = 3
        const val MAX_EMPTY_PAGES = 3
        const val UP_NEXT_KEPT = 100
    }
}

/** How loading For you's next page is going: [error] says why the last didn't load; after [ended], none do. */
data class MorePages(val loading: Boolean = false, val error: String? = null, val ended: Boolean = false)

/**
 * YouTube's popular lists ([YouTubeRepository.popular]) as last fetched, at [fetchedAt]; whether
 * they're being fetched, why that last failed, and whether a fetch has finished yet ([done]).
 */
private data class PopularLists(
    val lists: List<List<VideoItem>> = emptyList(),
    val fetchedAt: Long = 0L,
    val loading: Boolean = false,
    val error: String? = null,
    val done: Boolean = false,
)

/**
 * What's popular on YouTube, as For you shows it when it has nothing of its own; [loading] until
 * it's been fetched, and [error] when that failed.
 */
data class PopularList(val videos: List<VideoItem> = emptyList(), val loading: Boolean = true, val error: String? = null)

/**
 * One load of the For you list: its shuffle, and on how many days each video had been shown
 * when it loaded. Both change only when it loads again (the app starting, pulling down, or
 * coming back to the tab after a while), so the videos you scroll past don't move the list
 * under your finger. Scrolled to its end, it gets pages added ([more]: the up next lists
 * fetched for each, of the videos in [expanded]).
 */
private class ListLoad(
    val seed: Long,
    val shown: Map<String, Int>,
    val more: List<List<List<VideoItem>>> = emptyList(),
    val expanded: Set<String> = emptySet(),
) {
    /** This load with one more page, for which [lists], the up next lists of [ids], were fetched. */
    fun withPage(ids: List<String>, lists: List<List<VideoItem>>) = ListLoad(seed, shown, more + listOf(lists), expanded + ids)
}

/** What the For you list is built from: the history, how each video in it went, and the load. */
private class ListInputs(val history: Map<String, WatchEntry>, val outcomes: Map<String, Outcome>, val load: ListLoad)

/**
 * Whether two inputs give the same recommendations: the same load, videos, up next lists, and
 * the same outcome for each video (finished, left early…). How far into a video you are
 * moves its suggestions' scores only a little, and rebuilding For you on it (every few seconds
 * while a video plays) reshuffled the list under your finger.
 */
private fun sameForRecommendations(a: ListInputs?, b: ListInputs?): Boolean {
    if (a == null || b == null) return a === b
    return a.load === b.load && a.history.size == b.history.size &&
        a.history.all { (id, e) -> b.history[id]?.related === e.related && a.outcomes[id]?.watched == b.outcomes[id]?.watched }
}

/**
 * These videos with their channel's avatar where they have none (the channels' feeds don't
 * give one, and the history didn't keep one before v0.6.0): from your subscriptions, or
 * another video of the channel in your history or its up next lists.
 */
internal fun List<VideoItem>.withAvatars(history: Map<String, WatchEntry>, subscriptions: List<Channel>): List<VideoItem> {
    if (all { it.channelAvatarUrl != null || it.channelUrl == null }) return this
    val known = HashMap<String, String>()
    fun note(v: VideoItem) {
        val url = v.channelUrl ?: return
        v.channelAvatarUrl?.let { known.putIfAbsent(url, it) }
    }
    history.values.forEach { e ->
        note(e.video)
        e.related.forEach(::note)
    }
    subscriptions.forEach { c -> c.avatarUrl?.let { known[c.url] = it } }
    return map { v -> if (v.channelAvatarUrl != null) v else v.copy(channelAvatarUrl = v.channelUrl?.let(known::get)) }
}

/**
 * Home tab: recommendations built from YouTube's suggestions for what you've watched. Each
 * video's ⋮ has Not interested and Don't recommend channel, with Undo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForYouTab(
    vm: ForYouViewModel,
    onOpenVideo: OpenVideo,
    onOpenChannel: (Channel) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Back after a while, the list loads afresh (ForYouViewModel.onTabShown).
    LifecycleResumeEffect(vm) {
        vm.onTabShown()
        onPauseOrDispose { vm.onTabHidden() }
    }
    val items = vm.list.collectAsStateWithLifecycle().value?.videos ?: return // the history is still loading
    val more by vm.more.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    /** Says what was done, with Undo. */
    fun done(message: String, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
    val moreOptions: MenuOptions = { video, close ->
        DropdownMenuItem(
            text = { Text("Not interested") },
            leadingIcon = { Icon(NotInterestedIcon, contentDescription = null) },
            onClick = {
                close()
                vm.notInterested(video)?.let { said -> done("Removed from For you") { vm.undo(said) } }
            },
        )
        if (video.channelUrl != null || video.uploader.isNotBlank()) {
            DropdownMenuItem(
                text = { Text("Don't recommend channel") },
                leadingIcon = { Icon(DontRecommendIcon, contentDescription = null) },
                onClick = {
                    close()
                    vm.hideChannel(video)?.let { said ->
                        done("For you won't show ${said.name.ifBlank { "this channel" }} again") { vm.undo(said) }
                    }
                },
            )
        }
    }

    Box(modifier) {
        RefreshBox(isRefreshing = false, onRefresh = vm::reshuffle, modifier = Modifier.fillMaxSize()) {
            if (items.isEmpty()) {
                PopularOnYouTube(vm, onOpenVideo, onOpenChannel, moreOptions)
            } else {
                VideoGrid(Modifier.fillMaxSize()) {
                    videoItems(
                        items,
                        onClick = onOpenVideo,
                        onChannelClick = onOpenChannel,
                        onShown = vm::onShown,
                        moreOptions = moreOptions,
                    )
                    // Like YouTube's home page: the next ones load as you reach the end.
                    if (!more.ended) loadMoreItem(more.loading, more.error, loaded = items.size, vm::loadMore)
                }
            }
        }
        // In a window of its own, over the dock.
        SnackbarHost(snackbar) { data -> GlassSnackbar(data) }
    }
}

/**
 * For you with nothing of its own yet (nothing watched, or nothing to suggest from what was):
 * what's popular on YouTube ([ForYouViewModel.popular]), under a line saying so, with the same
 * ⋮ menu. A spinner while it loads; if it can't, why, with Try again.
 */
@Composable
private fun PopularOnYouTube(vm: ForYouViewModel, onOpenVideo: OpenVideo, onOpenChannel: (Channel) -> Unit, moreOptions: MenuOptions) {
    LaunchedEffect(vm) { vm.wantPopular() }
    val popular by vm.popular.collectAsStateWithLifecycle()
    when {
        popular.videos.isNotEmpty() -> VideoGrid(Modifier.fillMaxSize()) {
            fullWidthItem(key = "popular_header") {
                Column(Modifier.padding(end = 16.dp, top = 4.dp)) {
                    Text("Popular on YouTube", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Watch a few videos and suggestions for them will show up here instead.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            videoItems(popular.videos, onClick = onOpenVideo, onChannelClick = onOpenChannel, onShown = vm::onShown, moreOptions = moreOptions)
        }
        popular.loading -> Box(Modifier.fillMaxSize().padding(barsPadding()), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        else -> EmptyMessage(
            "Nothing here yet",
            "Watch a few videos and YouTube's suggestions for them will show up here. The more you watch, the better it gets.",
        ) {
            // Why what's popular couldn't be shown meanwhile.
            popular.error?.let { error ->
                Text(
                    error,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 16.dp),
                )
                TextButton(onClick = vm::wantPopular) { Text("Try again") }
            }
        }
    }
}
