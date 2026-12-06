package com.antenna.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.materialIcon
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.antenna.data.Analytics
import com.antenna.data.Channel
import com.antenna.data.ChannelTime
import com.antenna.data.ForYouFeedback
import com.antenna.data.HiddenChannel
import com.antenna.data.NotInterested
import com.antenna.data.StatsFilter
import com.antenna.data.StatsFilter.Kind
import com.antenna.data.WatchStats
import com.antenna.data.formatWatchTime
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

// The Analytics tab's Content: what you watch. The channels you watch most as a treemap,
// YouTube's categories as a donut, how much is from your subscriptions as a ring, channels
// to subscribe to, subscriptions you've stopped watching, and what you hid from For you.

/** What you hid from For you, for the card about it: in the time the rest of the tab covers ([from] to [until]). */
internal class HiddenFromForYou(
    val feedback: ForYouFeedback,
    val from: Long?,
    val until: Long?,
    /** Why there's none in that time when there are some at other times. */
    val noneHere: String,
    val onShowChannel: (HiddenChannel) -> Unit,
    val onShowVideo: (NotInterested) -> Unit,
)

/**
 * Content's cards. [none] says why the cards from the history have nothing to show, or is
 * null. [avatars] are channels' pictures by their key, from the videos watched.
 */
internal fun LazyListScope.content(
    n: Analytics,
    wide: Boolean,
    none: String?,
    avatars: Map<String, String>,
    pick: (StatsFilter) -> Unit,
    onOpenChannel: (Channel) -> Unit,
    onSubscribe: (ChannelTime) -> Unit,
    onUnsubscribe: (Channel) -> Unit,
    hidden: HiddenFromForYou,
) {
    if (none != null) {
        item(key = "noneHere") { NoteCard(none) }
    } else {
        item(key = "channels") { TopChannelsCard(n.forCard(Kind.Channel), n.picked(Kind.Channel), pick, onOpenChannel) }
        item(key = "categories") {
            CardPair(
                wide,
                { m -> CategoriesCard(n.forCard(Kind.Category), anySaved = n.all.withCategory > 0, n.picked(Kind.Category), pick, m) },
                { m -> SubscriptionsCard(n.forCard(Kind.Subscribed), n.picked(Kind.Subscribed), pick, m) },
            )
        }
        val toSubscribe = n.forCard(Kind.Subscribed).unsubscribedChannels
        if (toSubscribe.isNotEmpty()) {
            item(key = "worthSubscribing") { WorthSubscribingCard(toSubscribe, avatars, wide, onSubscribe, onOpenChannel) }
        }
    }
    // Which you've stopped watching: about all of them and the last 3 months, so not with picks or zoomed in.
    val unwatched = n.unwatchedSubscriptions?.takeIf { n.filters.isEmpty() && n.hours == null }
    if (!unwatched.isNullOrEmpty()) item(key = "unwatched") { NotWatchedCard(unwatched, wide, onUnsubscribe, onOpenChannel) }
    // The app's own numbers (what you hid), not the history's: picks can't narrow them.
    if (n.filters.isEmpty()) item(key = "notInterested") { NotInterestedCard(hidden) }
}

// --- Top channels ----------------------------------------------------------------------------

/** How many channels get a tile of their own; the rest share one. */
private const val TILES = 5

/**
 * The channels you watch most, as a treemap: a tile for each of the top five, as big as its
 * watch time, and one for all the others. Tapping a tile opens the channel; holding it picks
 * it. "See all" lists every channel, each a pick.
 */
@Composable
private fun TopChannelsCard(stats: WatchStats, picked: StatsFilter?, onPick: (StatsFilter) -> Unit, onOpenChannel: (Channel) -> Unit) {
    val c = LocalAnalytics.current
    val selected = picked?.key
    var all by rememberSaveable { mutableStateOf(false) }
    val channels = stats.topChannels
    val channelPick = { ch: ChannelTime -> onPick(StatsFilter(Kind.Channel, ch.key, ch.name)) }
    AnalyticsCard(Modifier.fillMaxWidth(), hero = true) {
        CardHeader(
            "Top channels",
            "Area is watch time · ${channelCount(stats.channels)}, ${formatWatchTime(stats.watchedMs)}",
            trailing = if (channels.size > TILES) {
                { CardLink(if (all) "Show fewer" else "See all ${channels.size}", onClick = { all = !all }) }
            } else {
                null
            },
        )
        if (channels.isEmpty()) {
            EmptyLine("Nothing watched in this range.", Modifier.padding(top = 12.dp))
            return@AnalyticsCard
        }
        Treemap(
            channels,
            total = channels.sumOf { it.watchedMs },
            selected = selected,
            onOpen = { ch -> ch.url?.let { onOpenChannel(Channel(it, ch.name)) } ?: channelPick(ch) },
            onPick = channelPick,
            onOthers = { all = true },
            modifier = Modifier.padding(top = 18.dp).fillMaxWidth().height(290.dp),
        )
        if (all) {
            Column(Modifier.padding(top = 16.dp)) {
                channels.forEachIndexed { i, ch ->
                    ListRow(
                        label = ch.name,
                        value = formatWatchTime(ch.watchedMs),
                        meta = videoCount(ch.videos),
                        first = i == 0,
                        dimmed = selected != null && selected != ch.key,
                        clickLabel = "Show ${ch.name}'s numbers",
                        onClick = { channelPick(ch) },
                    )
                }
            }
        }
    }
}

private fun channelCount(n: Int) = "$n channel${if (n == 1) "" else "s"}"

/** Space between a treemap's tiles. */
private val TileGap = 4.dp

/**
 * The tiles of the top channels and of the rest ([onOthers] lists them), laid out by
 * [squarify]: the most watched in the data's blue, the others in darker blues, the rest grey.
 * What fits in a tile goes by its size: a small one has only the name.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Treemap(
    channels: List<ChannelTime>,
    total: Long,
    selected: String?,
    onOpen: (ChannelTime) -> Unit,
    onPick: (ChannelTime) -> Unit,
    onOthers: () -> Unit,
    modifier: Modifier,
) {
    val c = LocalAnalytics.current
    val top = channels.take(TILES)
    val rest = channels.drop(TILES)
    val restMs = rest.sumOf { it.watchedMs }
    // The tiles, largest first (all the others may be the largest), as the layout wants them.
    val tiles = remember(channels) {
        (top.mapIndexed { i, ch -> i to ch.watchedMs } + listOfNotNull((-1 to restMs).takeIf { restMs > 0 })).sortedByDescending { it.second }
    }
    val description = top.joinToString(", ") { "${it.name} ${formatWatchTime(it.watchedMs)}" } +
        (if (restMs > 0) ", ${channelCount(rest.size).replace("channel", "other channel")} ${formatWatchTime(restMs)}" else "")
    val density = LocalDensity.current
    BoxWithConstraints(modifier.semantics { contentDescription = "Watch time by channel: $description" }) {
        val gap = with(density) { TileGap.toPx() }
        val rects = remember(tiles, constraints.maxWidth, constraints.maxHeight) {
            squarify(tiles.map { it.second.toDouble() }, constraints.maxWidth + gap, constraints.maxHeight + gap)
        }
        tiles.forEachIndexed { k, (index, ms) ->
            val r = rects[k]
            val width = with(density) { (r.width - gap).coerceAtLeast(0f).toDp() }
            val height = with(density) { (r.height - gap).coerceAtLeast(0f).toDp() }
            val share = percent(ms, total)
            val place = Modifier
                .offset { IntOffset(r.x.roundToInt(), r.y.roundToInt()) }
                .size(width, height)
                .clip(RoundedCornerShape(if (width > 160.dp && height > 110.dp) 16.dp else 14.dp))
            if (index < 0) {
                // All the others: grey, and a tap lists them.
                Column(
                    place
                        .background(c.tileOther)
                        .clickable(onClickLabel = "List every channel", onClick = onOthers)
                        .padding(if (width > 120.dp) 16.dp else 10.dp),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    TileName("${rest.size} other channel${if (rest.size == 1) "" else "s"}", c.text, if (width > 120.dp) 15.sp else 12.sp, width - if (width > 120.dp) 32.dp else 20.dp, height)
                    if (width >= 80.dp && height >= 56.dp) TileLine("${compactTime(restMs)} · $share", c.textMuted, 13.sp)
                }
                return@forEachIndexed
            }
            val ch = top[index]
            val most = index == 0
            val big = most && width > 160.dp && height > 110.dp
            val dim = selected != null && selected != ch.key
            Column(
                place
                    .background((if (most) c.accent else c.tiles[(index - 1).coerceAtMost(c.tiles.lastIndex)]).copy(alpha = if (dim) 0.4f else 1f))
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = if (ch.url != null) "Open the channel" else "Show ${ch.name}'s numbers",
                        onLongClickLabel = "Show ${ch.name}'s numbers",
                        onLongClick = { onPick(ch) },
                        onClick = { onOpen(ch) },
                    )
                    .padding(if (big) 18.dp else if (width > 100.dp) 12.dp else 10.dp),
                verticalArrangement = if (big) Arrangement.SpaceBetween else Arrangement.Bottom,
            ) {
                val ink = if (most) c.onAccent else c.onTile
                if (big) {
                    Text(
                        "MOST WATCHED",
                        style = AnalyticsText.caption.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.04.em),
                        color = ink.copy(alpha = 0.8f),
                    )
                    Column {
                        val inner = width - 36.dp
                        val size = wordFittingSize(ch.name, numberStyle(28.sp, tracking = (-0.01).em), inner, max = 28.sp, min = 18.sp)
                        Text(
                            ch.name,
                            style = numberStyle(size ?: 18.sp, tracking = (-0.01).em),
                            color = ink,
                            maxLines = if (size != null) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val lineStyle = numberStyle(14.sp, FontWeight.Medium)
                        Text(
                            firstFitting(
                                listOf(
                                    "${formatWatchTime(ch.watchedMs)} · ${videoCount(ch.videos)} · $share",
                                    "${compactTime(ch.watchedMs)} · $share",
                                    compactTime(ch.watchedMs),
                                ),
                                lineStyle,
                                inner,
                            ),
                            style = lineStyle,
                            color = ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    TileName(ch.name, ink, if (width > 120.dp) 14.sp else 12.sp, width - if (width > 100.dp) 24.dp else 20.dp, height)
                    if (width >= 80.dp && height >= 56.dp) {
                        val line = if (width > 160.dp) "${compactTime(ch.watchedMs)} · ${videoCount(ch.videos)}" else compactTime(ch.watchedMs)
                        TileLine(line, if (most) ink else c.onTileMuted, if (width > 120.dp) 12.sp else 11.sp)
                    }
                }
            }
        }
    }
}

/** A tile's name: on two lines in a tall tile when no word of it is wider than the tile, else on one, cut short. */
@Composable
private fun TileName(name: String, color: Color, size: TextUnit, width: Dp, height: Dp) {
    if (height < 28.dp) return // no room even for a name
    val style = AnalyticsText.body.copy(fontSize = size, fontWeight = FontWeight.SemiBold, lineHeight = size * 1.2f)
    val wraps = height > 80.dp && wordFittingSize(name, style, width, max = size, min = size) != null
    Text(name, style = style, color = color, maxLines = if (wraps) 2 else 1, overflow = TextOverflow.Ellipsis)
}

/**
 * The size for a name in [width]: the biggest from [max] down to [min], 2 sp at a time, at which
 * each of its words fits on a line, so that it wraps between words and never inside one. Null when
 * a word is too wide even at [min]: the name then goes on one line, cut short.
 */
@Composable
private fun wordFittingSize(text: String, style: TextStyle, width: Dp, max: TextUnit, min: TextUnit): TextUnit? {
    val measurer = rememberTextMeasurer()
    val px = with(LocalDensity.current) { width.roundToPx() }
    return remember(text, style, px, max, min) {
        val words = text.split(' ').filter { it.isNotEmpty() }
        fun fits(size: Float) = words.all { measurer.measure(it, style.copy(fontSize = size.sp), maxLines = 1, softWrap = false).size.width <= px }
        var size = max.value
        while (size > min.value && !fits(size)) size = maxOf(size - 2f, min.value)
        if (fits(size)) size.sp else null
    }
}

/** The first of [texts] that fits on one line of [width], else the last. */
@Composable
private fun firstFitting(texts: List<String>, style: TextStyle, width: Dp): String {
    val measurer = rememberTextMeasurer()
    val px = with(LocalDensity.current) { width.roundToPx() }
    return remember(texts, style, px) {
        texts.firstOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= px } ?: texts.last()
    }
}

@Composable
private fun TileLine(text: String, color: Color, size: TextUnit) =
    Text(text, style = numberStyle(size, FontWeight.Medium), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)

// --- Categories, and subscriptions ---------------------------------------------------------------

/** YouTube's categories of what you watch: a donut of the top four and the rest, the list beside it; "All" lists every one. Each a pick. */
@Composable
private fun CategoriesCard(stats: WatchStats, anySaved: Boolean, picked: StatsFilter?, onPick: (StatsFilter) -> Unit, modifier: Modifier) {
    val c = LocalAnalytics.current
    val selected = picked?.key
    val categories = stats.categories
    var all by rememberSaveable { mutableStateOf(false) }
    val shown = categories.take(4)
    val others = categories.drop(4)
    val othersMs = others.sumOf { it.watchedMs }
    val total = categories.sumOf { it.watchedMs }
    val caption = if (stats.withCategory < stats.videos) "Share of watch time · ${stats.withCategory} of ${videoCount(stats.videos)} have one" else "Share of watch time"
    fun categoryPick(i: Int) = categories[i].let { StatsFilter(Kind.Category, it.key, it.name) }
    fun shade(i: Int) = c.categorical[i].copy(alpha = if (selected == null || selected == shown[i].key) 1f else 0.3f)
    AnalyticsCard(modifier) {
        CardHeader(
            "Categories",
            caption,
            trailing = if (categories.size > 4) {
                { CardLink(if (all) "Fewer" else "All ${categories.size}", onClick = { all = !all }) }
            } else {
                null
            },
        )
        if (categories.isEmpty()) {
            // Some videos in the range have one: it isn't new, just not in these.
            EmptyLine(
                if (anySaved) "None of these videos has a category saved." else "Categories are saved for videos you watch from now on.",
                Modifier.padding(top = 12.dp),
            )
            return@AnalyticsCard
        }
        // In the middle: the picked one's share, else the top one's.
        val middle = categories.firstOrNull { it.key == selected } ?: categories.first()
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Donut(
                shown.indices.map { shown[it].watchedMs to shade(it) } + listOfNotNull((othersMs to c.other).takeIf { othersMs > 0 }),
                size = 160.dp,
                stroke = 22.dp,
                modifier = Modifier.semantics {
                    contentDescription = "Watch time by category: " + shown.joinToString(", ") { "${it.name} ${percent(it.watchedMs, total)}" } +
                        (if (othersMs > 0) ", ${others.size} others ${percent(othersMs, total)}" else "")
                },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 26.dp)) {
                    Text(percent(middle.watchedMs, total), style = numberStyle(26.sp), color = c.text)
                    Text(middle.name, style = AnalyticsText.axis, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
            Column(Modifier.weight(1f)) {
                shown.forEachIndexed { i, cat ->
                    ListRow(
                        label = cat.name,
                        value = compactTime(cat.watchedMs),
                        swatch = c.categorical[i],
                        divided = false,
                        dimmed = selected != null && selected != cat.key,
                        clickLabel = "Show the numbers for ${cat.name}",
                        onClick = { onPick(categoryPick(i)) },
                    )
                }
                if (others.isNotEmpty()) {
                    ListRow(
                        label = "${others.size} other${if (others.size == 1) "" else "s"}",
                        value = compactTime(othersMs),
                        swatch = c.other,
                        divided = false,
                        clickLabel = "List every category",
                        onClick = { all = true },
                    )
                }
            }
        }
        if (all) {
            Column(Modifier.padding(top = 12.dp)) {
                categories.forEachIndexed { i, cat ->
                    ListRow(
                        label = cat.name,
                        value = formatWatchTime(cat.watchedMs),
                        meta = videoCount(cat.videos),
                        swatch = c.categorical.getOrElse(i) { c.other },
                        first = i == 0,
                        dimmed = selected != null && selected != cat.key,
                        clickLabel = "Show the numbers for ${cat.name}",
                        onClick = { onPick(categoryPick(i)) },
                    )
                }
            }
        }
    }
}

/** The share of your watch time from channels you subscribe to, as a ring, and both parts beside it, each a pick. */
@Composable
private fun SubscriptionsCard(stats: WatchStats, picked: StatsFilter?, onPick: (StatsFilter) -> Unit, modifier: Modifier) {
    val c = LocalAnalytics.current
    val selected = picked?.key
    val subscribed = stats.subscribed.watchedMs
    val other = stats.notSubscribed.watchedMs
    val total = subscribed + other
    AnalyticsCard(modifier) {
        CardHeader("Subscriptions", "Share of watch time from channels you follow")
        Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Ring(
                if (total > 0) subscribed.toFloat() / total else 0f,
                c.accent.copy(alpha = if (selected == StatsFilter.NOT_SUBSCRIBED) 0.3f else 1f),
                size = 160.dp,
                stroke = 16.dp,
                track = c.notSubscribed.copy(alpha = if (selected == StatsFilter.SUBSCRIBED) 0.3f else 1f),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(percent(subscribed, total), style = numberStyle(32.sp), color = c.text)
                    Text("subscribed", style = AnalyticsText.axis, color = c.textMuted)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ShareTile(c.accent, "Subscribed", subscribed, dimmed = selected == StatsFilter.NOT_SUBSCRIBED) {
                    onPick(StatsFilter(Kind.Subscribed, StatsFilter.SUBSCRIBED, "Channels you subscribe to"))
                }
                ShareTile(c.notSubscribed, "Everything else", other, dimmed = selected == StatsFilter.SUBSCRIBED) {
                    onPick(StatsFilter(Kind.Subscribed, StatsFilter.NOT_SUBSCRIBED, "Other channels"))
                }
            }
        }
    }
}

/** A part of the subscriptions ring: its colour and name, and its watch time; a pick. */
@Composable
private fun ShareTile(color: Color, label: String, ms: Long, dimmed: Boolean, onClick: () -> Unit) {
    val c = LocalAnalytics.current
    val alpha = if (dimmed) 0.4f else 1f
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(c.raised)
            .clickable(onClickLabel = "Show the numbers of these videos", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Swatch(color.copy(alpha = alpha))
            Text(label, style = AnalyticsText.caption, color = c.textMuted.copy(alpha = alpha), modifier = Modifier.weight(1f))
            Chevron()
        }
        Text(formatWatchTime(ms), style = numberStyle(20.sp), color = c.text.copy(alpha = alpha), modifier = Modifier.padding(top = 2.dp))
    }
}

// --- Channels to subscribe to, and to unsubscribe from -----------------------------------------

/** The channels you came back to without subscribing: a tile for each, with Subscribe. Tapping a tile opens the channel. */
@Composable
private fun WorthSubscribingCard(
    channels: List<ChannelTime>,
    avatars: Map<String, String>,
    wide: Boolean,
    onSubscribe: (ChannelTime) -> Unit,
    onOpenChannel: (Channel) -> Unit,
) {
    val times = WatchStats.MIN_VIDEOS_TO_SUBSCRIBE.let { if (it == 2) "twice" else "$it times" }
    AnalyticsCard(Modifier.fillMaxWidth()) {
        CardHeader("Worth subscribing to?", "Channels you came back to at least $times")
        ChannelGrid(channels, wide, Modifier.padding(top = 16.dp)) { ch, m ->
            val avatar = avatars[ch.key]
            ChannelTile(
                name = ch.name,
                key = ch.key,
                avatarUrl = avatar,
                line = "${videoCount(ch.videos)} · ${compactTime(ch.watchedMs)}",
                action = "Subscribe",
                outlined = false,
                onAction = { onSubscribe(ch) },
                onOpen = ch.url?.let { url -> { onOpenChannel(Channel(url, ch.name, avatar)) } },
                modifier = m,
            )
        }
    }
}

/** The channels you subscribe to but haven't watched in 3 months: a tile for each, with Unsubscribe. */
@Composable
private fun NotWatchedCard(channels: List<Channel>, wide: Boolean, onUnsubscribe: (Channel) -> Unit, onOpenChannel: (Channel) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    val first = if (wide) 10 else 4
    AnalyticsCard(Modifier.fillMaxWidth()) {
        CardHeader(
            "Not watched in 3 months",
            "Channels you subscribe to",
            trailing = if (channels.size > first) {
                { CardLink(if (all) "Show fewer" else "Show all ${channels.size}", onClick = { all = !all }) }
            } else {
                null
            },
        )
        ChannelGrid(if (all) channels else channels.take(first), wide, Modifier.padding(top = 16.dp)) { ch, m ->
            ChannelTile(
                name = ch.name,
                key = ch.url,
                avatarUrl = ch.avatarUrl,
                line = null,
                action = "Unsubscribe",
                outlined = true,
                onAction = { onUnsubscribe(ch) },
                onOpen = { onOpenChannel(ch) },
                modifier = m,
            )
        }
    }
}

/** [items] as tiles, five to a row (two on a phone), each row as tall as its tallest. */
@Composable
private fun <T> ChannelGrid(items: List<T>, wide: Boolean, modifier: Modifier, tile: @Composable (T, Modifier) -> Unit) {
    val columns = if (wide) 5 else 2
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { tile(it, Modifier.weight(1f).fillMaxHeight()) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A channel's tile: its picture, name and [line], and a button (Subscribe, Unsubscribe) at the bottom. Tapping the rest opens the channel. */
@Composable
private fun ChannelTile(
    name: String,
    key: String,
    avatarUrl: String?,
    line: String?,
    action: String,
    outlined: Boolean,
    onAction: () -> Unit,
    onOpen: (() -> Unit)?,
    modifier: Modifier,
) {
    val c = LocalAnalytics.current
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(c.raised)
            .then(if (onOpen != null) Modifier.clickable(onClickLabel = "Open the channel", onClick = onOpen) else Modifier)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ChannelBadge(name, key, avatarUrl, 48.dp)
        Text(
            name,
            style = AnalyticsText.body.copy(fontWeight = FontWeight.SemiBold),
            color = c.text,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp),
        )
        if (line != null) Text(line, style = numberStyle(12.sp, FontWeight.Medium), color = c.textMuted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.weight(1f).heightIn(min = 12.dp))
        PillButton(action, onClick = onAction, outlined = outlined)
    }
}

// --- Not interested ----------------------------------------------------------------------------

/**
 * What you hid from For you, in a line: how many, or that there's nothing; Manage lists the
 * channels you said not to recommend and the videos you're not interested in, the latest
 * first, each with Show again. Those hidden in the time the tab covers, like the rest of it.
 */
@Composable
private fun NotInterestedCard(hidden: HiddenFromForYou) {
    val c = LocalAnalytics.current
    val feedback = hidden.feedback
    fun inTime(at: Long) = (hidden.from == null || at >= hidden.from) && (hidden.until == null || at < hidden.until)
    val channels = remember(feedback, hidden.from, hidden.until) { feedback.hiddenChannels.filter { inTime(it.at) } }
    val videos = remember(feedback, hidden.from, hidden.until) { feedback.notInterested.values.filter { inTime(it.at) }.sortedByDescending { it.at } }
    var open by rememberSaveable { mutableStateOf(false) }
    val counts = listOfNotNull(
        channels.size.takeIf { it > 0 }?.let(::channelCount),
        videos.size.takeIf { it > 0 }?.let(::videoCount),
    )
    AnalyticsCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 24.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.raised), contentAlignment = Alignment.Center) {
                Icon(HiddenIcon, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "Not interested · " + if (counts.isEmpty()) "nothing hidden" else counts.joinToString(", ") + " hidden",
                    style = AnalyticsText.body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    color = c.text,
                )
                Text(
                    when {
                        feedback.isEmpty || counts.isNotEmpty() -> "In For you, tap ⋮ on a video and choose Not interested or Don't recommend channel."
                        else -> hidden.noneHere
                    },
                    style = AnalyticsText.small,
                    color = c.textFaint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (counts.isNotEmpty()) CardLink(if (open) "Done" else "Manage", onClick = { open = !open })
        }
        if (open && counts.isNotEmpty()) {
            if (channels.isNotEmpty()) {
                SubHeading("Channels you don't want recommended")
                channels.forEachIndexed { i, ch ->
                    ShowAgainRow(ch.name.ifBlank { "A channel" }, "since ${hiddenOn(ch.at)}", first = i == 0) { hidden.onShowChannel(ch) }
                }
            }
            if (videos.isNotEmpty()) {
                SubHeading("Videos you're not interested in")
                videos.forEachIndexed { i, v ->
                    ShowAgainRow(v.title.ifBlank { "A video" }, listOf(v.channel, hiddenOn(v.at)).filter { it.isNotBlank() }.joinToString(" · "), first = i == 0) {
                        hidden.onShowVideo(v)
                    }
                }
            }
        }
    }
}

@Composable
private fun SubHeading(text: String) =
    Text(text, style = AnalyticsText.small.copy(fontWeight = FontWeight.SemiBold), color = LocalAnalytics.current.textSecondary, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))

/** Something hidden: what it is, since when, and Show again. */
@Composable
private fun ShowAgainRow(name: String, detail: String, first: Boolean, onShowAgain: () -> Unit) {
    val c = LocalAnalytics.current
    Column {
        if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(name, style = AnalyticsText.body, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = AnalyticsText.caption, color = c.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .border(1.dp, c.axis, CircleShape)
                    .clickable(role = Role.Button, onClick = onShowAgain)
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Show again", style = AnalyticsText.small.copy(fontWeight = FontWeight.SemiBold), color = c.text)
            }
        }
    }
}

/** "Nov 26": the day something was hidden. */
private fun hiddenOn(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(shortDate)

/** Material's "block" icon (a circle with a line through it), for what you hid (the core icon set doesn't have it). */
private val HiddenIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Block") {
        addPath(
            addPathNodes(
                "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zM4 12c0-4.42 3.58-8 8-8 1.85 0 3.55.63 4.9 1.69" +
                    "L5.69 16.9C4.63 15.55 4 13.85 4 12zm8 8c-1.85 0-3.55-.63-4.9-1.69L18.31 7.1C19.37 8.45 20 10.15 20 12c0 4.42-3.58 8-8 8z",
            ),
            fill = SolidColor(Color.Black),
        )
    }
}
