package com.antenna.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.antenna.data.Analytics
import com.antenna.data.SittingStats
import com.antenna.data.StatsFilter
import com.antenna.data.StatsFilter.Kind
import com.antenna.data.StatsRange
import com.antenna.data.WatchStats
import com.antenna.data.formatWatchTime
import com.antenna.data.hourIndex
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import java.time.format.TextStyle as DateStyle

// The Analytics tab's Habits: how much and when you watch. Watch time by day in a chart that
// zooms, the headline numbers, how much of videos you finish, how long and how new they are,
// your sittings, and the hours of the week you watch in.

/**
 * Habits' cards. [none] says why the cards from the history have nothing to show (nothing in
 * the stretch zoomed to, say), or is null: then only the chart and the sittings are left.
 */
internal fun LazyListScope.habits(
    n: Analytics,
    window: TimeWindow,
    today: Long,
    wide: Boolean,
    none: String?,
    pick: (StatsFilter) -> Unit,
    pickTime: (List<StatsFilter>) -> Unit,
) {
    item(key = "watchTime") { WatchTimeHero(n, window, today, wide, pickTime) }
    if (none != null) {
        item(key = "noneHere") { NoteCard(none) }
        item(key = "sittings") { SittingsCard(n.sittings, narrowed = n.filters.isNotEmpty(), Modifier.fillMaxWidth()) }
        return
    }
    item(key = "tiles") { StatTiles(n, today) }
    item(key = "finish") {
        CardPair(
            { m -> FinishCard(n.forCard(Kind.Completion), n.picked(Kind.Completion), pick, m) },
            { m -> LengthCard(n.forCard(Kind.Length), n.picked(Kind.Length), pick, m) },
        )
    }
    item(key = "age") {
        CardPair(
            { m -> AgeCard(n.forCard(Kind.Age), n.picked(Kind.Age), wide, pick, m) },
            { m -> SittingsCard(n.sittings, narrowed = n.filters.isNotEmpty(), m) },
            weights = 1.6f to 1f,
            minWidth = 300.dp,
        )
    }
    item(key = "heatmap") { HeatmapCard(n.forCard(Kind.Day), n.hours, n.picked(Kind.Hour), pickTime) }
}

// --- Watch time -----------------------------------------------------------------------------

private val fullDate = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val busiestDate = DateTimeFormatter.ofPattern("EEE, MMM d")

/**
 * Watch time, big, over the chart of it (WatchTimeChart): by day at first, from the start of
 * the range (or of your history, if that's later) to today. Pinching zooms in to the hours of a
 * few days, or out to weeks; dragging goes back in time, within the range. Tapping a day picks
 * it; tapping an hour picks that day and that hour of the day (two picks, so taking off the
 * day leaves that hour of every day); tapping a week zooms in to it. Beside the number: the
 * busiest day and when you usually watch, in the bars in view when the numbers are zoomed in,
 * like the rest of the tab, else in all of the range (a day picked in the chart, say).
 */
@Composable
private fun WatchTimeHero(n: Analytics, window: TimeWindow, today: Long, wide: Boolean, onPick: (List<StatsFilter>) -> Unit) {
    val c = LocalAnalytics.current
    val stats = n.forCard(Kind.Day)
    val zoomed = n.hours != null
    val scope = rememberCoroutineScope()
    val series = remember(stats.hourly) { TimeSeries(stats.hourly) }
    // What's in view, as whole bars: worked out again when a bar comes into view or goes out
    // of it, not with every move of a finger.
    val bars by remember(window) { derivedStateOf { window.bars() } }
    val last = window.last.roundToLong()
    val view = remember(series, bars, last) { viewOf(series, bars, last) }
    val showsAll by remember(window) { derivedStateOf { window.showsAll } }

    val pickedDay = n.picked(Kind.Day)?.key?.toLongOrNull()
    val pickedHour = n.picked(Kind.Hour)?.key?.toIntOrNull()?.takeIf { it in 0..23 }
    fun date(d: Long) = LocalDate.ofEpochDay(d)
    fun dayPick(d: Long) = StatsFilter(Kind.Day, d.toString(), date(d).format(fullDate))
    fun hourPick(h: Int) = StatsFilter(Kind.Hour, h.toString(), hourRange(h))
    val inView = rangeLabel(view.from, view.to, view.toNow, today)

    // The big number: the day or the hour picked, else the bars in view.
    val (what, total) = when {
        pickedDay != null && pickedHour != null ->
            "${date(pickedDay).format(shortDate)}, ${hourRange(pickedHour)}" to series.value(Step.Hour, hourIndex(pickedDay, pickedHour))
        pickedDay != null -> date(pickedDay).format(fullDate) to series.value(Step.Day, pickedDay * 24)
        // An hour of every day: in the days zoomed to, like the rest of the tab, else in all of them.
        pickedHour != null && zoomed -> "${hourRange(pickedHour)} each day, ${inView.lowercaseStart()}" to view.byHour[pickedHour]
        pickedHour != null -> "${hourRange(pickedHour)}, every day" to stats.byHour[pickedHour]
        else -> inView.lowercaseStart() to view.watchedMs
    }

    // A day's average from the first hour anything (of what's picked) could have been
    // watched, to now: not over the hours of today still to come.
    val firstHour = max(window.first.roundToLong(), (series.firstDay ?: today) * 24)
    val nowHour = hourIndexAt(n.now) + 1
    fun perDay(ms: Long, from: Long, to: Long): Long? {
        val hours = min(to, nowHour) - max(from, firstHour)
        return if (hours < 24) null else ms * 24 / hours
    }
    val busiest = if (zoomed) view.busiestDay?.let { it to view.busiestMs } else series.days.maxByOrNull { it.value }?.toPair()
    val average = if (zoomed) perDay(view.watchedMs, view.from, view.to) else perDay(stats.watchedMs, firstHour, last)
    val byHour = if (zoomed) view.byHour else stats.byHour
    val usual = byHour.indices.maxByOrNull { byHour[it] }?.takeIf { byHour[it] > 0 }
    val timePicked = pickedDay != null || pickedHour != null
    // Under it: the sittings it took, and for the bars in view, a day's average and how it compares with before.
    // (Not "0 min across 1 sitting": a play counts by when it was, a video by when it was last watched.)
    val line = listOfNotNull(
        n.sittings?.sittings?.takeIf { it > 0 && n.shown.videos > 0 }?.let { "across $it sitting${if (it == 1) "" else "s"}" },
        average?.takeIf { !timePicked }?.let { "${formatWatchTime(it)} a day on average" },
        trendOf(n)?.takeIf { !timePicked && !zoomed },
    ).joinToString(" · ")

    val headline = @Composable { m: Modifier ->
        Column(m) {
            Text(
                "Watch time · $what",
                style = AnalyticsText.body.copy(fontWeight = FontWeight.Medium),
                color = c.textMuted,
                modifier = Modifier.semantics { heading() },
            )
            DurationText(total, if (wide) 64.sp else 48.sp, if (wide) 32.sp else 24.sp, Modifier.padding(top = 6.dp), tracking = (-0.03).em)
            if (line.isNotEmpty()) Text(line, style = AnalyticsText.body, color = c.textMuted, modifier = Modifier.padding(top = 8.dp))
        }
    }
    val facts = @Composable { m: Modifier ->
        Row(m.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val size = if (wide) Modifier.widthIn(min = 132.dp).fillMaxHeight() else Modifier.weight(1f).fillMaxHeight()
            busiest?.let { (day, ms) -> HeroFact("Busiest day", date(day).format(busiestDate), formatWatchTime(ms), size) }
            usual?.let { h -> HeroFact("Usual time", hourOfDayLabel(h), usualTimeWord(h), size) }
        }
    }
    val description = buildString {
        append("Watch time by ${if (window.step == Step.Hour) "hour" else if (window.step == Step.Week) "week" else "day"}, $inView: ")
        append(formatWatchTime(view.watchedMs))
        busiest?.let { (day, ms) -> append(". Busiest ${date(day).format(busiestDate)}, ${formatWatchTime(ms)}") }
        average?.let { append("; ${formatWatchTime(it)} a day on average") }
        append(". Its actions zoom in and out, and show earlier or later.")
    }

    AnalyticsCard(
        Modifier.fillMaxWidth(),
        hero = true,
        padding = if (wide) PaddingValues(start = 28.dp, end = 28.dp, top = 28.dp, bottom = 12.dp) else PaddingValues(20.dp),
    ) {
        if (wide) {
            Row(verticalAlignment = Alignment.Top) {
                headline(Modifier.weight(1f))
                facts(Modifier.padding(start = 24.dp))
            }
        } else {
            headline(Modifier)
            facts(Modifier.fillMaxWidth().padding(top = 16.dp))
        }
        Spacer(Modifier.height(if (wide) 24.dp else 16.dp))
        WatchTimeChart(
            series = series,
            window = window,
            picked = TimePick(pickedDay, pickedHour),
            nowHour = nowHour,
            onTap = { step, start ->
                val d = Math.floorDiv(start, 24L)
                when (step) {
                    Step.Hour -> {
                        val h = Math.floorMod(start, 24L).toInt()
                        onPick(if (pickedDay == d && pickedHour == h) emptyList() else listOf(dayPick(d), hourPick(h)))
                    }
                    Step.Day -> onPick(if (pickedDay == d && pickedHour == null) emptyList() else listOf(dayPick(d)))
                    Step.Week -> scope.launch { window.animateTo(start.toDouble(), Step.Week.hours.toDouble()) }
                }
            },
            description = description,
        )
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Pinch to zoom, drag to scroll, hold a bar for its time",
                style = AnalyticsText.caption,
                color = c.textFaint,
                modifier = Modifier.weight(1f),
            )
            if (!showsAll) CardLink("Show all", onClick = { scope.launch { window.animateTo(window.last - window.maxSpan, window.maxSpan) } })
        }
    }
}

/** A number beside the big one: what it is, the number, and a word more. */
@Composable
private fun HeroFact(label: String, value: String, detail: String, modifier: Modifier) {
    val c = LocalAnalytics.current
    InnerTile(modifier) {
        Text(label, style = AnalyticsText.caption, color = c.textFaint)
        Text(value, style = numberStyle(20.sp), color = c.text, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
        Text(detail, style = AnalyticsText.caption, color = c.textMuted, maxLines = 1)
    }
}

/** "Last 15 days" → "last 15 days", to follow "Watch time ·"; dates stay as they are. */
private fun String.lowercaseStart(): String = if (startsWith("Last ") || this == "Today") replaceFirstChar { it.lowercase() } else this

// --- The headline numbers -----------------------------------------------------------------------

/** Videos (with how many you finished), channels, the day streak and sittings: four across where they fit, else two by two. */
@Composable
private fun StatTiles(n: Analytics, today: Long) {
    val s = n.shown
    val sittings = n.sittings
    val tiles = listOf<@Composable (Modifier) -> Unit>(
        { m -> VideosTile(s, m) },
        { m -> NumberTile("Channels", s.channels.toString(), s.topChannels.firstOrNull()?.let { "${it.name} leads" }, m) },
        { m -> StreakTile(n, today, m) },
        { m ->
            val each = sittings?.takeIf { it.sittings > 0 }?.let {
                val videos = perSitting(it.videos, it.sittings)
                "${formatWatchTime(it.playedMs / it.sittings)} each · $videos video${if (videos == "1") "" else "s"}"
            }
            NumberTile("Sittings", sittings?.sittings?.toString() ?: "–", each ?: if (sittings == null) "recorded as you watch" else "none in this time", m)
        },
    )
    // Each as tall as the tallest in its row, so the row's edges line up.
    AdaptiveGrid(columns = listOf(4, 2), minItemWidth = 150.dp) {
        tiles.forEach { it(Modifier) }
    }
}

private val TilePadding = PaddingValues(20.dp)

/** Videos, with a ring of the share you watched to the end (of those that have one: not live streams). */
@Composable
private fun VideosTile(s: WatchStats, modifier: Modifier) {
    val c = LocalAnalytics.current
    val finished = s.completion[0]
    val withEnd = s.completion.sum()
    AnalyticsCard(modifier, padding = TilePadding) {
        // The ring as big as fits beside the words, or over them in a narrow tile.
        ChartBeside(minChart = 32.dp, maxChart = 56.dp, gap = 14.dp, gapUnder = 10.dp, alignment = Alignment.Start, chart = {
            Ring(if (withEnd > 0) finished.toFloat() / withEnd else 0f, c.accent, 56.dp, 7.dp)
        }) {
            Column {
                Text("Videos", style = AnalyticsText.caption, color = c.textFaint)
                Text(s.videos.toString(), style = numberStyle(28.sp), color = c.text)
                val line = if (withEnd == 0 && s.videos > 0) "Only live streams" else "${percent(finished.toLong(), withEnd.toLong())} to the end"
                Text(line, style = AnalyticsText.caption, color = c.textMuted, maxLines = 1)
            }
        }
    }
}

/** A headline number: what it is, the number, and a line more. */
@Composable
private fun NumberTile(label: String, value: String, line: String?, modifier: Modifier) {
    val c = LocalAnalytics.current
    AnalyticsCard(modifier, padding = TilePadding) {
        Text(label, style = AnalyticsText.caption, color = c.textFaint)
        Text(value, style = numberStyle(28.sp), color = c.text)
        if (line != null) Text(line, style = AnalyticsText.caption, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Days in a row with something played, up to today (or yesterday), against the best run; and
 * a strip of the days of the range (the last 30 at most), the ones of this run in blue.
 */
@Composable
private fun StreakTile(n: Analytics, today: Long, modifier: Modifier) {
    val c = LocalAnalytics.current
    val s = n.sittings
    AnalyticsCard(modifier, padding = TilePadding) {
        Text("Day streak", style = AnalyticsText.caption, color = c.textFaint)
        if (s == null) {
            Text("–", style = numberStyle(28.sp), color = c.text)
            Text("recorded as you watch", style = AnalyticsText.caption, color = c.textMuted)
            return@AnalyticsCard
        }
        val days = s.currentStreak
        val best = if (days >= s.longestStreak) " · your best" else " · best ${s.longestStreak}"
        val words = SpanStyle(fontFamily = FontFamily.Default, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.textMuted)
        Text(
            buildAnnotatedString {
                append(days.toString())
                withStyle(words) { append(" day${if (days == 1) "" else "s"}$best") }
            },
            style = numberStyle(28.sp),
            color = c.text,
            maxLines = 1,
        )
        // The days of the range: a week, 30 days, or as far back as the history goes (30 days at most).
        val firstDay = when (n.range) {
            StatsRange.All -> n.firstWatched?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay() } ?: today
            else -> today - (n.range.days ?: 1) + 1
        }
        val streak = s.lastDay?.takeIf { days > 0 }?.let { (it - days + 1)..it }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp).height(8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (d in max(firstDay, today - 29)..today) {
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(if (streak != null && d in streak) c.accent else c.track))
            }
        }
    }
}

/** "1", "2.4": how many videos a sitting has, on average. */
private fun perSitting(videos: Int, sittings: Int): String {
    val tenths = (videos * 10 + sittings / 2) / sittings
    return if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
}

/** "+12% vs the 7 days before": watch time against as many days before the range, when the history goes back that far. */
private fun trendOf(n: Analytics): String? {
    val days = n.range.days ?: return null
    val before = n.previous?.watchedMs?.takeIf { it > 0 } ?: return null
    val change = ((n.shown.watchedMs - before) * 100.0 / before).roundToInt()
    return when {
        change == 0 -> "as much as the $days days before"
        change > 0 -> "+$change% vs the $days days before"
        else -> "−${-change}% vs the $days days before"
    }
}

// --- How much you finish, and how long ---------------------------------------------------------

/**
 * How far into videos you get, as a waffle: a square for each video (or for a few, when they
 * don't fit), finished first, then over half, under half and barely started; each a pick.
 */
@Composable
private fun FinishCard(stats: WatchStats, picked: StatsFilter?, onPick: (StatsFilter) -> Unit, modifier: Modifier) {
    val c = LocalAnalytics.current
    val selected = picked?.key?.toIntOrNull()
    val counts = stats.completion
    val total = counts.sum()
    val colors = listOf(c.accent, c.overHalf, c.underHalf, c.warn)
    val density = LocalDensity.current
    var width by remember { mutableIntStateOf(0) }
    val columns = if (width <= 0) 0 else with(density) { ((width + WaffleGap.toPx()) / (WaffleCell + WaffleGap).toPx()).toInt() }
    val unit = if (columns <= 0) 1 else waffleUnit(total, columns * WAFFLE_ROWS)
    val cells = remember(counts, unit) { waffleCells(counts, unit) }
    val labels = WatchStats.COMPLETION_LABELS
    AnalyticsCard(modifier) {
        CardHeader(
            "How much you finish",
            if (unit == 1) "Each square is one video · $total total" else "Each square is $unit videos · $total total",
        )
        if (total == 0) {
            val none = if (stats.videos > 0) "Only live streams here: they have no end to get to." else "Nothing watched in this range."
            EmptyLine(none, Modifier.padding(top = 12.dp))
            return@AnalyticsCard
        }
        Waffle(
            cells,
            colors.mapIndexed { i, color -> if (selected == null || selected == i) color else color.copy(alpha = 0.3f) },
            description = counts.indices.joinToString(", ") { "${counts[it]} ${labels[it].lowercase()}" },
            modifier = Modifier.padding(top = 18.dp).onSizeChanged { width = it.width },
        )
        // Two across when the longest name fits whole, else one under the other.
        AdaptiveGrid(columns = listOf(2, 1), Modifier.padding(top = 12.dp), gap = 16.dp, rowGap = 0.dp, byContent = true) {
            counts.indices.forEach { i ->
                val dim = selected != null && selected != i
                Row(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClickLabel = "Show the numbers of these videos") {
                            onPick(StatsFilter(Kind.Completion, i.toString(), labels[i]))
                        }
                        .heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val alpha = if (dim) 0.4f else 1f
                    Swatch(colors[i].copy(alpha = alpha), size = 12.dp)
                    Text(labels[i], style = AnalyticsText.small, color = c.textSecondary.copy(alpha = alpha), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(counts[i].toString(), style = numberStyle(13.sp, FontWeight.Medium), color = c.text.copy(alpha = alpha))
                    Text(
                        percent(counts[i].toLong(), total.toLong()),
                        style = numberStyle(12.sp, FontWeight.Medium),
                        color = c.textFaint.copy(alpha = alpha),
                        modifier = Modifier.widthIn(min = 34.dp),
                    )
                }
            }
        }
    }
}

/** The lengths, as short as fits under a column. */
private val LengthColumns = listOf("Under 5 min", "5–20 min", "20–60 min", "Over 1 h")

/** The room for a length's column, with its time over it, and the tallest column. */
private val LengthPlot = 186.dp
private val LengthBar = 140.dp

/**
 * Watch time by how long videos are, as columns, with a ring under each for how many of them
 * you finish (no second scale: the rings carry it). Each a pick.
 */
@Composable
private fun LengthCard(stats: WatchStats, picked: StatsFilter?, onPick: (StatsFilter) -> Unit, modifier: Modifier) {
    val c = LocalAnalytics.current
    val selected = picked?.key?.toIntOrNull()
    val most = stats.byLength.maxOfOrNull { it.watchedMs }?.coerceAtLeast(1) ?: 1
    AnalyticsCard(modifier) {
        CardHeader("Video length", "Bars are watch time · rings are how much you finish")
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 18.dp)
                .drawBehind {
                    val y = LengthPlot.toPx()
                    drawLine(c.axis, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            stats.byLength.forEachIndexed { i, l ->
                val label = WatchStats.LENGTH_LABELS[i]
                val alpha = if (selected != null && selected != i) 0.35f else 1f
                val finished = percent(l.finished.toLong(), l.videos.toLong())
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = "Show the numbers of these videos") { onPick(StatsFilter(Kind.Length, i.toString(), label)) }
                        .semantics {
                            contentDescription = if (l.videos == 0) "$label: none" else "$label: ${formatWatchTime(l.watchedMs)}, $finished finished"
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.fillMaxWidth().height(LengthPlot), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                        if (l.videos > 0) {
                            Text(compactTime(l.watchedMs), style = numberStyle(13.sp), color = c.text.copy(alpha = alpha), maxLines = 1)
                        }
                        if (l.watchedMs > 0) {
                            Box(
                                Modifier
                                    .padding(top = 6.dp)
                                    .widthIn(max = 64.dp)
                                    .fillMaxWidth()
                                    .height(maxOf(4.dp, LengthBar * (l.watchedMs.toFloat() / most)))
                                    .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                                    .background(c.accent.copy(alpha = 0.85f * alpha)),
                            )
                        }
                    }
                    // Smaller where a column is narrow (a small phone), rather than cut short.
                    Text(
                        LengthColumns[i],
                        style = AnalyticsText.caption,
                        color = c.textSecondary.copy(alpha = alpha),
                        maxLines = 1,
                        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = AnalyticsText.caption.fontSize, stepSize = 0.5.sp),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Ring(
                        if (l.videos > 0) l.finished.toFloat() / l.videos else 0f,
                        c.warn.copy(alpha = alpha),
                        44.dp,
                        5.dp,
                        Modifier.padding(top = 6.dp, bottom = 4.dp),
                    ) {
                        Text(if (l.videos > 0) finished else "–", style = numberStyle(11.sp), color = c.text.copy(alpha = alpha))
                    }
                }
            }
        }
    }
}

// --- How new, and sittings ---------------------------------------------------------------------

/** How new videos were when you watched them: the share of videos in one bar, then a row for each age, a pick. */
@Composable
private fun AgeCard(stats: WatchStats, picked: StatsFilter?, wide: Boolean, onPick: (StatsFilter) -> Unit, modifier: Modifier) {
    val c = LocalAnalytics.current
    val selected = picked?.key?.toIntOrNull()
    val labels = WatchStats.AGE_LABELS
    AnalyticsCard(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text("How new", style = AnalyticsText.title, color = c.text, modifier = Modifier.weight(1f).semantics { heading() })
            stats.medianAgeMs?.let { age ->
                Text(
                    buildAnnotatedString {
                        append("usually ")
                        withStyle(SpanStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, color = c.text)) { append(formatAge(age)) }
                        append(" old when you watch")
                    },
                    style = AnalyticsText.small,
                    color = c.textMuted,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        }
        if (stats.withAge == 0) {
            EmptyLine("When these videos came out isn't known.", Modifier.padding(top = 12.dp))
            return@AnalyticsCard
        }
        SegmentBar(
            stats.byAge.mapIndexed { i, a -> a.videos.toLong() to c.ordinal[i].copy(alpha = if (selected == null || selected == i) 1f else 0.3f) },
            height = 28.dp,
            radius = 8.dp,
            description = "Videos by how new they were: " + stats.byAge.indices.joinToString(", ") { "${labels[it].lowercase()} ${stats.byAge[it].videos}" },
            modifier = Modifier.padding(top = 18.dp, bottom = 10.dp),
        )
        stats.byAge.forEachIndexed { i, a ->
            ListRow(
                label = labels[i],
                value = videoCount(a.videos),
                swatch = c.ordinal[i],
                meta = formatWatchTime(a.watchedMs).takeIf { a.videos > 0 },
                metaWidth = if (wide) 90.dp else null,
                valueWidth = if (wide) 90.dp else null,
                first = i == 0,
                dimmed = selected != null && selected != i,
                clickLabel = "Show the numbers of these videos",
                onClick = { onPick(StatsFilter(Kind.Age, i.toString(), labels[i])) },
            )
        }
    }
}

/** "5 hours", "2 days", "3 months": how old a video was. */
private fun formatAge(ms: Long): String {
    val hours = ms / 3_600_000
    val days = hours / 24
    fun count(n: Long, unit: String) = "$n $unit${if (n == 1L) "" else "s"}"
    return when {
        hours < 1 -> "under an hour"
        days < 1 -> count(hours, "hour")
        days < 30 -> count(days, "day")
        days < 365 -> count(days / 30, "month")
        else -> count(days / 365, "year")
    }
}

/**
 * How you sit down to watch, from the watch log: videos per sitting (stretches of watching
 * less than half an hour apart), videos played again, and what was actually played, against
 * the watch time the rest of the tab counts. With picks, those of the videos shown.
 */
@Composable
private fun SittingsCard(s: SittingStats?, narrowed: Boolean, modifier: Modifier) {
    val c = LocalAnalytics.current
    val since = s?.let { Instant.ofEpochMilli(it.since).atZone(ZoneId.systemDefault()).format(shortDate) }
    AnalyticsCard(modifier) {
        CardHeader("Sittings", if (since != null) "Recorded since $since" else "Recorded as you watch")
        if (s == null) {
            EmptyLine(
                if (narrowed) "Nothing recorded for these videos yet."
                else "Recorded from now on: how often you sit down to watch, for how long, what you actually play, and the videos you watch again.",
                Modifier.padding(top = 12.dp),
            )
            return@AnalyticsCard
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            InnerTile(Modifier.weight(1f).fillMaxHeight(), padding = PaddingValues(14.dp)) {
                Text(if (s.sittings > 0) perSitting(s.videos, s.sittings) else "–", style = numberStyle(26.sp), color = c.text)
                Text("videos per sitting", style = AnalyticsText.caption, color = c.textMuted)
            }
            InnerTile(Modifier.weight(1f).fillMaxHeight(), padding = PaddingValues(14.dp)) {
                Text(s.rewatched.toString(), style = numberStyle(26.sp), color = c.text)
                Text("rewatched", style = AnalyticsText.caption, color = c.textMuted)
            }
        }
        InnerTile(Modifier.fillMaxWidth().padding(top = 10.dp), padding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Time actually played", style = AnalyticsText.small, color = c.textMuted, modifier = Modifier.weight(1f))
                Text(formatWatchTime(s.playedMs), style = numberStyle(13.sp), color = c.text)
            }
            Text(
                "Watch time counts how far into each video you got, so skipped parts add to it. This counts only what played.",
                style = AnalyticsText.caption.copy(lineHeight = 18.sp),
                color = c.textFaint,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

// --- When you watch ------------------------------------------------------------------------------

/** The heatmap's rows and the gaps between them, and its hour labels under them. */
private val HeatLabels = 40.dp

/** Under the cells, for the hours. */
private val HeatHourBand = 22.dp

/**
 * A heatmap's cells, in px: as wide as a 24th of the room beside the day names allows, and as
 * tall as wide, between 14 dp (the day names' room) and 18 dp; so close to square on a phone
 * held upright, and wide on a tablet. Closer together on a phone.
 */
internal data class HeatCells(val width: Float, val height: Float, val gap: Float) {
    /** How tall the 7 days' rows are, with their gaps. */
    val rows: Float get() = 7 * height + 6 * gap
}

/** [HeatCells] for a heatmap [width] px wide, day names [labels] px of it, at [dp] px a dp. */
internal fun heatCells(width: Float, labels: Float, dp: Float): HeatCells {
    val room = (width - labels).coerceAtLeast(0f)
    val gap = (if (room < 24 * 14 * dp) 2f else 3f) * dp
    val cell = ((room - 23 * gap) / 24).coerceAtLeast(1f)
    return HeatCells(cell, cell.coerceIn(14 * dp, 18 * dp), gap)
}

private val HourMarks = listOf("12a", "3a", "6a", "9a", "12p", "3p", "6p", "9p")

/**
 * The hours of the week you watch in: a row for each day of the week (Monday first), a square
 * for each hour, brighter for more, in the range or the stretch zoomed to ([hours]). Tapping an
 * hour picks it, of every day.
 */
@Composable
private fun HeatmapCard(stats: WatchStats, hours: LongRange?, picked: StatsFilter?, onPick: (List<StatsFilter>) -> Unit) {
    val c = LocalAnalytics.current
    val values = remember(stats.hourly, hours) { weekHours(stats.hourly, hours) }
    val steps = remember(values) { heatSteps(values) }
    val pickedHour = picked?.key?.toIntOrNull()?.takeIf { it in 0..23 }
    val measurer = rememberTextMeasurer()
    val locale = LocalLocale.current.platformLocale
    val days = remember(locale) { DayOfWeek.entries.map { it.getDisplayName(DateStyle.SHORT, locale) } }
    val most = values.indices.maxByOrNull { values[it] }?.takeIf { values[it] > 0 }
    AnalyticsCard(Modifier.fillMaxWidth()) {
        CardHeader("When you watch", "Day of the week × hour of the day")
        if (most == null) {
            EmptyLine("Nothing watched in this range.", Modifier.padding(top = 12.dp))
            return@AnalyticsCard
        }
        val busiestDay = DayOfWeek.entries[most / 24].getDisplayName(DateStyle.FULL, locale)
        val axisStyle = AnalyticsText.axis
        val dayStyle = AnalyticsText.caption
        Canvas(
            Modifier
                .fillMaxWidth()
                .padding(top = 18.dp)
                // As tall as its cells make it, and they go by its width.
                .layout { measurable, constraints ->
                    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else (HeatLabels + 18.dp * 24).roundToPx()
                    val cells = heatCells(width.toFloat(), HeatLabels.toPx(), density)
                    val height = (cells.rows + HeatHourBand.toPx()).roundToInt()
                    val canvas = measurable.measure(Constraints.fixed(width, height))
                    layout(width, height) { canvas.place(0, 0) }
                }
                .semantics {
                    contentDescription = "When you watch, by day of the week and hour of the day: most on ${busiestDay}s around ${hourOfDayLabel(most % 24)}."
                }
                .pointerInput(pickedHour) {
                    detectTapGestures { at ->
                        val left = HeatLabels.toPx()
                        if (at.x < left) return@detectTapGestures
                        val hour = ((at.x - left) / ((size.width - left) / 24f)).toInt().coerceIn(0, 23)
                        onPick(if (hour == pickedHour) emptyList() else listOf(StatsFilter(Kind.Hour, hour.toString(), hourRange(hour))))
                    }
                },
        ) {
            val left = HeatLabels.toPx()
            val cells = heatCells(size.width, left, density)
            val gap = cells.gap
            val cellHeight = cells.height
            val cellWidth = cells.width
            val radius = CornerRadius(4.dp.toPx())
            for (d in 0..6) {
                val y = d * (cellHeight + gap)
                val label = measurer.measure(days[d], dayStyle)
                drawText(label, c.textMuted, Offset(0f, y + (cellHeight - label.size.height) / 2))
                for (h in 0..23) {
                    // Faded, not replaced: the "none" step is see-through, for the glass.
                    val shade = c.heat[steps[d * 24 + h]]
                    val fade = if (pickedHour != null && pickedHour != h) 0.35f else 1f
                    drawRoundRect(
                        shade.copy(alpha = shade.alpha * fade),
                        topLeft = Offset(left + h * (cellWidth + gap), y),
                        size = Size(cellWidth, cellHeight),
                        cornerRadius = radius,
                    )
                }
            }
            val labelTop = 7 * (cellHeight + gap) + 2.dp.toPx()
            HourMarks.forEachIndexed { i, mark ->
                drawText(measurer.measure(mark, axisStyle), c.textFaint, Offset(left + i * 3 * (cellWidth + gap), labelTop))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Less", style = AnalyticsText.caption, color = c.textFaint)
            c.heat.forEach { Swatch(it, size = 14.dp) }
            Text("More", style = AnalyticsText.caption, color = c.textFaint)
        }
    }
}

// --- The chart's stretch -------------------------------------------------------------------------

/**
 * The bars the watch time chart shows: the hours [from] to [to] (hour indexes, [to] not
 * included), whether that's up to now, and the watch time in them: in all, by the hour of the
 * day ([byHour]), and on the day with the most of it ([busiestDay], null for none).
 */
private data class TimeView(
    val from: Long,
    val to: Long,
    val toNow: Boolean,
    val watchedMs: Long,
    val byHour: List<Long>,
    val busiestDay: Long?,
    val busiestMs: Long,
)

/** What's in the bars from [bars]'s first hour to its second, the chart going up to [last] (the end of today). */
private fun viewOf(series: TimeSeries, bars: Pair<Long, Long>, last: Long): TimeView {
    val (from, to) = bars
    var ms = 0L
    val byHour = LongArray(24)
    var busiestDay: Long? = null
    var busiestMs = 0L
    // The days in view hold every hour in view: add up those. The busiest day goes by its
    // whole day, also when it's cut off at an edge (zoomed in to hours).
    var d = Math.floorDiv(from, 24L)
    while (d * 24 < to) {
        val wholeDay = series.value(Step.Day, d * 24)
        if (wholeDay > 0) {
            for (h in max(from, d * 24) until min(to, d * 24 + 24)) {
                val v = series.value(Step.Hour, h)
                ms += v
                byHour[Math.floorMod(h, 24L).toInt()] += v
            }
            if (wholeDay > busiestMs) {
                busiestMs = wholeDay
                busiestDay = d
            }
        }
        d++
    }
    return TimeView(from, to, toNow = to >= last, ms, byHour.asList(), busiestDay, busiestMs)
}

/** The hour index ([hourIndex]) of the hour [at] is in, here. */
private fun hourIndexAt(at: Long): Long =
    Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).let { hourIndex(it.toLocalDate().toEpochDay(), it.hour) }

private val monthDay = DateTimeFormatter.ofPattern("MMM d")
private val monthDayYear = DateTimeFormatter.ofPattern("MMM d, yyyy")

/**
 * The hours [from] to [to] (hour indexes, [to] not included; [toNow]: up to the end of today),
 * for a caption. Days: "Last 30 days" or "Today" when it's up to now, otherwise "Nov 1 – Nov
 * 20". Zoomed in to hours (about 3 days or less, not whole days), the hours too: "Nov 24,
 * 6:00–12:00", "Nov 23, 9:00 – Nov 24, 7:00". With the year when it isn't this one.
 */
internal fun rangeLabel(from: Long, to: Long, toNow: Boolean, today: Long): String {
    val thisYear = LocalDate.ofEpochDay(today).year
    fun date(d: Long): String {
        val date = LocalDate.ofEpochDay(d)
        return date.format(if (date.year == thisYear) monthDay else monthDayYear)
    }
    val first = Math.floorDiv(from, 24L)
    val last = Math.floorDiv(to - 1, 24L)
    val wholeDays = Math.floorMod(from, 24L) == 0L && Math.floorMod(to, 24L) == 0L
    // Hour bars go up to 3 days, and one cut off at each edge counts whole: up to 73 hours.
    if (to - from <= HOURS_UP_TO + 1 && !wholeDays) {
        val start = "${date(first)}, ${hourLabel(Math.floorMod(from, 24L).toInt())}"
        val endHour = Math.floorMod(to - 1, 24L).toInt() + 1 // the end of its last hour: up to 24:00
        return if (first == last) "$start–$endHour:00" else "$start – ${date(last)}, $endHour:00"
    }
    return when {
        toNow && first == today -> "Today"
        toNow -> "Last ${today - first + 1} days"
        first == last -> date(first)
        else -> "${date(first)} – ${date(last)}"
    }
}

private fun hourLabel(hour: Int) = "$hour:00"

internal fun hourRange(hour: Int) = "${hourLabel(hour)}–${hourLabel((hour + 1) % 24)}"
