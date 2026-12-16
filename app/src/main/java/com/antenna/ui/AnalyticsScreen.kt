package com.antenna.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.antenna.data.Analytics
import com.antenna.data.Channel
import com.antenna.data.ChannelCategories
import com.antenna.data.ForYouFeedbackStore
import com.antenna.data.Prefs
import com.antenna.data.StatsFilter
import com.antenna.data.StatsFilter.Kind
import com.antenna.data.StatsRange
import com.antenna.data.SubscriptionStore
import com.antenna.data.WatchHistoryStore
import com.antenna.data.WatchLogStore
import com.antenna.data.analytics
import com.antenna.data.channelKey
import com.antenna.data.channelUrlOfKey
import com.antenna.data.hourStartMs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The Analytics tab: what your watch history says about your watching, worked out on the
 * phone (data/WatchStats.kt), in three parts: Habits (how much and when you watch), Content
 * (what: channels, categories, subscriptions) and Discovery (how you find videos, and what
 * SponsorBlock skipped). The range at the top (7 days, 30 days, all time) goes for every card
 * of every part, and so does the watch time chart: zoomed in, or scrolled, every other card
 * narrows to the stretch it shows.
 *
 * Tapping a bar, a row (they have a ›) or a part of a chart narrows the whole tab to its
 * videos: a day, an hour, a channel, how far you got, a category, or a kind of segment
 * SponsorBlock skipped. Picks in different cards combine, and stay from part to part. Each
 * card still shows everything it could pick, from the videos the other picks leave, with its
 * own pick marked; tapping that again, its × in the bar at the top, or Back takes it off.
 */
@Composable
fun AnalyticsTab(onOpenChannel: (Channel) -> Unit, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalAnalytics provides analyticsColors()) {
        AnalyticsPage(onOpenChannel, modifier)
    }
}

/** The tab's parts, as the switcher at the top names them. */
internal enum class AnalyticsSection(val label: String) { Habits("Habits"), Content("Content"), Discovery("Discovery") }

/** The colour fields behind each part, from the design. */
internal val AnalyticsSection.fields: List<ColourField>
    get() = when (this) {
        AnalyticsSection.Habits -> Fields.Habits
        AnalyticsSection.Content -> Fields.Content
        AnalyticsSection.Discovery -> Fields.Discovery
    }

@Composable
private fun AnalyticsPage(onOpenChannel: (Channel) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val store = remember(context) { WatchHistoryStore.get(context) }
    val entries by store.entries.collectAsStateWithLifecycle()
    val loaded by store.loaded.collectAsStateWithLifecycle()
    // What was actually played, and where each video was opened from (the watch log), and
    // your subscriptions (subscribed or not; the ones you've stopped watching).
    val spans by remember(context) { WatchLogStore.get(context).spans }.collectAsStateWithLifecycle()
    val subscriptions = remember(context) { SubscriptionStore.get(context) }
    val channels by subscriptions.channels.collectAsStateWithLifecycle()
    /** A channel whose Unsubscribe was tapped: asked about before it goes. */
    var unsubscribing by remember { mutableStateOf<Channel?>(null) }
    unsubscribing?.let { c -> ConfirmUnsubscribe(c.name, onConfirm = { subscriptions.unsubscribe(c.url) }, onDismiss = { unsubscribing = null }) }
    // What you hid from For you (Not interested, Don't recommend channel), to show again.
    val feedbackStore = remember(context) { ForYouFeedbackStore.get(context) }
    val hidden by feedbackStore.feedback.collectAsStateWithLifecycle()
    // The part shown last time, as it was left.
    val prefs = remember(context) { Prefs(context) }
    var section by rememberSaveable {
        mutableStateOf(AnalyticsSection.entries.firstOrNull { it.name == prefs.analyticsSection } ?: AnalyticsSection.Habits)
    }
    val pickSection = remember(prefs) {
        { s: AnalyticsSection ->
            section = s
            prefs.analyticsSection = s.name
        }
    }
    ScreenFields(section.fields)
    var range by rememberSaveable { mutableStateOf(StatsRange.All) }
    /**
     * The hours the watch time chart is zoomed to, as whole bars (hour indexes, the second not
     * included), or null when it shows all of the range: what every other card follows.
     */
    var zoom by rememberSaveable { mutableStateOf<Pair<Long, Long>?>(null) }
    /** What the tab is narrowed to, in the order picked (Back takes off the last). */
    var filters by rememberSaveable(stateSaver = FiltersSaver) { mutableStateOf(emptyList<StatsFilter>()) }
    BackHandler(enabled = filters.isNotEmpty()) { filters = filters.dropLast(1) }
    // A pick replaces what its card had picked; picking the same again takes it off.
    val pick = remember {
        { filter: StatsFilter ->
            val others = filters.filter { it.kind != filter.kind }
            filters = if (filters.any { it.kind == filter.kind && it.key == filter.key }) others else others + filter
        }
    }
    val unpick = remember { { filter: StatsFilter -> filters = filters.filter { it.kind != filter.kind } } }
    // The watch time chart picks a day, or an hour of a day: what it picks replaces both.
    val pickTime = remember {
        { picks: List<StatsFilter> -> filters = filters.filter { it.kind != Kind.Day && it.kind != Kind.Hour } + picks }
    }

    // The categories channels were moved to (Subscriptions, Categories): their videos count there.
    val chosenCategories by remember(context) { ChannelCategories.get(context) }.chosen.collectAsStateWithLifecycle()
    // Worked out off the main thread: it goes through up to 1000 videos (once more for each
    // pick), and the history changes every few seconds while a video plays.
    val numbers by produceState<Analytics?>(null, entries, filters, loaded, spans, channels, range, zoom, chosenCategories) {
        if (!loaded) return@produceState // not "Nothing to show yet" while the history loads
        value = withContext(Dispatchers.Default) {
            analytics(
                entries.values, filters, System.currentTimeMillis(), subscriptions = channels, spans = spans, range = range,
                hours = zoom?.let { (a, b) -> a until b },
                categories = chosenCategories,
            )
        }
    }
    val n = numbers ?: return // a moment, the first time

    if (entries.isEmpty()) {
        EmptyMessage("Nothing to show yet", "Watch a few videos and what you watch, and when, shows up here.", modifier)
        return
    }

    // The days the chart can show: from the first watched in the range (whatever's picked, so a
    // pick doesn't move it) to the end of today, both as of when the numbers were worked out.
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(n.now).atZone(zone).toLocalDate().toEpochDay()
    val first = (n.firstWatched?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().toEpochDay() } ?: today) * 24.0
    val last = (today + 1) * 24.0
    // What the chart shows: kept here rather than in the chart, so it stays as it is while the
    // chart is scrolled out of view or another part is shown, and comes back as it was with the tab.
    val window = rememberSaveable(saver = TimeWindow.Saver) { TimeWindow(first, last) }
    LaunchedEffect(first, last) { window.setBounds(first, last) }
    // Every other card follows what the chart shows, once a pinch or a drag has stopped for a
    // moment, not with every move of a finger (a fling that ends with the chart out of view too).
    LaunchedEffect(window) {
        snapshotFlow { window.zoomedTo() }
            .distinctUntilChanged()
            .collectLatest { z ->
                delay(300)
                // Not if the chart has been set to show something else since (another range).
                if (window.zoomedTo() == z) zoom = z
            }
    }
    // Another range: all of it in the chart, and a day picked in the chart may not be in it.
    // (Tapping the one that's on changes nothing.)
    val pickRange = remember(window) {
        { r: StatsRange ->
            if (r != range) {
                range = r
                zoom = null
                window.showAll()
                filters = filters.filter { it.kind != Kind.Day && it.kind != Kind.Hour }
            }
        }
    }

    // The time the card that isn't from the history covers (what you hid): the range, or the
    // stretch zoomed to, as the numbers were worked out for.
    val from = listOfNotNull(n.since, n.hours?.let { hourStartMs(it.first) }).maxOrNull()
    val until = n.hours?.let { hourStartMs(it.last + 1) }
    val zoomLabel = n.hours?.let { rangeLabel(it.first, it.last + 1, toNow = it.last + 1 >= last.toLong(), today) }
    // Channels' pictures, from the videos you watched: for the ones to subscribe to.
    val avatars = remember(entries) {
        HashMap<String, String>().apply { entries.values.forEach { e -> e.video.channelAvatarUrl?.let { putIfAbsent(e.channelKey(), it) } } }
    }

    val wide = isWideWindow()
    val list = rememberLazyListState()
    // Tapping Analytics again: back to the top.
    val scrollToTop = LocalScrollToTop.current
    LaunchedEffect(list, scrollToTop) { scrollToTop.collect { list.animateScrollToItem(0) } }
    // Something new picked: back to the top, to the new numbers (and to what's picked, where
    // that isn't pinned under the top bar). Not when a pick is taken off: that keeps you where
    // you are.
    val seen = remember { HashSet(n.filters) }
    LaunchedEffect(n.filters) {
        if (!seen.containsAll(n.filters)) list.scrollToItem(0)
        seen.clear()
        seen += n.filters
    }
    CoversTopBar(list)
    val side = if (wide) 24.dp else 16.dp
    // The parts, the range and the picks stay in sight under the top bar, on its glass, as the
    // cards scroll under them: to change them without going back up. Not where the window is
    // short (a phone on its side): there they'd leave little room for the cards.
    val pinned = !isShortWindow()
    // At the top when they go into the list (the phone turned on its side), the list keeps the
    // card it had first: back to its new top, above that card, where they are.
    val atTop by remember(list) { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 } }
    val wasAtTop = atTop
    LaunchedEffect(pinned) { if (!pinned && wasAtTop) list.scrollToItem(0) }
    if (pinned) {
        val colors = LocalAnalytics.current
        UnderTopBar {
            CompositionLocalProvider(LocalAnalytics provides colors) {
                Column(Modifier.padding(start = side, end = side, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(CardGap)) {
                    Header(section, pickSection, range, pickRange, scopeOf(n, zoomLabel), wide)
                    if (n.filters.isNotEmpty()) FilterBar(n.filters, onOpenChannel, onRemove = unpick)
                }
            }
        }
    }
    LazyColumn(
        modifier,
        state = list,
        contentPadding = barsPadding(horizontal = side, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(CardGap),
    ) {
        if (!pinned) {
            item(key = "head") { Header(section, pickSection, range, pickRange, scopeOf(n, zoomLabel), wide) }
            if (n.filters.isNotEmpty()) item(key = "filters") { FilterBar(n.filters, onOpenChannel, onRemove = unpick) }
        }
        when {
            n.all.videos == 0 -> item(key = "none") { NoteCard("Nothing watched in the last ${n.range.days} days. A longer range shows more.") }
            n.forCard(Kind.Day).videos == 0 -> item(key = "none") { NoteCard("None of your videos match all of these. Take one off to see more.") }
            else -> {
                // No video last watched in the stretch zoomed to, or on the day picked (of what's
                // picked): the cards from the history have nothing to show. The chart stays, to
                // zoom out or move on, and so do the cards that go by when things happened.
                val none = if (n.shown.videos > 0) {
                    null
                } else {
                    when {
                        n.hours == null -> "None of your videos match all of these. Take one off to see more."
                        n.filters.isEmpty() -> "No video was last watched in this stretch. Zoom out, or move the chart, to see more."
                        else -> "None of your videos in this stretch match all of these."
                    }
                }
                when (section) {
                    AnalyticsSection.Habits -> habits(n, window, today, wide, none, pick, pickTime)
                    AnalyticsSection.Content -> content(
                        n, none, avatars, pick, onOpenChannel,
                        onSubscribe = { c -> c.url?.let { subscriptions.subscribe(Channel(it, c.name, avatars[c.key])) } },
                        onUnsubscribe = { c -> unsubscribing = c },
                        hidden = HiddenFromForYou(
                            hidden, from, until,
                            noneHere = if (n.hours != null) "Nothing hidden in this stretch. Zoom out, or move the chart, to see more."
                            else "Nothing hidden in the last ${n.range.days} days. All time shows everything you've hidden.",
                            onShowChannel = feedbackStore::showAgain,
                            onShowVideo = feedbackStore::forget,
                        ),
                    )
                    AnalyticsSection.Discovery -> discovery(n, wide, none, pick)
                }
            }
        }
    }
}

/** Keeps the picks across rotation and process death. */
private val FiltersSaver = listSaver<List<StatsFilter>, String>(
    save = { StatsFilter.save(it) },
    restore = { StatsFilter.restore(it) },
)

// --- The top: the parts, the range, and the picks ---------------------------------------------

internal val shortDate: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")

/** What the numbers cover: "230 videos since Nov 22 · this device"; zoomed in the chart, the stretch it shows ([zoom]). */
private fun scopeOf(n: Analytics, zoom: String?): String {
    val videos = if (n.filters.isEmpty() && n.hours == null) videoCount(n.all.videos) else "${n.shown.videos} of ${videoCount(n.all.videos)}"
    if (zoom != null) return "$videos · $zoom, as zoomed in the chart · this device"
    val since = n.firstWatched?.let { " since ${Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(shortDate)}" }.orEmpty()
    return "$videos$since · this device"
}

/** The parts of the tab, and the range with what it covers: in a row on a wide screen, the range under the parts on a phone. */
@Composable
private fun Header(
    section: AnalyticsSection,
    onSection: (AnalyticsSection) -> Unit,
    range: StatsRange,
    onRange: (StatsRange) -> Unit,
    scope: String,
    wide: Boolean,
) {
    val c = LocalAnalytics.current
    if (wide) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 0.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionTabs(section, onSection)
            Text(
                scope,
                style = AnalyticsText.small,
                color = c.textFaint,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            RangeControl(range, onRange)
        }
    } else {
        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTabs(section, onSection, Modifier.fillMaxWidth(), fill = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(scope, style = AnalyticsText.small, color = c.textFaint, modifier = Modifier.weight(1f).padding(end = 12.dp))
                RangeControl(range, onRange)
            }
        }
    }
}

/** Habits · Content · Discovery: the one shown filled with the data's blue. */
@Composable
private fun SectionTabs(section: AnalyticsSection, onSection: (AnalyticsSection) -> Unit, modifier: Modifier = Modifier, fill: Boolean = false) =
    PillTabs(AnalyticsSection.entries, section, onSection, label = { it.label }, modifier = modifier, fill = fill)

/** 7 d · 30 d · All: the range every card follows. */
@Composable
private fun RangeControl(range: StatsRange, onRange: (StatsRange) -> Unit) {
    val c = LocalAnalytics.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .clip(shape)
            .background(c.surface)
            .cardRim(shape, c)
            .padding(3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        StatsRange.entries.forEach { r ->
            val on = r == range
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) c.track else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onRange(r) })
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    r.short(),
                    style = AnalyticsText.small.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (on) c.text else c.textMuted,
                    maxLines = 1,
                    // TalkBack says "7 days", not "7 d".
                    modifier = Modifier.semantics { contentDescription = r.label },
                )
            }
        }
    }
}

private fun StatsRange.short(): String = when (this) {
    StatsRange.Week -> "7 d"
    StatsRange.Month -> "30 d"
    StatsRange.All -> "All"
}

/**
 * Above the numbers while anything is picked: one row for each pick, saying what it is, with
 * a way to a channel's page for a channel, and × to take it off.
 */
@Composable
private fun FilterBar(
    filters: List<StatsFilter>,
    onOpenChannel: (Channel) -> Unit,
    onRemove: (StatsFilter) -> Unit,
) {
    val c = LocalAnalytics.current
    AnalyticsCard(Modifier.fillMaxWidth(), padding = PaddingValues(start = 20.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)) {
        filters.forEachIndexed { i, filter ->
            if (i > 0) Box(Modifier.fillMaxWidth().padding(end = 16.dp).height(1.dp).background(c.divider))
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(filter.kind.title(), style = AnalyticsText.caption, color = c.textFaint)
                    Text(
                        filter.label,
                        style = AnalyticsText.body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (filter.kind == Kind.Channel) {
                    channelUrlOfKey(filter.key)?.let { url -> CardLink("Open channel", onClick = { onOpenChannel(Channel(url, filter.label)) }) }
                }
                IconButton(onClick = { onRemove(filter) }) {
                    Icon(Icons.Default.Close, contentDescription = "Show all, not only ${filter.label}", tint = c.textMuted)
                }
            }
        }
    }
}

/** What a pick is, over its name in the bar at the top. */
private fun Kind.title(): String = when (this) {
    Kind.Day -> "Day"
    Kind.Hour -> "Hour"
    Kind.Channel -> "Channel"
    Kind.Subscribed -> "Subscriptions"
    Kind.Completion -> "How far you got"
    Kind.Length -> "Length"
    Kind.Source -> "Opened from"
    Kind.Age -> "How new"
    Kind.Category -> "Category"
    Kind.Skipped -> "Skipped"
}

/** Material's "bar chart" icon, for the tab (the core icon set doesn't have it). */
internal val AnalyticsIcon: ImageVector by lazy {
    materialIcon(name = "Filled.BarChart") {
        materialPath {
            moveTo(5f, 9.2f); horizontalLineToRelative(3f); verticalLineTo(19f); horizontalLineTo(5f); close()
            moveTo(10.6f, 5f); horizontalLineToRelative(2.8f); verticalLineToRelative(14f); horizontalLineToRelative(-2.8f); close()
            moveTo(16.2f, 13f); horizontalLineTo(19f); verticalLineToRelative(6f); horizontalLineToRelative(-2.8f); close()
        }
    }
}
