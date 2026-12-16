package com.antenna.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.antenna.data.Analytics
import com.antenna.data.OpenSource
import com.antenna.data.StatsFilter
import com.antenna.data.StatsFilter.Kind
import com.antenna.data.WatchStats
import com.antenna.data.formatWatchTime
import com.antenna.sponsorblock.SponsorCategory
import java.time.Instant
import java.time.ZoneId

// The Analytics tab's Discovery: how you find videos (where you opened them from), and what
// SponsorBlock skipped in them.

/** Discovery's cards. [none] says why the cards from the history have nothing to show, or is null. */
internal fun LazyListScope.discovery(n: Analytics, wide: Boolean, none: String?, pick: (StatsFilter) -> Unit) {
    if (none != null) {
        item(key = "noneHere") { NoteCard(none) }
        return
    }
    item(key = "source") { SourceCard(n.forCard(Kind.Source), n.logSince, wide, n.picked(Kind.Source), pick) }
    item(key = "skipped") {
        SkippedCard(n.forCard(Kind.Skipped), n.picked(Kind.Skipped), narrowed = n.hours != null || n.filters.any { it.kind != Kind.Skipped }, wide, pick)
    }
}

// --- Where you open videos ---------------------------------------------------------------------

/**
 * Where you opened videos from, by watch time: their shares in one bar, then a table of each
 * (videos, watch time, and watch time a video), a row a pick. Recorded from when the app
 * started keeping it ([since]).
 */
@Composable
private fun SourceCard(stats: WatchStats, since: Long?, wide: Boolean, picked: StatsFilter?, onPick: (StatsFilter) -> Unit) {
    val c = LocalAnalytics.current
    val selected = picked?.key
    val tracked = since?.let { "tracked since ${Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(shortDate)}" }
    val caption = when {
        stats.withSource == 0 -> tracked?.replaceFirstChar { it.uppercase() } ?: "Recorded from now on"
        else -> listOfNotNull("Share of watch time", "${stats.withSource} of ${videoCount(stats.videos)}${tracked?.let { " $it" }.orEmpty()}").joinToString(" · ")
    }
    AnalyticsCard(Modifier.fillMaxWidth(), hero = true) {
        CardHeader("Where you open videos", caption)
        if (stats.bySource.isEmpty()) {
            EmptyLine(
                // Recorded already, just not for these (watched before it was, say).
                if (tracked != null) "Not recorded for these videos: it's $tracked."
                else "Where you open each video from (For you, Subscriptions, Up next, search…) is recorded from now on.",
                Modifier.padding(top = 12.dp),
            )
            return@AnalyticsCard
        }
        val total = stats.bySource.sumOf { it.watchedMs }
        fun color(i: Int) = c.categorical.getOrElse(i) { c.other }
        fun shade(i: Int) = color(i).copy(alpha = if (selected == null || selected == stats.bySource[i].source.name) 1f else 0.3f)
        // The sixth and on are all grey: one part of the bar.
        val parts = stats.bySource.take(5).indices.map { stats.bySource[it].watchedMs to shade(it) } +
            listOfNotNull((stats.bySource.drop(5).sumOf { it.watchedMs } to c.other).takeIf { it.first > 0 })
        SegmentBar(
            parts,
            height = 40.dp,
            radius = 10.dp,
            description = "Watch time by where you opened videos: " + stats.bySource.joinToString(", ") { "${it.source.label()} ${percent(it.watchedMs, total)}" },
            modifier = Modifier.padding(top = 20.dp, bottom = 12.dp),
        )
        // The table: its heading, then a row for each.
        TableRow(Modifier.padding(bottom = 8.dp), wide, chevron = false) {
            listOf("Source", "Videos", "Watch time", "Avg per video").forEachIndexed { i, h ->
                if (i == 3 && !wide) return@forEachIndexed
                Text(
                    h,
                    style = AnalyticsText.caption,
                    color = c.textFaint,
                    textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.weight(if (i == 0) 2f else 1f),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        stats.bySource.forEachIndexed { i, s ->
            val label = s.source.label()
            val alpha = if (selected != null && selected != s.source.name) 0.4f else 1f
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
            TableRow(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClickLabel = "Show the numbers of the videos opened from $label") {
                        onPick(StatsFilter(Kind.Source, s.source.name, label))
                    }
                    .heightIn(min = 44.dp)
                    .padding(vertical = 6.dp),
                wide,
                chevron = true,
            ) {
                Row(Modifier.weight(2f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Swatch(color(i).copy(alpha = alpha))
                    Text(label, style = AnalyticsText.body, color = c.text.copy(alpha = alpha), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Cell(s.videos.toString(), c.textSecondary.copy(alpha = alpha))
                Cell(if (wide) formatWatchTime(s.watchedMs) else compactTime(s.watchedMs), c.text.copy(alpha = alpha), bold = true)
                if (wide) Cell(perVideo(s.watchedMs, s.videos), c.textSecondary.copy(alpha = alpha))
            }
        }
    }
}

/** A row of the table: its cells ([content], two parts of the width for the first, one for the others), and room for a ›. */
@Composable
private fun TableRow(modifier: Modifier, wide: Boolean, chevron: Boolean, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 8.dp)) {
        content()
        if (chevron) Chevron() else Spacer(Modifier.width(22.dp))
    }
}

/** A number in the table, on the right of its column. */
@Composable
private fun RowScope.Cell(text: String, color: Color, bold: Boolean = false) = Text(
    text,
    style = numberStyle(14.sp, if (bold) FontWeight.SemiBold else FontWeight.Medium),
    color = color,
    textAlign = TextAlign.End,
    maxLines = 1,
    modifier = Modifier.weight(1f),
)

/** Watch time a video, to the minute ("< 1 min" for less). */
private fun perVideo(ms: Long, videos: Int): String {
    val each = if (videos <= 0) 0 else ms / videos
    return formatWatchTime(if (each < 60_000) each else (each + 30_000) / 60_000 * 60_000)
}

internal fun OpenSource.label(): String = when (this) {
    OpenSource.ForYou -> "For you"
    OpenSource.Subscriptions -> "Subscriptions"
    OpenSource.WatchLater -> "Watch later"
    OpenSource.History -> "History"
    OpenSource.Search -> "Search"
    OpenSource.Channel -> "Channel pages"
    OpenSource.Playlist -> "Playlists"
    OpenSource.UpNext -> "Up next"
    OpenSource.Link -> "Links"
}

// --- Skipped with SponsorBlock -----------------------------------------------------------------

/**
 * The kinds of segment in the order they're always shown, each with its colour: the first five
 * get the five colours, the rest are grey.
 */
private val SkipOrder = listOf(
    SponsorCategory.SPONSOR,
    SponsorCategory.INTERACTION,
    SponsorCategory.SELF_PROMO,
    SponsorCategory.INTRO,
    SponsorCategory.OUTRO,
).map { it.key }

private fun skipSlot(category: String): Int = SkipOrder.indexOf(category).let { if (it >= 0) it else SkipOrder.size + SponsorCategory.entries.indexOfFirst { e -> e.key == category }.coerceAtLeast(0) }

/**
 * What SponsorBlock skipped: the time it saved, big, and the skips in all; beside it, the
 * kinds of segment (sponsors, self promotion…) in a bar and a list, each a pick. YouTube's own
 * ads are never loaded, so these are the only ones there are to count.
 */
@Composable
private fun SkippedCard(stats: WatchStats, picked: StatsFilter?, narrowed: Boolean, wide: Boolean, onPick: (StatsFilter) -> Unit) {
    val c = LocalAnalytics.current
    val selected = picked?.key
    AnalyticsCard(Modifier.fillMaxWidth()) {
        if (stats.skips.isEmpty()) {
            CardHeader("Skipped with SponsorBlock", null)
            EmptyLine(
                if (narrowed) "Nothing was skipped in these videos."
                else "Nothing skipped yet. The sponsors and other segments SponsorBlock skips in the videos you watch show up here.",
                Modifier.padding(top = 12.dp),
            )
            return@AnalyticsCard
        }
        val skips = stats.skips.sortedBy { skipSlot(it.category) }
        fun color(category: String) = c.categorical.getOrElse(skipSlot(category)) { c.other }
        fun dim(category: String) = selected != null && selected != category
        val saved = @Composable { m: Modifier ->
            Column(m) {
                Text(
                    "Skipped with SponsorBlock",
                    style = AnalyticsText.body.copy(fontWeight = FontWeight.Medium),
                    color = c.textMuted,
                    modifier = Modifier.semantics { heading() },
                )
                UnitText(formatSkipped(stats.skippedMs), if (wide) 52.sp else 44.sp, 22.sp, Modifier.padding(top = 4.dp), tracking = (-0.02).em, suffix = "saved")
                val segments = stats.skippedSegments
                Text(
                    "$segments skip${if (segments == 1) "" else "s"} across ${videoCount(stats.videosWithSkips)}",
                    style = AnalyticsText.small,
                    color = c.textFaint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        val kinds = @Composable { m: Modifier ->
            Column(m) {
                SegmentBar(
                    // Grey for the rest, as one part.
                    skips.filter { skipSlot(it.category) < SkipOrder.size }.map { it.skippedMs to color(it.category).copy(alpha = if (dim(it.category)) 0.3f else 1f) } +
                        listOfNotNull((skips.filter { skipSlot(it.category) >= SkipOrder.size }.sumOf { it.skippedMs } to c.other).takeIf { it.first > 0 }),
                    height = 16.dp,
                    radius = 8.dp,
                    description = "Skipped: " + skips.joinToString(", ") { "${SponsorCategory.shortLabelFor(it.category)} ${formatSkipped(it.skippedMs)}" },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                skips.forEach { s ->
                    val name = SponsorCategory.shortLabelFor(s.category)
                    val alpha = if (dim(s.category)) 0.4f else 1f
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClickLabel = "Show the numbers of the videos with $name skipped") {
                                onPick(StatsFilter(Kind.Skipped, s.category, name))
                            }
                            .heightIn(min = 40.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Swatch(color(s.category).copy(alpha = alpha))
                        Text(
                            buildAnnotatedString {
                                append(name)
                                withStyle(SpanStyle(color = c.textFaint.copy(alpha = alpha))) { append(" · ${videoCount(s.videos)}") }
                            },
                            style = AnalyticsText.small,
                            color = c.textSecondary.copy(alpha = alpha),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(formatSkipped(s.skippedMs), style = numberStyle(13.sp), color = c.text.copy(alpha = alpha), maxLines = 1)
                        Chevron()
                    }
                }
            }
        }
        if (wide) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                saved(Modifier.weight(1f))
                kinds(Modifier.weight(1.4f))
            }
        } else {
            saved(Modifier)
            kinds(Modifier.padding(top = 20.dp))
        }
    }
}

/** "3 min 40 s" under 10 minutes (so the bars and the numbers agree), else "12 min", "1 h 5 min". */
private fun formatSkipped(ms: Long): String {
    val seconds = (ms + 500) / 1000
    return when {
        seconds < 60 -> "$seconds s"
        seconds < 600 -> if (seconds % 60 == 0L) "${seconds / 60} min" else "${seconds / 60} min ${seconds % 60} s"
        else -> formatWatchTime(ms)
    }
}
