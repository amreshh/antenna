package com.antenna.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The Analytics tab's charts, all simple shapes: rings, a donut, bars split into parts, a
// waffle, a treemap and a heatmap. What they need worked out (where tiles go, which step of
// a ramp a cell is) is in plain functions at the end, for the tests.

/**
 * A ring: [fraction] of it in [color], from 12 o'clock clockwise with round ends, on [track];
 * [content] in the middle. [size] across, unless it's given another size ([ChartBeside]): the
 * [stroke] keeps its share of it.
 */
@Composable
internal fun Ring(
    fraction: Float,
    color: Color,
    size: Dp,
    stroke: Dp,
    modifier: Modifier = Modifier,
    track: Color = LocalAnalytics.current.track,
    content: @Composable BoxScope.() -> Unit = {},
) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = stroke.toPx() * this.size.minDimension / size.toPx()
            val topLeft = Offset(w / 2, w / 2)
            val arc = Size(this.size.width - w, this.size.height - w)
            drawArc(track, 0f, 360f, useCenter = false, topLeft = topLeft, size = arc, style = Stroke(w))
            val f = fraction.coerceIn(0f, 1f)
            if (f > 0f) drawArc(color, -90f, 360f * f, useCenter = false, topLeft = topLeft, size = arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        content()
    }
}

/**
 * A donut of [parts] (value, colour), from 12 o'clock clockwise, with [gap] between them;
 * [content] in the middle. [size] across, unless it's given another size ([ChartBeside]): the
 * [stroke] keeps its share of it.
 */
@Composable
internal fun Donut(
    parts: List<Pair<Long, Color>>,
    size: Dp,
    stroke: Dp,
    modifier: Modifier = Modifier,
    gap: Dp = 3.dp,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val track = LocalAnalytics.current.track
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = stroke.toPx() * this.size.minDimension / size.toPx()
            val topLeft = Offset(w / 2, w / 2)
            val arc = Size(this.size.width - w, this.size.height - w)
            val shown = parts.filter { it.first > 0 }
            val total = shown.sumOf { it.first }.toFloat()
            if (total <= 0f) {
                drawArc(track, 0f, 360f, useCenter = false, topLeft = topLeft, size = arc, style = Stroke(w))
                return@Canvas
            }
            // The gap as an angle on the middle of the stroke; none for a single part.
            val gapDegrees = if (shown.size == 1) 0f else (gap.toPx() / (arc.width / 2) * 180f / PI.toFloat())
            var start = -90f
            shown.forEach { (value, color) ->
                val sweep = 360f * value / total
                val drawn = sweep - gapDegrees
                if (drawn > 0f) drawArc(color, start + gapDegrees / 2, drawn, useCenter = false, topLeft = topLeft, size = arc, style = Stroke(w))
                start += sweep
            }
        }
        content()
    }
}

/** The parts of a whole in one bar, each as wide as its share, a hairline of the card between them; the track when empty. */
@Composable
internal fun SegmentBar(parts: List<Pair<Long, Color>>, height: Dp, radius: Dp, description: String, modifier: Modifier = Modifier) {
    val shown = parts.filter { it.first > 0 }
    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(radius))
            .semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (shown.isEmpty()) Box(Modifier.fillMaxSize().background(LocalAnalytics.current.track))
        shown.forEach { (value, color) -> Box(Modifier.weight(value.toFloat()).fillMaxHeight().background(color)) }
    }
}

/** A bar's shape: rounded [top] corners, and slightly rounded [bottom] ones where it sits on the baseline. */
internal fun DrawScope.barPath(left: Float, top: Float, width: Float, height: Float, topRadius: Float, bottomRadius: Float): Path {
    val t = CornerRadius(min(topRadius, width / 2))
    val b = CornerRadius(minOf(bottomRadius, width / 2, height / 2))
    return Path().apply {
        addRoundRect(RoundRect(left, top, left + width, top + height, topLeftCornerRadius = t, topRightCornerRadius = t, bottomRightCornerRadius = b, bottomLeftCornerRadius = b))
    }
}

/**
 * A waffle: [cells] squares (each the index of its colour in [colors]), [rows] high, filling
 * column by column from the left.
 */
@Composable
internal fun Waffle(cells: IntArray, colors: List<Color>, description: String, modifier: Modifier = Modifier, rows: Int = WAFFLE_ROWS) {
    Canvas(
        modifier
            .fillMaxWidth()
            .height(WaffleCell * rows + WaffleGap * (rows - 1))
            .semantics { contentDescription = description },
    ) {
        val cell = WaffleCell.toPx()
        val step = cell + WaffleGap.toPx()
        val radius = CornerRadius(3.dp.toPx())
        cells.forEachIndexed { k, kind ->
            val x = (k / rows) * step
            if (x + cell > size.width) return@Canvas
            drawRoundRect(colors[kind], topLeft = Offset(x, (k % rows) * step), size = Size(cell, cell), cornerRadius = radius)
        }
    }
}

internal const val WAFFLE_ROWS = 10
internal val WaffleCell = 13.dp
internal val WaffleGap = 4.dp

// --- Worked out for the charts -------------------------------------------------------------

/** How many videos a waffle's square stands for, so [total] fit in [capacity] squares: 1 while they fit. */
internal fun waffleUnit(total: Int, capacity: Int): Int =
    if (capacity <= 0 || total <= capacity) 1 else (total + capacity - 1) / capacity

/**
 * A waffle's squares, [unit] videos each, in order: each is the kind ([counts]' index) of the
 * video in its middle, so every kind gets about its share.
 */
internal fun waffleCells(counts: List<Int>, unit: Int): IntArray {
    val total = counts.sum()
    val n = (total + unit - 1) / unit
    var kind = 0
    var upTo = counts.firstOrNull() ?: 0
    return IntArray(n) { k ->
        val video = min(k * unit + unit / 2, total - 1)
        while (video >= upTo && kind < counts.lastIndex) upTo += counts[++kind]
        kind
    }
}

/** A tile of a treemap, in the units of the space it fills. */
internal data class TileRect(val x: Float, val y: Float, val width: Float, val height: Float)

/**
 * A squarified treemap (Bruls, Huizing and van Wijk): [values], largest first, as rectangles
 * filling [width] × [height], each with an area in proportion to its value, as square as can
 * be. Rows of tiles go along the shorter side of what's left.
 */
internal fun squarify(values: List<Double>, width: Float, height: Float): List<TileRect> {
    val total = values.sum()
    if (values.isEmpty() || total <= 0.0) return values.map { TileRect(0f, 0f, 0f, 0f) }
    val scale = width.toDouble() * height / total
    val areas = values.map { it * scale }
    val out = ArrayList<TileRect>(values.size)
    var x = 0.0
    var y = 0.0
    var w = width.toDouble()
    var h = height.toDouble()
    var i = 0
    while (i < areas.size) {
        val side = min(w, h)
        val row = arrayListOf(areas[i])
        var j = i + 1
        while (j < areas.size && worstRatio(row + areas[j], side) <= worstRatio(row, side)) row += areas[j++]
        val sum = row.sum()
        if (w >= h) {
            // A column on the left, the tiles down it.
            val columnWidth = if (h > 0) sum / h else 0.0
            var top = y
            row.forEach { a ->
                val th = if (columnWidth > 0) a / columnWidth else 0.0
                out += TileRect(x.toFloat(), top.toFloat(), columnWidth.toFloat(), th.toFloat())
                top += th
            }
            x += columnWidth
            w -= columnWidth
        } else {
            // A row along the top, the tiles across it.
            val rowHeight = if (w > 0) sum / w else 0.0
            var left = x
            row.forEach { a ->
                val tw = if (rowHeight > 0) a / rowHeight else 0.0
                out += TileRect(left.toFloat(), y.toFloat(), tw.toFloat(), rowHeight.toFloat())
                left += tw
            }
            y += rowHeight
            h -= rowHeight
        }
        i = j
    }
    return out
}

/** The worst (largest) ratio of long side to short among [row]'s tiles laid along [side]. */
private fun worstRatio(row: List<Double>, side: Double): Double {
    val sum = row.sum()
    if (sum <= 0.0 || side <= 0.0) return Double.MAX_VALUE
    val most = row.max()
    val least = row.min()
    if (least <= 0.0) return Double.MAX_VALUE
    val s2 = side * side
    return max(s2 * most / (sum * sum), (sum * sum) / (s2 * least))
}

/**
 * How a tile's squares go, one for each of a number of channels, in rows from the top left:
 * [size] across, [columns] to a row, the first [squares] of the channels, and after them a
 * chip [chipCells] squares wide saying how many more there are ([hidden]; none when all fit).
 */
internal data class SquaresGrid(val size: Float, val columns: Int, val squares: Int, val chipCells: Int, val hidden: Int)

/**
 * The squares for [count] channels in [width] × [height], [gap] apart: the biggest, up to
 * [largest], at which they all fit. When they don't fit even at [smallest] (or there are more
 * than [most], so that squares never get tiny), the last of the room goes to a chip saying how many
 * more there are, as wide as [chipWidth] says it is for that many, at the end of the last row.
 * Null when not even one of the smallest fits.
 */
internal fun squaresGrid(
    count: Int,
    width: Float,
    height: Float,
    smallest: Float,
    largest: Float,
    gap: Float,
    most: Int,
    chipWidth: (hidden: Int) -> Float,
): SquaresGrid? {
    fun columnsAt(s: Float) = ((width + gap) / (s + gap) + 1e-4f).toInt()
    fun rowsAt(s: Float) = ((height + gap) / (s + gap) + 1e-4f).toInt()
    if (count <= 0 || columnsAt(smallest) < 1 || rowsAt(smallest) < 1) return null
    val wanted = min(count, most)
    // For each number of columns, the biggest square that fits that many rows of them.
    var best = 0f
    for (columns in 1..columnsAt(smallest)) {
        val rows = (wanted + columns - 1) / columns
        val s = min(min((width + gap) / columns - gap, (height + gap) / rows - gap), largest)
        if (s > best) best = s
    }
    if (best >= smallest && count <= most) return SquaresGrid(best, columnsAt(best), count, 0, 0)
    // Not all of them: the room there is, or room for [most], and the chip at the end.
    val size = if (best >= smallest) best else smallest
    val columns = columnsAt(size)
    var cells = min(columns * rowsAt(size), most)
    var chip = 1
    repeat(8) {
        val needs = ceil((chipWidth(count - (cells - chip)) + gap) / (size + gap)).toInt().coerceIn(1, columns)
        // The chip on one row: when the last row is too short for it, at the end of the one above.
        val last = cells - (cells - 1) / columns * columns
        if (needs > last && cells > columns) {
            cells -= last
        } else if (needs == chip) {
            val squares = (cells - chip).coerceAtLeast(0)
            return SquaresGrid(size, columns, squares, chip, count - squares)
        }
        chip = needs
    }
    val squares = (cells - chip).coerceAtLeast(0)
    return SquaresGrid(size, columns, squares, chip, count - squares)
}

/**
 * How brightly each of [watched] is shaded, 0 (the least) to 3 (the most): how many of the
 * quartiles (the 25th, 50th and 75th percentiles of them all) it's above. So the four shades
 * follow each person's own spread of watch time, however much it is. All the same: the second
 * brightest.
 */
internal fun shadeLevels(watched: List<Long>): IntArray {
    if (watched.isEmpty()) return IntArray(0)
    val sorted = watched.sorted()
    if (sorted.first() == sorted.last()) return IntArray(watched.size) { 2 }
    val cuts = listOf(0.25, 0.5, 0.75).map { q -> sorted[((sorted.size - 1) * q).roundToInt()] }
    return IntArray(watched.size) { i -> cuts.count { watched[i] > it } }
}

/** Watch time by weekday (Monday first) and hour of the day: 7 × 24, from [hourly] (by hour index) in [hours] (null: all). */
internal fun weekHours(hourly: Map<Long, Long>, hours: LongRange?): LongArray {
    val out = LongArray(7 * 24)
    hourly.forEach { (h, ms) ->
        if (hours != null && h !in hours) return@forEach
        val weekday = Math.floorMod(Math.floorDiv(h, 24L) - 4, 7L).toInt() // day 4 (5 Jan 1970) was a Monday
        out[weekday * 24 + Math.floorMod(h, 24L).toInt()] += ms
    }
    return out
}

/**
 * Each cell's step on a heatmap's 5-step ramp: 0 for none, then 1 to 4 by where it ranks among
 * the cells with any (quarters, the most always 4; equal values the same step).
 */
internal fun heatSteps(values: LongArray): IntArray {
    val ranked = values.filter { it > 0 }.sorted()
    if (ranked.isEmpty()) return IntArray(values.size)
    val last = ranked.size - 1
    return IntArray(values.size) { i ->
        val v = values[i]
        if (v <= 0) return@IntArray 0
        if (last == 0) return@IntArray 4
        // How many cells with any have less: the most (and any equal to it) are always the top step.
        val below = ranked.indexOfFirst { it >= v }
        if (v == ranked[last]) 4 else 1 + min(3, below * 4 / last)
    }
}

/** "night owl", "early bird"…: when you usually watch, in a word or two, for [hour] (0–23). */
internal fun usualTimeWord(hour: Int): String = when (hour) {
    in 4..8 -> "early bird"
    in 9..11 -> "mornings"
    in 12..16 -> "afternoons"
    in 17..20 -> "evenings"
    else -> "night owl"
}

/** "1 am", "noon", "11 pm": an hour of the day, with no doubt about which half. */
internal fun hourOfDayLabel(hour: Int): String = when (hour) {
    0 -> "midnight"
    12 -> "noon"
    in 1..11 -> "$hour am"
    else -> "${hour - 12} pm"
}
