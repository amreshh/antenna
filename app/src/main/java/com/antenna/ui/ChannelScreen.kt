package com.antenna.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.antenna.data.Channel
import com.antenna.data.ChannelAbout
import com.antenna.data.ChannelTab
import com.antenna.data.PlaylistItem
import com.antenna.data.VideoItem

/**
 * A channel's page, opened from its avatar in the search results: who it is (its subscriber
 * count and description), a Subscribe button, and its tabs, as YouTube has them: its videos
 * (newest first), Shorts, live streams and playlists ([onOpenPlaylist]), each loading more as
 * you scroll; pull it down for the uploads since it loaded. Its bars are the tabs': [search]
 * (the search box) in the middle of the top bar, with its [suggestions], and [bottomBar] (the
 * tabs, with the mini player's place above them) along the bottom.
 */
@Composable
internal fun ChannelScreen(
    vm: ChannelViewModel,
    channel: Channel,
    onBack: () -> Unit,
    onOpenVideo: OpenVideo,
    onOpenPlaylist: (PlaylistItem) -> Unit,
    search: @Composable () -> Unit,
    suggestions: @Composable (backdrop: Backdrop, barBottom: Dp) -> Unit,
    bottomBar: @Composable (backdrop: Backdrop) -> Unit,
) {
    LaunchedEffect(channel.url) { vm.open(channel) }
    val state by vm.state.collectAsStateWithLifecycle()
    val subscriptions by vm.subscriptions.collectAsStateWithLifecycle()
    // Until open() has run, the state can still be the previously shown channel's.
    val current = state.channel?.url == channel.url
    val shown = state.channel?.takeIf { current } ?: channel
    val subscribed = subscriptions.any { it.url == shown.url }

    GlassScaffold(
        fields = Fields.ForYou,
        topBar = { backdrop, covered ->
            GlassTopBar(
                backdrop,
                covered,
                start = {
                    GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", onClick = onBack)
                    Text(
                        shown.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                },
                search = search,
            )
        },
        bottomBar = bottomBar,
        overlay = suggestions,
    ) {
        val tab = if (current) state.tab else ChannelTab.Videos
        // The row of tabs, once the page is loaded: not for a channel with only one.
        val withTabs = current && state.about != null && state.tabs.size > 1
        // Each tab keeps its own place in its list while another is shown.
        val tabPlaces = rememberSaveableStateHolder()
        // Scrolled past the header: a tab shown for the first time starts with its row of tabs
        // at the top too, where the finger that picked it is, rather than back at the header.
        var pastHeader by rememberSaveable { mutableStateOf(false) }
        // How far the row of tabs is scrolled sideways (a narrow phone), in the list and over it.
        val tabsScroll = rememberScrollState()
        // A tab with nothing to show yet is as tall as the window, so its row of tabs can stay at
        // the top of the page while it loads, as it was when it was picked.
        val fill = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
        // Pulled down: the page loads again, for new uploads; what it shows stays meanwhile.
        RefreshBox(isRefreshing = current && state.refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
            tabPlaces.SaveableStateProvider(tab.name) {
                val grid = rememberLazyGridState(initialFirstVisibleItemIndex = if (pastHeader && withTabs) TABS else 0)
                LaunchedEffect(grid) { snapshotFlow { grid.firstVisibleItemIndex > 0 }.collect { pastHeader = it } }
                // The row of tabs scrolled up under the top bar.
                val tabsUnder by remember(grid) {
                    derivedStateOf { grid.firstVisibleItemIndex > TABS || (grid.firstVisibleItemIndex == TABS && grid.firstVisibleItemScrollOffset > 0) }
                }
                val content: LazyGridScope.() -> Unit = {
                    fullWidthItem(key = "header") {
                        ChannelHeader(
                            shown,
                            about = state.about?.takeIf { current },
                            subscribed = subscribed,
                            onToggleSubscribe = vm::toggleSubscribe,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                    if (current) channelTabs(state, vm, channel, onOpenVideo, onOpenPlaylist, tabsScroll, fill)
                }
                // Shorts are tall, so more of them go across.
                if (tab == ChannelTab.Shorts) ShortsGrid(Modifier.fillMaxSize(), grid, content)
                else VideoGrid(Modifier.fillMaxSize(), grid, content)
                // Scrolled up to the top bar, the row of tabs stays in sight below it, over the
                // list, where it was in it: the grid's top and side padding.
                if (withTabs && tabsUnder) {
                    ChannelTabRow(
                        state.tabs,
                        state.tab,
                        onSelect = vm::showTab,
                        scroll = tabsScroll,
                        modifier = Modifier.padding(top = LocalBars.current.top),
                        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp),
                    )
                }
            }
        }
    }
}

/** Where the row of tabs is in the channel page's list: after the header. */
private const val TABS = 1

/**
 * The page under the channel's header, once it's loaded: its tabs ([TABS]), and what the one
 * shown has: its videos, Shorts or streams, or its playlists; more as they're scrolled to the
 * end. While a tab has nothing to show yet, or none, what it says takes the window's height
 * ([fill]).
 */
private fun LazyGridScope.channelTabs(
    state: ChannelUiState,
    vm: ChannelViewModel,
    channel: Channel,
    onOpenVideo: OpenVideo,
    onOpenPlaylist: (PlaylistItem) -> Unit,
    tabsScroll: ScrollState,
    fill: Dp,
) {
    val error = state.error
    if (state.about == null) {
        // Not loaded yet, or it didn't load.
        fullWidthItem(key = "error") {
            if (error != null) {
                Column(Modifier.padding(16.dp)) {
                    Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(TAG_CHANNEL_ERROR))
                    TextButton(onClick = { vm.open(channel) }) { Text("Try again") }
                }
            } else if (state.loading) {
                Spinner()
            }
        }
        return
    }
    if (state.tabs.size > 1) {
        fullWidthItem(key = "tabs") { ChannelTabRow(state.tabs, state.tab, onSelect = vm::showTab, scroll = tabsScroll) }
    }
    if (error != null) {
        // Pulled down, but the page didn't come again: what it had stays.
        fullWidthItem(key = "refresh_error") {
            Text("Couldn't refresh: $error", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
    if (state.tabs.isEmpty()) {
        fullWidthItem(key = "empty") { Text("This channel has no videos.", Modifier.padding(16.dp)) }
        return
    }
    val list = state.shown
    when (state.tab) {
        ChannelTab.Videos, ChannelTab.Live -> videoItems(list.items.filterIsInstance<VideoItem>(), onClick = onOpenVideo)
        ChannelTab.Shorts -> shortItems(list.items.filterIsInstance<VideoItem>(), onClick = onOpenVideo)
        ChannelTab.Playlists -> playlistItems(list.items.filterIsInstance<PlaylistItem>(), onClick = onOpenPlaylist, withUploader = false)
    }
    val tabError = list.error
    val nothing = Modifier.heightIn(min = fill)
    when {
        tabError != null -> fullWidthItem(key = "tab_error") {
            Column(nothing.padding(16.dp)) {
                Text(tabError, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(TAG_CHANNEL_ERROR))
                TextButton(onClick = vm::retryTab) { Text("Try again") }
            }
        }
        list.items.isEmpty() && list.loading -> fullWidthItem(key = "tab_loading") { Box(nothing) { Spinner() } }
        // Pulled down from a tab with nothing (yet): the spinner at the top says it's coming.
        list.items.isEmpty() && !state.refreshing -> fullWidthItem(key = "empty") { Text(state.tab.empty, nothing.padding(16.dp)) }
        // At the bottom: the next page, or why it didn't load, with Try again.
        list.loading || list.canLoadMore -> loadMoreItem(list.loading, list.moreError, loaded = list.items.size, onLoadMore = vm::loadMore)
    }
}

@Composable
private fun Spinner() {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/** A channel tab's name, as YouTube's channel pages have it. */
internal val ChannelTab.label: String
    get() = when (this) {
        ChannelTab.Videos -> "Videos"
        ChannelTab.Shorts -> "Shorts"
        ChannelTab.Live -> "Live"
        ChannelTab.Playlists -> "Playlists"
    }

/** What a channel tab with nothing in it says. */
private val ChannelTab.empty: String
    get() = when (this) {
        ChannelTab.Videos -> "This channel has no videos."
        ChannelTab.Shorts -> "This channel has no Shorts."
        ChannelTab.Live -> "This channel has no live streams."
        ChannelTab.Playlists -> "This channel has no playlists."
    }

/**
 * The channel's tabs (Videos · Shorts · Live · Playlists, those it has) in a glass pill like
 * the Subscriptions tab's Videos · Shorts. Over the list, below the top bar, it's drawn over the
 * page as it is there, so what scrolls under it is out of sight. It scrolls sideways ([scroll])
 * when it doesn't fit (a narrow phone).
 */
@Composable
private fun ChannelTabRow(
    tabs: List<ChannelTab>,
    selected: ChannelTab,
    onSelect: (ChannelTab) -> Unit,
    scroll: ScrollState,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val page = LocalPage.current
    val glass = glassColors()
    Box(
        modifier
            .fillMaxWidth()
            .then(if (page != null) Modifier.pageBehind(page, glass) else Modifier.background(MaterialTheme.colorScheme.background))
            .padding(contentPadding)
            .horizontalScroll(scroll)
            .padding(vertical = 8.dp),
    ) {
        CompositionLocalProvider(LocalAnalytics provides analyticsColors()) {
            PillTabs(options = tabs, selected = selected, onSelect = onSelect, label = { it.label })
        }
    }
}

/** The channel page's name and error message (the page's, or its tab's), for the smoke test. */
internal const val TAG_CHANNEL_NAME = "channel_name"
internal const val TAG_CHANNEL_ERROR = "channel_error"

/**
 * Who the channel is, like YouTube's channel pages: its picture, its name with its subscriber
 * count under it, and its description on a line under those ([about], once the page has
 * loaded), with the Subscribe button beside them.
 */
@Composable
private fun ChannelHeader(
    channel: Channel,
    about: ChannelAbout?,
    subscribed: Boolean,
    onToggleSubscribe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ChannelAvatar(channel.avatarUrl, Modifier.size(72.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        channel.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(TAG_CHANNEL_NAME),
                    )
                    about?.let { SubscriberCount(it.subscriberCount, Modifier.padding(top = 2.dp)) }
                }
                var confirm by remember { mutableStateOf(false) }
                if (subscribed) {
                    OutlinedButton(onClick = { confirm = true }) { Text("Subscribed") }
                } else {
                    Button(onClick = onToggleSubscribe) { Text("Subscribe") }
                }
                if (confirm && subscribed) ConfirmUnsubscribe(channel.name, onConfirm = onToggleSubscribe, onDismiss = { confirm = false })
            }
            // Under the name and the button both: as wide as there's room for.
            about?.let { ChannelDescription(channel.name, it.description, Modifier.padding(top = 4.dp)) }
        }
    }
}
