package com.antenna.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.antenna.data.SeenUploads
import com.antenna.data.channelsWithNewUploads
import com.antenna.data.newActivityOrder
import com.antenna.data.newUploads
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.produceState
import com.antenna.data.ChannelTopics
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material.icons.filled.MoreVert
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.antenna.data.Channel
import com.antenna.data.ChannelAbout
import com.antenna.data.Prefs
import com.antenna.data.VideoItem
import com.antenna.data.WatchHistoryStore
import com.antenna.data.WatchLogStore
import com.antenna.data.channelFeed
import com.antenna.data.videoIdOf
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.LayoutDirection
import com.antenna.data.watchTimeByChannel
import com.antenna.data.withStreams
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.RadioButton
import androidx.compose.ui.semantics.selected
import com.antenna.data.ChannelCategories

/** How the channel list next to the feed is ordered. */
private enum class ChannelSort(val label: String) {
    /**
     * Channels with uploads you haven't seen first, then the rest, like YouTube's "New
     * activity"; in each, the ones you watch most first, then newest upload first.
     */
    NewActivity("New activity"),
    Alphabetical("A–Z"),

    /**
     * Grouped by YouTube's categories, like the Analytics card (ChannelTopics guesses them),
     * the categories you watch the most first; in each, the channels you watch the most first
     * (by watch time, as Analytics counts it). Each category's heading stays in sight while its
     * channels scroll, and folds them away.
     */
    Categories("Categories"),
}

/**
 * The Subscriptions tab: newest uploads from every channel you follow, and the channels (by new
 * activity, A–Z or category): listed on the left where there's room, else in a row that scrolls
 * sideways over the feed. Tapping one shows only its videos.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedTab(
    vm: FeedViewModel,
    onOpenVideo: OpenVideo,
    onOpenChannel: (Channel) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // re-read each time the tab is shown, so the Settings toggle applies immediately
    val hideWatched = remember { Prefs(context).hideWatched }
    val history = remember(context) { WatchHistoryStore.get(context) }
    // Only which videos are finished: the history changes every few seconds while one plays.
    val watched by remember(history) {
        history.entries.map { entries -> entries.filterValues { it.isWatched }.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    // How many of each channel's videos are in your history, by its url: the ones you watch most
    // go first in the list. Counted when the tab opens (once the history has loaded), so the
    // list is in that order from the start and doesn't move under your finger as you watch.
    val historyLoaded by history.loaded.collectAsStateWithLifecycle()
    val watchedPerChannel = remember(history, historyLoaded) {
        history.entries.value.values.mapNotNull { it.video.channelUrl }.groupingBy { it }.eachCount()
    }
    // And how long you've watched each one, for the Categories order: counted then too, once the
    // watch log (for the live streams) has loaded as well.
    val watchLog = remember(context) { WatchLogStore.get(context) }
    val logLoaded by produceState(false, watchLog) {
        watchLog.awaitLoaded()
        value = true
    }
    val watchTimePerChannel = remember(history, historyLoaded, logLoaded) {
        watchTimeByChannel(history.entries.value.values, watchLog.spans.value)
    }
    // The order, and the categories folded away in the Categories one, as they were left.
    val prefs = remember(context) { Prefs(context) }
    var sort by remember(prefs) { mutableStateOf(ChannelSort.entries.firstOrNull { it.name == prefs.channelSort } ?: ChannelSort.NewActivity) }
    val onSort = { s: ChannelSort ->
        sort = s
        prefs.channelSort = s.name
    }
    /** The categories folded away in the list, in the Categories order. */
    var folded by remember(prefs) { mutableStateOf(prefs.foldedCategories) }
    val onFold = { topic: String ->
        folded = if (topic in folded) folded - topic else folded + topic
        prefs.foldedCategories = folded
    }
    /** The channel picked in the list (its url), or null for all of them. */
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    // The channels are listed beside the feed in a wide window, and over it in a narrow one.
    // One you've unsubscribed from since counts as none.
    val wide = isWideWindow()
    val selected = picked?.takeIf { url -> channels.any { it.url == url } }
    /** The part of the feed picked in the pill above it. */
    var part by rememberSaveable { mutableStateOf(FeedPart.Videos) }

    // Channels with an upload you haven't seen get a blue dot in the list. The channel open in
    // it has its uploads seen, and any that come in while it's open.
    val seenUploads = remember(context) { SeenUploads.get(context) }
    val seen by seenUploads.seen.collectAsStateWithLifecycle()
    val withNew = remember(state.items, seen, watched) { channelsWithNewUploads(state.items, seen, System.currentTimeMillis(), watched) }
    val selectedUploads = remember(state.items, selected) { selected?.let { c -> state.items.filter { it.channelUrl == c } } }
    LaunchedEffect(selected, selectedUploads) {
        if (selected != null && selectedUploads != null) seenUploads.markSeen(selected, selectedUploads)
    }
    /**
     * The new uploads (ids) the picked channel had when it was picked, and the parts of its
     * videos shown since: the pill has a dot on the others with one of them, or a new Short
     * would leave you looking for it among the videos.
     */
    var newWhenPicked by remember { mutableStateOf(emptySet<String>()) }
    var partsSeen by remember { mutableStateOf(emptySet<FeedPart>()) }
    /**
     * The channel picked while it had new uploads: in the New activity order it stays with the
     * new ones while it's open, so it doesn't drop away under your finger, and goes down with
     * the ones you've seen when you pick another.
     */
    var keptNew by rememberSaveable { mutableStateOf<String?>(null) }
    val onSelect = { url: String? ->
        keptNew = url?.takeIf { it in withNew }
        if (url != picked) {
            newWhenPicked = newUploads(state.items.filter { it.channelUrl == url }, seen, System.currentTimeMillis(), watched)
                .mapNotNullTo(HashSet()) { videoIdOf(it.url) }
            partsSeen = emptySet()
            part = FeedPart.Videos // rather than another channel's Shorts or Live
        }
        picked = url
    }

    val channelVideos by vm.channelVideos.collectAsStateWithLifecycle()
    /** The picked channel's Videos tab as far as it's loaded: it goes back further than its feed. */
    val more = selected?.let { channelVideos[it] ?: ChannelVideos() }
    val channelStreams by vm.channelStreams.collectAsStateWithLifecycle()
    /** And its Live tab, if it has one. */
    val moreStreams = selected?.takeIf { more?.hasLive == true }?.let { channelStreams[it] ?: ChannelVideos() }
    // Its subscriber count and description, for the header above its videos, come with that
    // tab's first page.
    LaunchedEffect(selected) { selected?.let(vm::channelPicked) }
    val visible = remember(state.items, more?.videos, moreStreams?.videos, watched, hideWatched, selected, channels) {
        // The feed doesn't come with avatars, but the subscriptions mostly have them.
        val avatars = channels.associate { it.url to it.avatarUrl }
        val shown = if (selected == null) state.items
        else {
            val streamsTab = moreStreams?.videos.orEmpty()
            val (streams, videos) = state.items.filter { it.channelUrl == selected }.withStreams(streamsTab).partition { it.isStream }
            channelFeed(videos, more?.videos.orEmpty()) + channelFeed(streams, streamsTab)
        }
        shown
            .filterNot { v -> hideWatched && videoIdOf(v.url)?.let { it in watched } == true }
            .map { v -> if (v.channelAvatarUrl != null) v else v.copy(channelAvatarUrl = avatars[v.channelUrl]) }
    }
    // Shorts on their own, so they don't crowd out the videos; and live streams, like YouTube.
    val parts = remember(visible, moreStreams == null) { feedParts(visible, withLive = moreStreams != null) }
    val shownPart = part.takeIf { it in parts } ?: FeedPart.Videos
    LaunchedEffect(selected, shownPart) { partsSeen += shownPart }
    val partsWithNew = remember(parts, newWhenPicked, partsSeen, shownPart) {
        parts.filter { (p, items) -> p != shownPart && p !in partsSeen && items.any { videoIdOf(it.url) in newWhenPicked } }.keys
    }
    val feed = @Composable { m: Modifier, strip: (@Composable () -> Unit)? ->
        FeedGrid(
            state, parts, shownPart,
            partsWithNew = partsWithNew,
            onPart = { part = it },
            onRefresh = vm::refresh, onOpenVideo = onOpenVideo, onOpenChannel = onOpenChannel,
            onVideoShown = vm::lengthWanted,
            more = if (shownPart == FeedPart.Live) moreStreams else more,
            about = more?.about,
            channel = selected?.let { url -> channels.firstOrNull { it.url == url } },
            onUnsubscribe = { channel ->
                onSelect(null)
                vm.unsubscribe(channel)
            },
            onLoadMore = { selected?.let(if (shownPart == FeedPart.Live) vm::loadMoreStreams else vm::loadMoreVideos) },
            channelStrip = strip,
            modifier = m,
        )
    }
    // The watched videos that have a category, for the Categories order: it changes only when
    // one is added, not with every position saved while a video plays.
    val categorized by remember(history) {
        history.entries.map { entries -> entries.values.filter { it.category != null } }
            .distinctUntilChanged { a, b -> a.size == b.size && a.mapTo(HashSet()) { it.video.url } == b.mapTo(HashSet()) { it.video.url } }
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val guessed by produceState<Map<String, String>?>(null, sort, channels, state.items, categorized) {
        value = if (sort != ChannelSort.Categories) null
        else withContext(Dispatchers.Default) { ChannelTopics.of(channels, state.items, categorized) }
    }
    // The categories channels were moved to, where the guess was wrong: in its place.
    val categories = remember(context) { ChannelCategories.get(context) }
    val chosen by categories.chosen.collectAsStateWithLifecycle()
    val topics = remember(guessed, chosen) { guessed?.let { ChannelTopics.withChosen(it, chosen) } }
    /** The channel being moved to another category (its url), while it's asked where to. */
    var moving by rememberSaveable { mutableStateOf<String?>(null) }
    // In the Categories order, a long press on a channel moves it to another.
    val onMove = { url: String -> moving = url }.takeIf { sort == ChannelSort.Categories }
    /**
     * For the Categories order: (category, its channels), the categories you watch the most
     * first and Other last; in each, the channels you watch the most first, then A–Z.
     */
    val groups = remember(topics, channels, watchTimePerChannel) {
        topics?.let { t -> ChannelTopics.groups(channels, t, watchTimePerChannel) }
    }
    val sortedChannels = remember(channels, state.items, sort, groups, withNew, keptNew, watchedPerChannel) {
        when (sort) {
            ChannelSort.Categories -> groups?.flatMap { it.second } ?: channels.sortedBy { it.name.lowercase() }
            ChannelSort.Alphabetical -> channels.sortedBy { it.name.lowercase() }
            ChannelSort.NewActivity -> newActivityOrder(channels, state.items, keptNew?.let { withNew + it } ?: withNew, watchedPerChannel)
        }
    }

    if (channels.isEmpty()) {
        Column(
            modifier.padding(barsPadding()).padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("No subscriptions yet", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Open any video and tap Subscribe, or import your existing YouTube " +
                    "subscriptions from Google Takeout.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onManage) { Text("Import subscriptions") }
        }
        return
    }

    moving?.let { url -> channels.firstOrNull { it.url == url } }?.let { channel ->
        val guess = guessed?.get(channel.url)
        CategoryDialog(
            channel.name,
            guess = guess,
            chosen = chosen[channel.url],
            onChoose = { category ->
                categories.choose(channel.url, category)
                moving = null
                (category ?: guess)?.let { GlassToast.show("Moved ${channel.name} to $it") }
            },
            onDismiss = { moving = null },
        )
    }

    if (wide) {
        Row(modifier) {
            ChannelList(
                sortedChannels,
                groups = groups.takeIf { sort == ChannelSort.Categories },
                folded = folded,
                onFold = onFold,
                onMove = onMove,
                sort = sort,
                onSort = onSort,
                selected = selected,
                onSelect = onSelect,
                withNew = withNew,
                modifier = Modifier.width(280.dp).fillMaxHeight(),
            )
            feed(Modifier.weight(1f).fillMaxHeight(), null)
        }
    } else {
        feed(modifier) {
            ChannelStrip(sortedChannels, sort = sort, onSort = onSort, selected = selected, onSelect = onSelect, withNew = withNew, onMove = onMove)
        }
    }
}

/**
 * Where a channel goes in the Categories order, and in the Analytics tab's categories, for a
 * guess that's wrong: back to the guess ([guess], "Automatic"), or one of YouTube's categories,
 * or Other. [chosen] is the one it's been put in, if any. Tapping one puts it there.
 */
@Composable
private fun CategoryDialog(channelName: String, guess: String?, chosen: String?, onChoose: (String?) -> Unit, onDismiss: () -> Unit) {
    FrostedDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to category") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Text(
                    channelName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                CategoryOption(if (guess != null) "Automatic ($guess)" else "Automatic", selected = chosen == null) { onChoose(null) }
                (ChannelTopics.CATEGORIES + ChannelTopics.OTHER).forEach { category ->
                    CategoryOption(category, selected = chosen == category) { onChoose(category) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CategoryOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * The channels you follow, beside the feed: tap one to see only its videos. A blue dot marks
 * the ones with uploads you haven't seen ([withNew]). In the Categories order ([groups]), each
 * category's heading stays at the top while its channels scroll under it, and tapping it folds
 * them away ([folded], [onFold]) or brings them back.
 */
@Composable
private fun ChannelList(
    channels: List<Channel>,
    /** The Categories order's groups: shown under their category's heading. */
    groups: List<Pair<String, List<Channel>>>?,
    folded: Set<String>,
    onFold: (String) -> Unit,
    /** Moves a channel (its url) to another category, after a long press on it; null when it can't be. */
    onMove: ((String) -> Unit)?,
    sort: ChannelSort,
    onSort: (ChannelSort) -> Unit,
    selected: String?,
    onSelect: (String?) -> Unit,
    withNew: Set<String>,
    modifier: Modifier = Modifier,
) {
    val bars = LocalBars.current
    val list = rememberLazyListState()
    Column(modifier) {
        ChannelSortButton(sort, onSort, Modifier.padding(start = 8.dp, top = bars.top + 4.dp))
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = bars.bottom + 4.dp)) {
            item(key = "all") {
                ChannelEntry(
                    name = "All channels",
                    selected = selected == null,
                    onClick = { onSelect(null) },
                ) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
            }
            @Composable
            fun Entry(channel: Channel, modifier: Modifier) = ChannelEntry(
                name = channel.name,
                selected = selected == channel.url,
                onClick = { onSelect(channel.url) },
                onLongClick = onMove?.let { move -> { move(channel.url) } },
                newUploads = channel.url in withNew,
                modifier = modifier,
            ) {
                ChannelAvatar(channel.avatarUrl, Modifier.size(32.dp))
            }
            if (groups != null) {
                // Where each heading is in the list: after All, and the groups above it.
                var at = 1
                groups.forEach { (topic, inIt) ->
                    val heading = at
                    val isFolded = topic in folded
                    stickyHeader(key = "topic:$topic", contentType = "topic") {
                        CategoryHeading(
                            topic,
                            channels = inIt.size,
                            folded = isFolded,
                            // Folded away, its channels' dots would be out of sight.
                            newUploads = isFolded && inIt.any { it.url in withNew },
                            onFold = {
                                // Folding the one at the top while its channels scroll under it: it
                                // goes back to its place in the list, with the categories after
                                // it under it, rather than staying over channels not in it.
                                val over = list.firstVisibleItemIndex > heading ||
                                    (list.firstVisibleItemIndex == heading && list.firstVisibleItemScrollOffset > 0)
                                onFold(topic)
                                if (!isFolded && over) list.requestScrollToItem(heading)
                            },
                            modifier = Modifier.animateItem(),
                        )
                    }
                    if (!isFolded) items(inIt, key = { it.url }, contentType = { "channel" }) { Entry(it, Modifier.animateItem()) }
                    at += 1 + if (isFolded) 0 else inIt.size
                }
            } else {
                // Sliding to their new places when the order changes (a channel's uploads seen).
                items(channels, key = { it.url }) { Entry(it, Modifier.animateItem()) }
            }
        }
    }
}

/**
 * A category's heading in the channel list, with how many [channels] it has: it stays at the
 * top while they scroll under it (drawn over the page as it is there, so they go out of sight
 * under it), and tapping it folds them away or brings them back. Its arrow points down at
 * them, or along it when they're folded. A blue dot when [folded] channels have [newUploads].
 */
@Composable
private fun CategoryHeading(
    topic: String,
    channels: Int,
    folded: Boolean,
    newUploads: Boolean,
    onFold: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val page = LocalPage.current
    val glass = glassColors()
    val along = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 90f else -90f
    val turn by animateFloatAsState(if (folded) along else 0f, label = "category arrow")
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier
            .fillMaxWidth()
            .then(if (page != null) Modifier.pageBehind(page, glass) else Modifier.background(MaterialTheme.colorScheme.background))
            .padding(top = 8.dp, bottom = 2.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .clickable(onClickLabel = if (folded) "Expand" else "Collapse", onClick = onFold)
                .semantics {
                    heading()
                    stateDescription = if (folded) "Collapsed" else "Expanded"
                }
                .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                topic,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (newUploads) NewUploadsDot(ring = Color.Transparent, Modifier.semantics { contentDescription = "New uploads" })
            Text(
                "$channels",
                style = MaterialTheme.typography.labelMedium,
                color = muted,
                modifier = Modifier.semantics { contentDescription = if (channels == 1) "1 channel" else "$channels channels" },
            )
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = muted, modifier = Modifier.size(20.dp).rotate(turn))
        }
    }
}

/** The order of the channels ("New activity ⌄"): tap to pick another. Over the list of them, and over the row of them on a phone. */
@Composable
private fun ChannelSortButton(sort: ChannelSort, onSort: (ChannelSort) -> Unit, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(onClick = { menu = true }) {
            Text(sort.label, style = MaterialTheme.typography.titleSmall)
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Sort channels")
        }
        GlassMenu(expanded = menu, onDismissRequest = { menu = false }) {
            ChannelSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        onSort(option)
                        menu = false
                    },
                )
            }
        }
    }
}

/**
 * The channels you follow in a row that scrolls sideways, at the top of the feed, where there
 * isn't room for their list beside it (a phone held upright): the same as the list, with the
 * order over it, All first, then each channel's picture with its name under it and a blue dot
 * for new uploads. The one picked is highlighted, as in the list.
 */
@Composable
private fun ChannelStrip(
    channels: List<Channel>,
    sort: ChannelSort,
    onSort: (ChannelSort) -> Unit,
    selected: String?,
    onSelect: (String?) -> Unit,
    withNew: Set<String>,
    /** Moves a channel (its url) to another category, after a long press on it; null when it can't be. */
    onMove: ((String) -> Unit)?,
) {
    Column(Modifier.fillMaxWidth()) {
        ChannelSortButton(sort, onSort, Modifier.offset(x = (-12).dp))
        // Out to the screen's edges, past the grid's padding, so it scrolls from edge to edge.
        LazyRow(
            Modifier.layout { measurable, constraints ->
                val bleed = StripBleed.roundToPx()
                val placeable = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + 2 * bleed, minWidth = constraints.minWidth + 2 * bleed))
                layout(constraints.maxWidth, placeable.height) { placeable.place(-bleed, 0) }
            },
            contentPadding = PaddingValues(horizontal = StripBleed - 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "all") {
                StripEntry("All", selected = selected == null, onClick = { onSelect(null) }) {
                    Box(
                        Modifier.size(StripAvatar).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                }
            }
            items(channels, key = { it.url }) { channel ->
                StripEntry(
                    channel.name,
                    selected = selected == channel.url,
                    onClick = { onSelect(channel.url) },
                    onLongClick = onMove?.let { move -> { move(channel.url) } },
                    newUploads = channel.url in withNew,
                    modifier = Modifier.animateItem(),
                ) {
                    ChannelAvatar(channel.avatarUrl, Modifier.size(StripAvatar))
                }
            }
        }
    }
}

/** How far the row of channels reaches past the grid's padding: out to the screen's edges. */
private val StripBleed = 16.dp
private val StripAvatar = 48.dp

/** A channel in the row of them ([ChannelStrip]): its picture with its name under it; highlighted when picked, as in the list. */
@Composable
private fun StripEntry(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    newUploads: Boolean = false,
    icon: @Composable () -> Unit,
) {
    val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background
    Column(
        modifier
            .width(72.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) background else Color.Transparent)
            .semantics { this.selected = selected }
            .combinedClickable(role = Role.Tab, onLongClickLabel = onLongClick?.let { MOVE_LABEL }, onLongClick = onLongClick, onClick = onClick)
            .semantics { if (newUploads) stateDescription = "New uploads" }
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            icon()
            if (newUploads) NewUploadsDot(ring = background, Modifier.align(Alignment.BottomEnd).offset(x = 1.dp, y = 1.dp))
        }
        Text(
            name,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun ChannelEntry(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    newUploads: Boolean = false,
    icon: @Composable () -> Unit,
) {
    val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(if (selected) background else Color.Transparent)
            .combinedClickable(onLongClickLabel = onLongClick?.let { MOVE_LABEL }, onLongClick = onLongClick, onClick = onClick)
            .semantics { if (newUploads) stateDescription = "New uploads" }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box {
            icon()
            if (newUploads) NewUploadsDot(ring = background, Modifier.align(Alignment.BottomEnd).offset(x = 1.dp, y = 1.dp))
        }
        Text(
            name,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** What a long press on a channel does, in the Categories order. */
private const val MOVE_LABEL = "Move to category"

/**
 * YouTube's blue dot for a channel with new uploads, on its avatar's corner: ringed with the
 * row's own colour ([ring]), so it stands apart from the picture.
 */
@Composable
private fun NewUploadsDot(ring: Color, modifier: Modifier = Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Box(
        modifier
            .size(12.dp)
            .background(ring, CircleShape)
            .padding(2.dp)
            .background(if (dark) Color(0xFF3EA6FF) else Color(0xFF065FD4), CircleShape),
    )
}

/** The parts of the feed, named as the tabs of YouTube's channel pages: one shows at a time. */
internal enum class FeedPart { Videos, Shorts, Live }

/**
 * [items], newest first, by the part of the feed they're in, for the parts there are: Videos
 * always; Shorts when there are any; Live when there are streams, or [withLive] (the channel
 * picked has a Live tab, which may not have loaded yet).
 */
internal fun feedParts(items: List<VideoItem>, withLive: Boolean): Map<FeedPart, List<VideoItem>> {
    val by = items.groupBy { if (it.isShort) FeedPart.Shorts else if (it.isStream) FeedPart.Live else FeedPart.Videos }
    return FeedPart.entries.filter { it == FeedPart.Videos || it in by || (it == FeedPart.Live && withLive) }.associateWith { by[it].orEmpty() }
}

/**
 * The feed, newest first: its videos, or its Shorts or live streams ([part], picked in the pill
 * above, when there are any), with the refresh progress and any errors at the top.
 * [onVideoShown] hears of each video as it comes on screen (to fill in its length). With a
 * channel picked, [more] is its Videos or Live tab, as [part] is: the end of the list coming on
 * screen loads more of it ([onLoadMore]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedGrid(
    state: FeedUiState,
    parts: Map<FeedPart, List<VideoItem>>,
    part: FeedPart,
    /** Those with a new upload you haven't looked at: a dot on the pill. */
    partsWithNew: Set<FeedPart>,
    onPart: (FeedPart) -> Unit,
    onRefresh: () -> Unit,
    onOpenVideo: OpenVideo,
    onOpenChannel: (Channel) -> Unit,
    onVideoShown: (VideoItem) -> Unit,
    more: ChannelVideos?,
    /** The picked channel, and what's known about it, for the header above its videos. */
    about: ChannelAbout?,
    channel: Channel?,
    onUnsubscribe: (Channel) -> Unit,
    onLoadMore: () -> Unit,
    /** The channels in a row, at the top of the list (a phone held upright), or null. */
    channelStrip: (@Composable () -> Unit)?,
    modifier: Modifier,
) {
    val bars = LocalBars.current
    // The picked channel and the Videos / Shorts / Live pill stay in place above the list, below the
    // top bar: the list scrolls under them no further, so the bar stays clear.
    val above = channel != null || parts.size > 1
    RefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = modifier) {
        Column(Modifier.fillMaxSize()) {
            if (above) Spacer(Modifier.height(bars.top))
            channel?.let { PickedChannelHeader(it, about, onOpenChannel, onUnsubscribe, Modifier.padding(horizontal = 16.dp)) }
            if (parts.size > 1) FeedParts(parts.keys.toList(), part, partsWithNew, onPart, Modifier.padding(horizontal = 16.dp))
            CompositionLocalProvider(LocalBars provides if (above) bars.copy(top = 0.dp, cover = null) else bars) {
                // Each part from its top, rather than where the one before was scrolled to.
                key(part) {
                    FeedList(state, parts[part].orEmpty(), part, onOpenVideo, onOpenChannel, onVideoShown, more, onLoadMore, channelStrip, Modifier.weight(1f))
                }
            }
        }
    }
}

/** The feed's videos, or its Shorts or streams ([part]), with the refresh's progress and errors at the top. */
@Composable
private fun FeedList(
    state: FeedUiState,
    videos: List<VideoItem>,
    part: FeedPart,
    onOpenVideo: OpenVideo,
    onOpenChannel: (Channel) -> Unit,
    onVideoShown: (VideoItem) -> Unit,
    more: ChannelVideos?,
    onLoadMore: () -> Unit,
    channelStrip: (@Composable () -> Unit)?,
    modifier: Modifier,
) {
    if (part == FeedPart.Shorts) {
        ShortsGrid(modifier) {
            channelStrip?.let { strip -> fullWidthItem(key = "channels") { strip() } }
            feedStatus(state)
            shortItems(videos, onClick = onOpenVideo)
        }
    } else {
        VideoGrid(modifier) {
            channelStrip?.let { strip -> fullWidthItem(key = "channels") { strip() } }
            feedStatus(state)
            videoItems(
                videos,
                onClick = onOpenVideo,
                onChannelClick = onOpenChannel,
                onShown = onVideoShown,
            )
            // Until all of the picked channel's tab is loaded.
            if (more != null && (more.hasMore || more.loading || more.error != null)) {
                loadMoreItem(more.loading, more.error, loaded = more.videos.size, onLoadMore)
            }
        }
    }
}

/**
 * Above the picked channel's videos, like YouTube's: its picture and name, View channel and its
 * subscriber count, its description on a line under them ([about], once its Videos tab's first
 * page has loaded), and the player's Subscribe button, on (the channel is one you subscribe
 * to): tapping it unsubscribes, after asking.
 */
@Composable
private fun PickedChannelHeader(
    channel: Channel,
    about: ChannelAbout?,
    onOpenChannel: (Channel) -> Unit,
    onUnsubscribe: (Channel) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirm by remember { mutableStateOf(false) }
    // Growing smoothly when the description comes, rather than the videos jumping down.
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp).animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { onOpenChannel(channel) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PickedAvatarGap),
            ) {
                ChannelAvatar(channel.avatarUrl, Modifier.size(PickedAvatar))
                Column {
                    Text(channel.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("View channel", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        about?.let { SubscriberCount(it.subscriberCount) }
                    }
                }
            }
            ToggleIcon(on = true, onToggle = { confirm = true }, icon = SubscribedIcon, label = "Subscribe")
        }
        // In line with the name, and under the Subscribe button too.
        about?.let { ChannelDescription(channel.name, it.description, Modifier.padding(start = PickedAvatar + PickedAvatarGap, top = 2.dp)) }
    }
    if (confirm) ConfirmUnsubscribe(channel.name, onConfirm = { onUnsubscribe(channel) }, onDismiss = { confirm = false })
}

/** The picked channel's picture, and the gap between it and the name. */
private val PickedAvatar = 48.dp
private val PickedAvatarGap = 12.dp

/**
 * Asks before unsubscribing from [channelName], as YouTube does, wherever it's a tap away: a
 * mis-tap would drop the channel unseen, and subscribing again counts it as new from then on.
 */
@Composable
internal fun ConfirmUnsubscribe(channelName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    FrostedDialog(
        onDismissRequest = onDismiss,
        text = { Text("Unsubscribe from $channelName?") },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text("Unsubscribe") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** How the refresh is going, and what went wrong, above the feed. */
private fun LazyGridScope.feedStatus(state: FeedUiState) {
    state.progress?.let { (done, total) ->
        fullWidthItem {
            Column(Modifier.padding(vertical = 8.dp)) {
                LinearProgressIndicator(
                    progress = { if (total == 0) 0f else done.toFloat() / total },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Checking channels $done / $total",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
    state.error?.let { err ->
        fullWidthItem {
            Text(err, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 16.dp))
        }
    }
    if (state.failedChannels.isNotEmpty()) {
        fullWidthItem {
            Text(
                "Couldn't load ${state.failedChannels.size} channel(s): " +
                    state.failedChannels.take(5).joinToString() +
                    if (state.failedChannels.size > 5) "…" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
    }
}

/**
 * Videos, Shorts or Live: the feed shows one of them, so the others don't crowd it out. A glass
 * pill like the Analytics tab's parts, in its colours. A dot marks those [withNew] uploads.
 */
@Composable
private fun FeedParts(parts: List<FeedPart>, selected: FeedPart, withNew: Set<FeedPart>, onSelect: (FeedPart) -> Unit, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalAnalytics provides analyticsColors()) {
        PillTabs(
            options = parts,
            selected = selected,
            onSelect = onSelect,
            label = { it.name },
            badge = { p ->
                if (p in withNew) NewUploadsDot(ring = Color.Transparent, Modifier.semantics { contentDescription = "New uploads" })
            },
            modifier = modifier.padding(vertical = 4.dp),
        )
    }
}

/**
 * List of subscribed channels, with unsubscribe, Google Takeout import and export, and the
 * cleanup of channels that are gone or haven't uploaded for a while.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelsScreen(vm: FeedViewModel, onBack: () -> Unit) {
    val channels by vm.channels.collectAsStateWithLifecycle()
    /** The channel whose trash icon was tapped: asked about before it goes. */
    var unsubscribing by remember { mutableStateOf<Channel?>(null) }
    val context = LocalContext.current
    val cleanup = viewModel<CleanupViewModel>()
    CleanupDialogs(cleanup)

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val app = context.applicationContext
        vm.exportTakeout(uri) { message -> GlassToast.show(message, long = true) }
    }
    var menu by remember { mutableStateOf(false) }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // The application context: the import can outlive this screen.
        val app = context.applicationContext
        vm.importTakeout(uri) { message -> GlassToast.show(message, long = true) }
    }

    GlassScaffold(
        fields = Fields.Subscriptions,
        topBar = { backdrop, covered ->
            GlassTopBar(
                backdrop,
                covered,
                start = {
                    GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", onClick = onBack)
                    Text(
                        "Subscriptions (${channels.size})",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                },
                actions = {
                    GlassTextButton("Import", onClick = {
                        importer.launch(arrayOf("text/*", "application/csv", "application/octet-stream"))
                    })
                    Box(Modifier.padding(start = 8.dp)) {
                        GlassIconButton(Icons.Default.MoreVert, contentDescription = "More options", onClick = { menu = true })
                        GlassMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Export as CSV") },
                                enabled = channels.isNotEmpty(),
                                onClick = {
                                    menu = false
                                    exporter.launch("subscriptions.csv")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Clean up…") },
                                enabled = channels.isNotEmpty(),
                                onClick = {
                                    menu = false
                                    cleanup.start()
                                },
                            )
                        }
                    }
                },
            )
        },
        // room for the mini player while a video plays
        bottomBar = { MiniPlayerSlot(Modifier.navigationBarsPadding()) },
    ) {
        val list = rememberLazyListState()
        CoversTopBar(list)
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = barsPadding()) {
            item {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "To bring over your YouTube subscriptions: go to takeout.google.com, " +
                            "select only \"YouTube and YouTube Music\", and under " +
                            "\"All YouTube data included\" pick only subscriptions. Download it, " +
                            "unzip it, then tap Import and choose subscriptions.csv. To move them to " +
                            "another device, use ⋮ → Export as CSV here and Import that file there.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (channels.isEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = {
                            importer.launch(arrayOf("text/*", "application/csv", "application/octet-stream"))
                        }) { Text("Import subscriptions.csv") }
                    }
                }
            }
            items(channels, key = { it.url }) { channel ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(
                        model = channel.avatarUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(40.dp).clip(CircleShape),
                    )
                    Text(channel.name, Modifier.weight(1f))
                    IconButton(onClick = { unsubscribing = channel }) {
                        Icon(Icons.Default.Delete, contentDescription = "Unsubscribe from ${channel.name}")
                    }
                }
            }
        }
    }
    unsubscribing?.let { channel ->
        ConfirmUnsubscribe(channel.name, onConfirm = { vm.unsubscribe(channel) }, onDismiss = { unsubscribing = null })
    }
}
