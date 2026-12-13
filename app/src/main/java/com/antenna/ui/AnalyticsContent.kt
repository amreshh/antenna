package com.antenna.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.materialIcon
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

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
                { m -> CategoriesCard(n.forCard(Kind.Category), anySaved = n.all.withCategory > 0, n.picked(Kind.Category), pick, m) },
                { m -> SubscriptionsCard(n.forCard(Kind.Subscribed), n.picked(Kind.Subscribed), pick, m) },
            )
        }
        val toSubscribe = n.forCard(Kind.Subscribed).unsubscribedChannels
        if (toSubscribe.isNotEmpty()) {
            item(key = "worthSubscribing") { WorthSubscribingCard(toSubscribe, avatars, onSubscribe, onOpenChannel) }
        }
    }
    // Which you've stopped watching: about all of them and the last 3 months, so not with picks or zoomed in.
    val unwatched = n.unwatchedSubscriptions?.takeIf { n.filters.isEmpty() && n.hours == null }
    if (!unwatched.isNullOrEmpty()) item(key = "unwatched") { NotWatchedCard(unwatched, onUnsubscribe, onOpenChannel) }
    // The app's own numbers (what you hid), not the history's: picks can't narrow them.
    if (n.filters.isEmpty()) item(key = "notInterested") { NotInterestedCard(hidden) }
}

// --- Top channels ----------------------------------------------------------------------------

/** How many channels get a tile of their own; the rest share one. */
private const val TILES = 5

/**
 * The channels you watch most, as a treemap: a tile for each of the top five, as big as its
 * watch time, and one for all the others, as big as theirs together, with a square for each of
 * them ([OthersTile]). Tapping a tile opens the channel; holding it picks it. "See all" lists
 * every channel, each a pick.
 */
@Composable
private fun TopChannelsCard(stats: WatchStats, picked: StatsFilter?, onPick: (StatsFilter) -> Unit, onOpenChannel: (Channel) -> Unit) {
    val selected = picked?.key
    var all by rememberSaveable { mutableStateOf(false) }
    val channels = stats.topChannels
    val total = channels.sumOf { it.watchedMs }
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
            total = total,
            selected = selected,
            onOpen = { ch -> ch.url?.let { onOpenChannel(Channel(it, ch.name)) } ?: channelPick(ch) },
            onPick = channelPick,
            onShowAll = { all = true },
            // Shorter in a short window (a phone held sideways), to fit on the screen with its title.
            modifier = Modifier.padding(top = 18.dp).fillMaxWidth().height(heightForWindow(290.dp, least = 200.dp, share = 0.55f)),
        )
        if (all && channels.size > TILES) {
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
 * The tiles of the first [TILES] of [channels] and of the rest, laid out by [squarify]: the
 * most watched in the data's blue, the others in darker blues, the rest a square each
 * ([OthersTile]; [onShowAll] lists them). Shares are of [total]. What fits in a tile goes by
 * its size: a small one has only the name.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Treemap(
    channels: List<ChannelTime>,
    total: Long,
    selected: String?,
    onOpen: (ChannelTime) -> Unit,
    onPick: (ChannelTime) -> Unit,
    onShowAll: () -> Unit,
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
            val shape = RoundedCornerShape(if (width > 160.dp && height > 110.dp) 16.dp else 14.dp)
            val at = Modifier.offset { IntOffset(r.x.roundToInt(), r.y.roundToInt()) }
            if (index < 0) {
                OthersTile(rest, share, shape, width, height, selected, onPick, onShowAll, modifier = at)
                return@forEachIndexed
            }
            val place = at.size(width, height).clip(shape)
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

/** The smallest and the biggest a square in the others' tile can be, and the space between them. */
private val SquareMin = 12.dp
private val SquareMax = 28.dp
private val SquareGap = 4.dp

/** At most this many squares in the others' tile: past it, the last is "+N", so that they never get tiny. */
private const val MAX_SQUARES = 150

/** The squares' four shades, from the least watched to the most: the data's blue, fainter to full. */
private val Shades = floatArrayOf(0.25f, 0.45f, 0.7f, 1f)

/**
 * The tile of all the channels after the top five, [width] × [height] at [at]: a square for
 * each, the most watched first, shaded by how much you watched it ([shadeLevels]: brighter is
 * more), over how many there are and their watch time ([share] of it all), with a key from less
 * to more. They really are that share of your watch time, so the tile keeps its size. Tapping a
 * square shows its channel's name and watch time; holding it picks it ([onPick]). When there
 * are more than fit, the last of them is "+N", which lists them all ([onShowAll]). A tile with
 * no room for squares has only the words.
 */
@Composable
private fun OthersTile(
    rest: List<ChannelTime>,
    share: String,
    shape: Shape,
    width: Dp,
    height: Dp,
    selected: String?,
    onPick: (ChannelTime) -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier,
) {
    val c = LocalAnalytics.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val roomy = width > 120.dp
    val pad = if (roomy) 14.dp else 10.dp
    val inner = width - pad * 2
    val name = channelCount(rest.size).replace("channel", "other channel")
    val nameStyle = AnalyticsText.body.copy(fontSize = if (roomy) 15.sp else 12.sp, fontWeight = FontWeight.SemiBold, lineHeight = if (roomy) 18.sp else 15.sp)
    val lineStyle = numberStyle(13.sp, FontWeight.Medium)
    val chipStyle = AnalyticsText.caption.copy(fontWeight = FontWeight.SemiBold)
    val keyStyle = AnalyticsText.axis
    val showName = height >= 28.dp
    val showLine = width >= 80.dp && height >= 56.dp
    // The words' height, for the squares to have the rest.
    val words = remember(measurer, nameStyle, lineStyle, showName, showLine, density) {
        with(density) {
            ((if (showName) measurer.measure(name, nameStyle, maxLines = 1).size.height else 0) +
                (if (showLine) measurer.measure("0", lineStyle, maxLines = 1).size.height else 0)).toDp()
        }
    }
    val gridHeight = height - pad * 2 - words - 8.dp
    val grid = remember(rest.size, inner, gridHeight, density, measurer) {
        with(density) {
            squaresGrid(rest.size, inner.toPx(), gridHeight.toPx(), SquareMin.toPx(), SquareMax.toPx(), SquareGap.toPx(), MAX_SQUARES) { hidden ->
                measurer.measure("+$hidden", chipStyle, maxLines = 1).size.width + 12.dp.toPx()
            }
        }
    }
    val levels = remember(rest) { shadeLevels(rest.map { it.watchedMs }) }
    /** The square tapped, whose channel shows over it. */
    var tapped by remember(rest) { mutableStateOf<Int?>(null) }
    // The key beside the name, when there's room for both.
    val keyFits = remember(grid, name, nameStyle, inner, density) {
        grid != null && with(density) {
            val key = measurer.measure("less", keyStyle).size.width + measurer.measure("more", keyStyle).size.width +
                (Shades.size * 9 + (Shades.size + 1) * 3).dp.toPx()
            measurer.measure(name, nameStyle, maxLines = 1).size.width + 12.dp.toPx() + key <= inner.toPx()
        }
    }

    Box(modifier.size(width, height).background(c.tileOther, shape)) {
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (grid != null) {
                val chip = remember(grid) { if (grid.chipCells > 0) measurer.measure("+${grid.hidden}", chipStyle, maxLines = 1) else null }
                Canvas(
                    Modifier
                        .size(inner, gridHeight)
                        .pointerInput(grid, rest) {
                            val gap = SquareGap.toPx()
                            detectTapGestures(
                                onTap = { p ->
                                    val cell = grid.cellAt(p, gap)
                                    when {
                                        cell == null -> tapped = null
                                        cell < grid.squares -> tapped = if (tapped == cell) null else cell
                                        else -> onShowAll()
                                    }
                                },
                                onLongPress = { p -> grid.cellAt(p, gap)?.takeIf { it < grid.squares }?.let { onPick(rest[it]) } },
                            )
                        },
                ) {
                    val gap = SquareGap.toPx()
                    val step = grid.size + gap
                    val corner = CornerRadius(min(3.dp.toPx(), grid.size * 0.2f))
                    for (i in 0 until grid.squares) {
                        val topLeft = Offset(i % grid.columns * step, i / grid.columns * step)
                        val dim = selected != null && selected != rest[i].key
                        drawRoundRect(c.accent.copy(alpha = Shades[levels[i]] * if (dim) 0.4f else 1f), topLeft, Size(grid.size, grid.size), corner)
                        if (i == tapped) {
                            val ring = 2.dp.toPx()
                            drawRoundRect(
                                c.text,
                                topLeft - Offset(ring, ring),
                                Size(grid.size + 2 * ring, grid.size + 2 * ring),
                                CornerRadius(corner.x + ring),
                                style = Stroke(1.5.dp.toPx()),
                            )
                        }
                    }
                    chip?.let { text ->
                        val topLeft = Offset(grid.squares % grid.columns * step, grid.squares / grid.columns * step)
                        val chipSize = Size(grid.chipCells * step - gap, grid.size)
                        drawRoundRect(c.track, topLeft, chipSize, CornerRadius(min(6.dp.toPx(), grid.size / 2)))
                        drawText(
                            text,
                            c.text,
                            topLeft + Offset((chipSize.width - text.size.width) / 2, (chipSize.height - text.size.height) / 2),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (showName) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = nameStyle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (keyFits) ShadeKey(keyStyle)
                }
            }
            if (showLine) {
                val time = compactTime(rest.sumOf { it.watchedMs })
                Text(
                    firstFitting(
                        listOfNotNull("$time · $share · one square each".takeIf { grid != null }, "$time · $share", time),
                        lineStyle,
                        inner,
                    ),
                    style = lineStyle,
                    color = c.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // The tapped square's channel, over it (or under it, at the top).
        val shown = tapped?.takeIf { grid != null && it < grid.squares }
        if (grid != null && shown != null) {
            val anchor = with(density) {
                val step = grid.size + SquareGap.toPx()
                val left = pad.toPx() + shown % grid.columns * step
                val top = pad.toPx() + shown / grid.columns * step
                Rect(left, top, left + grid.size, top + grid.size)
            }
            TipAt(anchor, Modifier.matchParentSize()) { SquareTip(rest[shown]) }
        }
    }
}

/** Which of [SquaresGrid]'s cells is at [p]: a square's index, the chip's ([SquaresGrid.squares]), or null for neither. */
private fun SquaresGrid.cellAt(p: Offset, gap: Float): Int? {
    // The gap after a square counts as the square, to be easier to tap.
    val step = size + gap
    if (p.x < 0f || p.y < 0f) return null
    val column = (p.x / step).toInt()
    if (column >= columns) return null
    val i = (p.y / step).toInt() * columns + column
    return when {
        i < squares -> i
        i < squares + chipCells -> squares
        else -> null
    }
}

/** less ■■■■ more: the squares' shades, from the least watched to the most. */
@Composable
private fun ShadeKey(style: TextStyle) {
    val c = LocalAnalytics.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text("less", style = style, color = c.textFaint)
        Shades.forEach { a -> Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(c.accent.copy(alpha = a))) }
        Text("more", style = style, color = c.textFaint)
    }
}

/** A channel's name and watch time, over its square. */
@Composable
private fun SquareTip(channel: ChannelTime) {
    val c = LocalAnalytics.current
    Column(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(c.text)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(channel.name, style = AnalyticsText.small.copy(fontWeight = FontWeight.SemiBold), color = c.onText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            "${formatWatchTime(channel.watchedMs)} · ${videoCount(channel.videos)}",
            style = AnalyticsText.caption,
            color = c.onText.copy(alpha = 0.8f),
            maxLines = 1,
        )
    }
}

/**
 * [content] just over [anchor] (or just under it, when there's no room over it), and as near
 * its middle as the space allows: all of it in the space, which is where [anchor] is measured.
 */
@Composable
private fun TipAt(anchor: Rect, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val tip = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val gap = 6.dp.toPx()
            val x = (anchor.center.x - tip.width / 2f).roundToInt().coerceIn(0, max(0, constraints.maxWidth - tip.width))
            val over = anchor.top - gap - tip.height
            val y = if (over >= 0f) over.roundToInt() else (anchor.bottom + gap).roundToInt().coerceAtMost(max(0, constraints.maxHeight - tip.height))
            tip.place(x, y)
        }
    }
}

// --- Categories, and subscriptions ---------------------------------------------------------------

/**
 * YouTube's categories of what you watch: a donut of the top four and the rest, the list beside
 * it (or under it, where the names wouldn't fit beside it); "All" lists every one. Each a pick.
 */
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
        ChartBeside(Modifier.padding(top = 16.dp), chart = {
            Donut(
                shown.indices.map { shown[it].watchedMs to shade(it) } + listOfNotNull((othersMs to c.other).takeIf { othersMs > 0 }),
                size = 160.dp,
                stroke = 22.dp,
                modifier = Modifier.semantics {
                    contentDescription = "Watch time by category: " + shown.joinToString(", ") { "${it.name} ${percent(it.watchedMs, total)}" } +
                        (if (othersMs > 0) ", ${others.size} others ${percent(othersMs, total)}" else "")
                },
            ) {
                // Inside the hole at any size the donut is drawn at.
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth(0.675f)) {
                    Text(percent(middle.watchedMs, total), style = numberStyle(26.sp), color = c.text, maxLines = 1)
                    Text(middle.name, style = AnalyticsText.axis, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }) {
            Column {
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

/** The share of your watch time from channels you subscribe to, as a ring, and both parts beside it (or under it), each a pick. */
@Composable
private fun SubscriptionsCard(stats: WatchStats, picked: StatsFilter?, onPick: (StatsFilter) -> Unit, modifier: Modifier) {
    val c = LocalAnalytics.current
    val selected = picked?.key
    val subscribed = stats.subscribed.watchedMs
    val other = stats.notSubscribed.watchedMs
    val total = subscribed + other
    AnalyticsCard(modifier) {
        CardHeader("Subscriptions", "Share of watch time from channels you follow")
        ChartBeside(Modifier.padding(top = 16.dp), chart = {
            Ring(
                if (total > 0) subscribed.toFloat() / total else 0f,
                c.accent.copy(alpha = if (selected == StatsFilter.NOT_SUBSCRIBED) 0.3f else 1f),
                size = 160.dp,
                stroke = 16.dp,
                track = c.notSubscribed.copy(alpha = if (selected == StatsFilter.SUBSCRIBED) 0.3f else 1f),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(percent(subscribed, total), style = numberStyle(32.sp), color = c.text, maxLines = 1)
                    Text("subscribed", style = AnalyticsText.axis, color = c.textMuted, maxLines = 1)
                }
            }
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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

/**
 * Every channel you came back to without subscribing, the most watched first: a tile for each,
 * with Subscribe, in a row that scrolls sideways. Tapping a tile opens the channel.
 */
@Composable
private fun WorthSubscribingCard(
    channels: List<ChannelTime>,
    avatars: Map<String, String>,
    onSubscribe: (ChannelTime) -> Unit,
    onOpenChannel: (Channel) -> Unit,
) {
    val times = WatchStats.MIN_VIDEOS_TO_SUBSCRIBE.let { if (it == 2) "twice" else "$it times" }
    AnalyticsCard(Modifier.fillMaxWidth()) {
        CardHeader("Worth subscribing to?", "Channels you came back to at least $times · ${channels.size}")
        ChannelRow(channels, key = { it.key }, name = { it.name }, Modifier.padding(top = 16.dp)) { ch, m, nameSlack ->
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
                nameSlack = nameSlack,
            )
        }
    }
}

/** The channels you subscribe to but haven't watched in 3 months: a tile for each, with Unsubscribe. */
@Composable
private fun NotWatchedCard(channels: List<Channel>, onUnsubscribe: (Channel) -> Unit, onOpenChannel: (Channel) -> Unit) {
    var all by rememberSaveable { mutableStateOf(false) }
    AnalyticsCard(Modifier.fillMaxWidth()) {
      BoxWithConstraints {
        val columns = tileColumns(maxWidth)
        // Two rows at first.
        val first = columns * 2
        Column {
        CardHeader(
            "Not watched in 3 months",
            "Channels you subscribe to",
            trailing = if (channels.size > first) {
                { CardLink(if (all) "Show fewer" else "Show all ${channels.size}", onClick = { all = !all }) }
            } else {
                null
            },
        )
        ChannelGrid(if (all) channels else channels.take(first), columns, Modifier.padding(top = 16.dp)) { ch, m ->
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
    }
}

/** Room between channels' tiles. */
private val TileSpacing = 12.dp

/** The narrowest a channel's tile gets: room for its picture, two lines of name and Unsubscribe. */
private val MinTileWidth = 140.dp

/** How many channels' tiles go across [width]: as many as fit, two to five. */
private fun tileColumns(width: Dp): Int = tileColumns(width.value, MinTileWidth.value, TileSpacing.value)

/** How many tiles at least [least] wide, [gap] apart, go across [width]: as many as fit, two to five. */
internal fun tileColumns(width: Float, least: Float, gap: Float): Int = ((width + gap) / (least + gap)).toInt().coerceIn(2, 5)

/** [items] as tiles, [columns] to a row, each row as tall as its tallest. */
@Composable
private fun <T> ChannelGrid(items: List<T>, columns: Int, modifier: Modifier, tile: @Composable (T, Modifier) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(TileSpacing)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(TileSpacing)) {
                row.forEach { tile(it, Modifier.weight(1f).fillMaxHeight()) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * [items] as tiles in a row that scrolls sideways, as many to the width as fit (two to five).
 * When there are more, a part of the next one shows too, and while some are past an edge, that
 * edge fades out and has a round arrow that scrolls a row's worth on. The tiles are as tall as
 * each other: tiles in a row that scrolls can't measure each other, so each gets the room the
 * longest [name] takes more than its own (its name slack), to keep under its other lines.
 */
@Composable
private fun <T> ChannelRow(items: List<T>, key: (T) -> Any, name: (T) -> String, modifier: Modifier, tile: @Composable (T, Modifier, Dp) -> Unit) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = tileColumns(maxWidth)
        val width = if (items.size > columns) {
            (maxWidth - TileSpacing * columns) / (columns + 0.4f)
        } else {
            (maxWidth - TileSpacing * (columns - 1)) / columns
        }
        val page = with(density) { ((width + TileSpacing) * columns).toPx() }
        // How tall each name is in its tile, as ChannelTile sets it.
        val nameWidth = with(density) { (width - TilePadding * 2).roundToPx() }.coerceAtLeast(0)
        val nameHeights = remember(items, nameWidth, density) {
            items.associate { item ->
                key(item) to measurer.measure(
                    name(item),
                    TileNameStyle,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                    constraints = Constraints(maxWidth = nameWidth),
                ).size.height
            }
        }
        val tallest = nameHeights.values.maxOrNull() ?: 0
        // The tiles fade out at an edge with more past it. Not by painting the card's colour
        // over them: the card is see-through.
        val fadeStart by animateFloatAsState(if (state.canScrollBackward) 1f else 0f, label = "start fade")
        val fadeEnd by animateFloatAsState(if (state.canScrollForward) 1f else 0f, label = "end fade")
        LazyRow(
            Modifier
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    val edge = RowFade.toPx()
                    if (fadeStart > 0f) {
                        drawRect(
                            Brush.horizontalGradient(0f to Color.Black.copy(alpha = 1f - fadeStart), 1f to Color.Black, startX = 0f, endX = edge),
                            size = Size(edge, size.height),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                    if (fadeEnd > 0f) {
                        drawRect(
                            Brush.horizontalGradient(0f to Color.Black, 1f to Color.Black.copy(alpha = 1f - fadeEnd), startX = size.width - edge, endX = size.width),
                            topLeft = Offset(size.width - edge, 0f),
                            size = Size(edge, size.height),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                },
            state = state,
            horizontalArrangement = Arrangement.spacedBy(TileSpacing),
        ) {
            items(items, key = key) { item ->
                val slack = with(density) { (tallest - (nameHeights[key(item)] ?: tallest)).toDp() }
                tile(item, Modifier.width(width), slack)
            }
        }
        Box(Modifier.matchParentSize()) {
            RowEdge(state.canScrollBackward, forward = false, Modifier.align(Alignment.CenterStart)) { scope.launch { state.animateScrollBy(-page) } }
            RowEdge(state.canScrollForward, forward = true, Modifier.align(Alignment.CenterEnd)) { scope.launch { state.animateScrollBy(page) } }
        }
    }
}

/** How far in from a [ChannelRow]'s edge its tiles fade out, when there are more past it. */
private val RowFade = 72.dp

/** An edge of a [ChannelRow] with more past it: its round arrow scrolls on. */
@Composable
private fun RowEdge(visible: Boolean, forward: Boolean, modifier: Modifier, onScroll: () -> Unit) {
    val c = LocalAnalytics.current
    AnimatedVisibility(visible, modifier.fillMaxHeight(), enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxHeight()
                .width(RowFade),
            contentAlignment = if (forward) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .shadow(4.dp, CircleShape)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(c.control)
                    .clickable(role = Role.Button, onClick = onScroll),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (forward) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = if (forward) "More channels" else "Back to the first channels",
                    tint = c.text,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

/** Inside a channel's tile. */
private val TilePadding = 16.dp

/** A channel's name in its tile. */
private val TileNameStyle = AnalyticsText.body.copy(fontWeight = FontWeight.SemiBold)

/**
 * A channel's tile: its picture, name and [line] right under it, and a button (Subscribe,
 * Unsubscribe) at the bottom. Tapping the rest opens the channel. Given a height (a row of a
 * grid), the room it doesn't need goes over the button; in a row that scrolls, [nameSlack] (how
 * much taller the longest name in the row is than this one) goes there, so the buttons line up.
 */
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
    nameSlack: Dp? = null,
) {
    val c = LocalAnalytics.current
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(c.raised)
            .then(if (onOpen != null) Modifier.clickable(onClickLabel = "Open the channel", onClick = onOpen) else Modifier)
            .padding(TilePadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ChannelBadge(name, key, avatarUrl, 48.dp)
        Text(
            name,
            style = TileNameStyle,
            color = c.text,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp),
        )
        if (line != null) {
            Text(
                line,
                style = numberStyle(12.sp, FontWeight.Medium),
                color = c.textMuted,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (nameSlack != null) Spacer(Modifier.height(12.dp + nameSlack)) else Spacer(Modifier.weight(1f).heightIn(min = 12.dp))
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
