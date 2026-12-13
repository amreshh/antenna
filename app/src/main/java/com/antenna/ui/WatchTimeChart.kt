package com.antenna.ui

import android.os.SystemClock
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.antenna.data.formatWatchTime
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

// The Analytics tab's watch time chart: watch time over time, which pinching zooms in from
// weeks to days to the hours of a day, and dragging scrolls back through the history. Times
// are hour indexes (WatchStats.hourIndex: the epoch day × 24 + the hour), as doubles while
// zooming and scrolling.

/** How much time one bar is. */
internal enum class Step(val hours: Int) { Hour(1), Day(24), Week(7 * 24) }

/** The fewest hours the chart can show, zoomed all the way in. */
internal const val MIN_SPAN_HOURS = 12.0

/** The most it can show at once, zoomed all the way out (the rest is a drag away). */
internal const val MAX_SPAN_HOURS = 365 * 24.0

/** Bars are hours only when it shows this many hours or fewer (3 days): wider than that, days read better. */
internal const val HOURS_UP_TO = 72.0

/** Bars are at least this wide, gaps included: zoomed out further, they become days, then weeks. */
private val MinSlot = 5.dp

/**
 * The bars for [spanHours] across [widthPx] (at [minSlotPx]): hours when zoomed in to
 * [HOURS_UP_TO] or fewer and they're wide enough, then days while they're wide enough, then
 * weeks.
 */
internal fun stepFor(spanHours: Double, widthPx: Float, minSlotPx: Float): Step = when {
    spanHours <= HOURS_UP_TO && widthPx / spanHours >= minSlotPx -> Step.Hour
    widthPx * 24 / spanHours >= minSlotPx -> Step.Day
    else -> Step.Week
}

/** The epoch day of the Monday of [day]'s week. */
internal fun mondayOf(day: Long): Long = day - Math.floorMod(day - 4, 7L) // day 4 (5 Jan 1970) was a Monday

/** Where the bar that [hour] falls in starts, in [step]s. */
internal fun barStart(hour: Long, step: Step): Long = when (step) {
    Step.Hour -> hour
    Step.Day -> Math.floorDiv(hour, 24L) * 24
    Step.Week -> mondayOf(Math.floorDiv(hour, 24L)) * 24
}

/**
 * The step between the chart's gridlines for bars up to [maxMs]: the smallest round amount
 * that reaches above it in 4 steps or fewer.
 */
internal fun gridStep(maxMs: Long): Long {
    val minute = 60_000L
    val hour = 60 * minute
    val steps = listOf(1, 2, 5, 10, 15, 20, 30).map { it * minute } + listOf(1, 2, 3, 4, 6, 8, 12, 24).map { it * hour }
    fun fits(step: Long) = (maxMs + step - 1) / step <= 4
    return steps.firstOrNull(::fits) ?: generateSequence(steps.last()) { it * 2 }.first(::fits)
}

/**
 * Watch time by hour ([hourly], by hour index), and by day and by week (from Monday) added up
 * from it, for the bars at each [Step].
 */
@Stable
internal class TimeSeries(hourly: Map<Long, Long>) {
    private val byHour = hourly
    private val byDay = HashMap<Long, Long>()
    private val byWeek = HashMap<Long, Long>()

    init {
        hourly.forEach { (h, ms) ->
            val day = Math.floorDiv(h, 24L)
            byDay.merge(day, ms, Long::plus)
            byWeek.merge(mondayOf(day), ms, Long::plus)
        }
    }

    /** The first day with any watching, or null for none. */
    val firstDay: Long? = byDay.keys.minOrNull()

    /** Watch time in the bar starting at hour index [start]. */
    fun value(step: Step, start: Long): Long = when (step) {
        Step.Hour -> byHour[start]
        Step.Day -> byDay[Math.floorDiv(start, 24L)]
        Step.Week -> byWeek[Math.floorDiv(start, 24L)]
    } ?: 0L

    /** Watch time per day, by epoch day. */
    val days: Map<Long, Long> get() = byDay

    /** Watch time in the hours [from] to [to] (hour indexes, [to] not included): whole days at once. */
    fun total(from: Long, to: Long): Long {
        var sum = 0L
        var h = from
        while (h < to) {
            if (Math.floorMod(h, 24L) == 0L && h + 24 <= to) {
                sum += byDay[Math.floorDiv(h, 24L)] ?: 0L
                h += 24
            } else {
                sum += byHour[h] ?: 0L
                h++
            }
        }
        return sum
    }
}

/**
 * What the chart shows: from [start] for [span] hours, between [first] and [last] (the start of
 * the first day it can show, and the end of today). At first it shows all of that, or the last
 * year of it. Pinching zooms it, dragging moves it.
 */
@Stable
internal class TimeWindow(first: Double, last: Double) {
    var first by mutableDoubleStateOf(first)
        private set
    var last by mutableDoubleStateOf(max(last, first + MIN_SPAN_HOURS))
        private set
    var start by mutableDoubleStateOf(first)
        private set
    var span by mutableDoubleStateOf(MIN_SPAN_HOURS)
        private set
    val end: Double get() = start + span

    // How wide the chart's bars have to fit (px), and the narrowest a bar can be: for [step].
    private var plotWidthPx by mutableFloatStateOf(0f)
    private var minSlotPx by mutableFloatStateOf(1f)

    /** The animation running ([animateTo]) and a drag's fling ([flinging]), if any: whatever moves it next stops them. */
    private var animation: Job? = null
    private var fling: Job? = null

    init {
        showAll()
    }

    /** The most it can show at once: all of it, but no more than a year. */
    val maxSpan get() = min(MAX_SPAN_HOURS, last - first).coerceAtLeast(MIN_SPAN_HOURS)

    /** Whether it's zoomed out as far as it goes: it shows all of it, or a year when there's more. */
    val zoomedOut: Boolean get() = span >= maxSpan - 0.5

    /** Whether it shows the end of it, zoomed out as far as it goes: as it does at first. */
    val showsAll: Boolean get() = zoomedOut && end >= last - 0.5

    /** The chart's bars: hours, days or weeks, as wide as it is ([measured]); hours until then. */
    val step: Step get() = if (plotWidthPx > 0f) stepFor(span, plotWidthPx, minSlotPx) else Step.Hour

    /** The chart has been laid out: its bars are [plotWidthPx] across, each at least [minSlotPx]. */
    fun measured(plotWidthPx: Float, minSlotPx: Float) {
        this.minSlotPx = minSlotPx
        this.plotWidthPx = plotWidthPx
    }

    /**
     * It can show from [first] to [last]. If it showed all of it (or every bar of it, zoomed in
     * a hair), it shows all of that too (a new day, another range); else it stays where it is,
     * moved inside if it's outside.
     */
    fun setBounds(first: Double, last: Double) {
        val all = showsAll || showsEveryBar
        this.first = first
        this.last = max(last, first + MIN_SPAN_HOURS)
        if (all) showAll() else show(start, span)
    }

    /** Shows all of it, or its last year: as at first. */
    fun showAll() {
        stop()
        show(last - maxSpan, maxSpan)
    }

    /** Animates to show [span] hours from [start] (TalkBack's zoom actions, a tapped week, Show all). */
    suspend fun animateTo(start: Double, span: Double) {
        stop()
        val job = currentCoroutineContext()[Job]
        animation = job
        val fromStart = this.start
        val fromSpan = this.span
        try {
            animate(0f, 1f) { t, _ -> show(fromStart + (start - fromStart) * t, fromSpan + (span - fromSpan) * t) }
        } finally {
            if (animation === job) animation = null
        }
    }

    /** Stops the animation or the fling running, if any: the fingers move it, another range. */
    fun stop() {
        animation?.cancel()
        animation = null
        stopFling()
    }

    /** A drag's fling, [job], goes on moving it: [stop] ends it too, as does the next touch ([stopFling]). */
    fun flinging(job: Job) {
        stop()
        fling = job
    }

    /** Stops a fling: a touch catches it, as in a list. */
    fun stopFling() {
        fling?.cancel()
        fling = null
    }

    /** Shows [span] hours from [start], as far as the bounds allow. */
    fun show(start: Double, span: Double) {
        val s = span.coerceIn(MIN_SPAN_HOURS, maxSpan)
        this.span = s
        this.start = start.coerceIn(first, last - s)
    }

    /** Zooms in by [factor] (below 1: out), keeping the time at [focus] (0…1 across) where it is. */
    fun zoom(factor: Float, focus: Float) {
        val at = start + span * focus
        val s = (span / factor).coerceIn(MIN_SPAN_HOURS, maxSpan)
        show(at - s * focus, s)
    }

    /** Moves it by [hours] (later for more); false if it was already as far as it goes. */
    fun pan(hours: Double): Boolean {
        val before = start
        show(start + hours, span)
        return start != before
    }

    /**
     * The hours of the bars in view (hour indexes, the second not included): a bar cut off at
     * an edge counts whole, as its height shows all of it. Within [first] and [last].
     */
    fun bars(step: Step = this.step): Pair<Long, Long> {
        val from = barStart(floor(start + EDGE).toLong(), step)
        val to = barStart(ceil(end - EDGE).toLong() - 1, step) + step.hours
        return max(from, first.roundToLong()) to min(to, last.roundToLong())
    }

    /** Whether every bar is in view, some maybe cut off at the edges. */
    private val showsEveryBar: Boolean get() = bars().let { (from, to) -> from <= first.roundToLong() && to >= last.roundToLong() }

    /**
     * The hours it's zoomed in to, as whole bars ([bars]); null when it's zoomed out as far as
     * it goes, or every bar is in view: then it shows all of it, as far as the rest of the tab
     * goes.
     */
    fun zoomedTo(): Pair<Long, Long>? = if (zoomedOut || showsEveryBar) null else bars()

    companion object {
        /** Less than this past an hour is still that hour (rounding in the sums of a pinch). */
        private const val EDGE = 1e-6

        /**
         * Kept while the tab is away (and if Android closes the app meanwhile): exactly where it
         * was, how far zoomed, and how wide its bars had to fit, so it comes back with the same
         * bars, laid out or not yet.
         */
        val Saver = Saver<TimeWindow, List<Double>>(
            save = { listOf(it.first, it.last, it.start, it.span, it.plotWidthPx.toDouble(), it.minSlotPx.toDouble()) },
            restore = { s ->
                TimeWindow(s[0], s[1]).apply {
                    show(s[2], s[3])
                    measured(s[4].toFloat(), s[5].toFloat())
                }
            },
        )
    }
}

/**
 * A label along the bottom: [text] centred under the hour index [at] (a bar's middle), and
 * [sub] under it, for days when every day has one: the weekday over the day of the month.
 */
internal data class Tick(val at: Double, val text: String, val sub: String? = null)

private val dayFormat = DateTimeFormatter.ofPattern("MMM d")
private val weekdayFormat = DateTimeFormatter.ofPattern("EEE")
private val monthFormat = DateTimeFormatter.ofPattern("MMM")
private val yearFormat = DateTimeFormatter.ofPattern("yyyy")

/**
 * The labels under bars of [step] from [start] to [end] (hour indexes), at least [minGap] hours
 * apart: hours of the day ("6:00", with the date at midnight), days ("Mon" over "24" when every
 * day has one, else "Nov 24"), or the first of the months (with the year for January). Only
 * those whose spot is in view.
 */
internal fun ticks(step: Step, start: Double, end: Double, minGap: Double): List<Tick> =
    allTicks(step, start, end, minGap).filter { it.at in start..end }

private fun allTicks(step: Step, start: Double, end: Double, minGap: Double): List<Tick> {
    val from = floor(start).toLong()
    val to = end.toLong() + 1
    fun date(day: Long) = LocalDate.ofEpochDay(day)
    return when {
        step == Step.Hour -> {
            val every = listOf(1, 2, 3, 6, 12, 24).firstOrNull { it >= minGap } ?: 24
            (from..to).filter { Math.floorMod(it, every.toLong()) == 0L }.map { h ->
                val hourOfDay = Math.floorMod(h, 24L).toInt()
                val text = if (hourOfDay == 0) date(Math.floorDiv(h, 24L)).format(dayFormat) else "$hourOfDay:00"
                Tick(h + 0.5, text)
            }
        }
        step == Step.Day && minGap <= 14 * 24 -> {
            val every = listOf(1, 2, 7, 14).first { it * 24 >= minGap }
            (Math.floorDiv(from, 24L)..Math.floorDiv(to, 24L))
                .filter { d ->
                    when (every) {
                        7 -> mondayOf(d) == d
                        14 -> mondayOf(d) == d && Math.floorMod(Math.floorDiv(d - 4, 7L), 2L) == 0L
                        else -> Math.floorMod(d, every.toLong()) == 0L
                    }
                }
                .map { d ->
                    if (every == 1) Tick(d * 24 + 12.0, date(d).format(weekdayFormat), date(d).dayOfMonth.toString())
                    else Tick(d * 24 + 12.0, date(d).format(dayFormat))
                }
        }
        else -> {
            // The first of every month, or of every few, at least minGap apart.
            val every = listOf(1, 2, 3, 6, 12).firstOrNull { it * 30 * 24 >= minGap } ?: 12
            var month = date(Math.floorDiv(from, 24L)).withDayOfMonth(1)
            val last = date(Math.floorDiv(to, 24L))
            val out = ArrayList<Tick>()
            while (!month.isAfter(last)) {
                if ((month.monthValue - 1) % every == 0) {
                    val text = if (month.monthValue == 1) month.format(yearFormat) else month.format(monthFormat)
                    out += Tick(month.toEpochDay() * 24.0 + 12, text)
                }
                month = month.plusMonths(1)
            }
            out
        }
    }
}

/** What the chart has picked: a day (epoch day) and an hour of the day, either, both or neither. */
internal data class TimePick(val day: Long?, val hour: Int?) {
    val any get() = day != null || hour != null

    /** Whether the bar of [step] starting at hour index [start] is one of what's picked. */
    fun includes(step: Step, start: Long): Boolean {
        val d = Math.floorDiv(start, 24L)
        return when (step) {
            Step.Hour -> (day == null || d == day) && (hour == null || Math.floorMod(start, 24L).toInt() == hour)
            Step.Day -> day == null || d == day
            Step.Week -> day == null || day in d until d + 7
        }
    }
}

/**
 * The chart: bars of watch time in [series] for what [window] shows, a day or an hour each, or a
 * week when zoomed far out. The busiest bar in view stands out, with its time over it; while
 * something's [picked], what's picked stands out instead. Gridlines at round amounts, labelled
 * on the left, and a dashed line at the average bar, counting up to [nowHour] (the end of this
 * hour, an hour index), not the hours still to come. Pinch to zoom, drag sideways to scroll
 * (with a fling), tap a bar: [onTap] gets its [Step] and where it starts. Holding a bar shows
 * its date and time, and sliding along then shows the others'. Dragging up or down scrolls the
 * page, as usual. TalkBack can zoom and scroll with the chart's actions.
 */
@Composable
internal fun WatchTimeChart(
    series: TimeSeries,
    window: TimeWindow,
    picked: TimePick,
    nowHour: Long,
    onTap: (Step, Long) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
) {
    val c = LocalAnalytics.current
    val axisStyle = AnalyticsText.axis
    val valueStyle = numberStyle(12.sp)
    val tipTitle = AnalyticsText.caption.copy(fontWeight = FontWeight.SemiBold)
    val tipText = AnalyticsText.caption
    val measurer = rememberTextMeasurer(cacheSize = 96)
    val scope = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Float>()
    val tap by rememberUpdatedState(onTap)
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    /** The bar held down, for its date and time: its step, and where it starts. */
    var held by remember { mutableStateOf<Pair<Step, Long>?>(null) }

    Canvas(
        modifier
            .fillMaxWidth()
            // Shorter in a short window (a phone held sideways), to fit on the screen with the numbers over it.
            .height(heightForWindow(ChartHeight, least = 180.dp, share = 0.5f))
            // The window works out the bars from this too, for the rest of the tab.
            .onSizeChanged { with(density) { window.measured((it.width - AxisWidth.toPx()).coerceAtLeast(1f), MinSlot.toPx()) } }
            .semantics {
                contentDescription = description
                customActions = listOf(
                    CustomAccessibilityAction("Zoom in") { scope.launch { window.animateTo(window.start + window.span / 4, window.span / 2) }; true },
                    CustomAccessibilityAction("Zoom out") { scope.launch { window.animateTo(window.start - window.span / 2, window.span * 2) }; true },
                    CustomAccessibilityAction("Earlier") { scope.launch { window.animateTo(window.start - window.span / 2, window.span) }; true },
                    CustomAccessibilityAction("Later") { scope.launch { window.animateTo(window.start + window.span / 2, window.span) }; true },
                )
            }
            .pointerInput(window) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    window.stopFling()
                    val gutter = AxisWidth.toPx()
                    val width = (size.width - gutter).coerceAtLeast(1f)
                    val slop = viewConfiguration.touchSlop
                    val holdAt = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
                    val velocity = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                    fun barAt(x: Float): Pair<Step, Long> {
                        val step = stepFor(window.span, width, MinSlot.toPx())
                        val at = window.start + ((x - gutter) / width).coerceIn(0f, 1f) * window.span
                        return step to barStart(floor(at).toLong(), step)
                    }
                    var panning = false
                    var zooming = false
                    var holding = false
                    try {
                        while (true) {
                            val event = if (panning || zooming || holding) {
                                awaitPointerEvent()
                            } else {
                                withTimeoutOrNull((holdAt - SystemClock.uptimeMillis()).coerceAtLeast(1L)) { awaitPointerEvent() }
                            }
                            if (event == null) {
                                // Held still: the bar's date and time, while the finger stays down.
                                holding = true
                                window.stop()
                                held = barAt(down.position.x)
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                continue
                            }
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (holding) {
                                // Sliding along shows the bars it passes; the page stays put.
                                event.changes.forEach { it.consume() }
                                held = barAt(pressed.first().position.x)
                                continue
                            }
                            if (pressed.size > 1) {
                                if (!zooming) window.stop() // the fingers take over from an animation
                                zooming = true
                                val focus = ((event.calculateCentroid(useCurrent = true).x - gutter) / width).coerceIn(0f, 1f)
                                window.zoom(event.calculateZoom(), focus)
                                window.pan(-event.calculatePan().x / width * window.span)
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            val change = pressed.first()
                            if (zooming) { // a finger still down after pinching: nothing more
                                change.consume()
                                continue
                            }
                            if (!panning) {
                                val moved = change.position - down.position
                                if (abs(moved.x) > slop && abs(moved.x) > abs(moved.y)) {
                                    panning = true
                                    window.stop()
                                } else if (abs(moved.y) > slop) {
                                    return@awaitEachGesture // up or down: the page scrolls, and an animation goes on
                                }
                            }
                            if (panning) {
                                window.pan(-(change.position.x - change.previousPosition.x) / width * window.span)
                                velocity.addPosition(change.uptimeMillis, change.position)
                                change.consume()
                            }
                        }
                    } finally {
                        held = null
                    }
                    when {
                        holding -> Unit // shown while held: no tap
                        panning -> {
                            val perPx = window.span / width
                            window.flinging(
                                scope.launch {
                                    var last = 0f
                                    AnimationState(0f, velocity.calculateVelocity().x).animateDecay(decay) {
                                        val moved = window.pan(-(value - last) * perPx)
                                        last = value
                                        if (!moved) cancelAnimation()
                                    }
                                },
                            )
                        }
                        !zooming -> {
                            window.stop()
                            val (step, start) = barAt(down.position.x)
                            tap(step, start)
                        }
                    }
                }
            },
    ) {
        val labelBand = LabelBand.toPx()
        val top = TopBand.toPx()
        val plotLeft = AxisWidth.toPx()
        val plotWidth = size.width - plotLeft
        val plotBottom = size.height - labelBand
        val plotHeight = plotBottom - top
        val step = stepFor(window.span, plotWidth, MinSlot.toPx())
        val pxPerHour = plotWidth / window.span.toFloat()
        val slot = pxPerHour * step.hours
        // About a sixth of each slot between bars; never more than the handoff's 36 dp wide.
        val gap = (slot / 6).coerceIn(min(1.dp.toPx(), slot / 3), 10.dp.toPx())
        val barWidth = (slot - gap).coerceIn(1f, MaxBarWidth.toPx())
        fun x(hour: Double) = plotLeft + ((hour - window.start) * pxPerHour).toFloat()

        // The bars in view (and the ones cut off at the edges), and the tallest of them.
        val bars = ArrayList<Long>()
        var b = barStart(floor(window.start).toLong(), step)
        while (b < window.end) {
            bars += b
            b = barStart(b + step.hours, step) // weeks: always the next Monday
        }
        val values = bars.map { series.value(step, it) }
        val most = values.maxOrNull() ?: 0L
        val busiest = if (most > 0) values.indexOf(most) else -1
        val gridStep = gridStep(most.coerceAtLeast(1))
        val scale = max(1L, (most + gridStep - 1) / gridStep) * gridStep
        fun y(ms: Long) = plotBottom - plotHeight * ms.toFloat() / scale
        fun gutterLabel(text: String, centreY: Float) {
            val label = measurer.measure(text, axisStyle)
            drawText(label, c.textFaint, Offset(plotLeft - label.size.width - 8.dp.toPx(), centreY - label.size.height / 2))
        }

        // The average bar, from the first hour anything could have been watched to now.
        val firstHour = max(window.first.roundToLong(), (series.firstDay ?: Long.MAX_VALUE / 48) * 24)
        val from = max(bars.firstOrNull() ?: 0L, firstHour)
        val to = min(bars.lastOrNull()?.let { barStart(it + step.hours, step) } ?: 0L, min(window.last.roundToLong(), nowHour))
        val average = if (to - from >= step.hours) series.total(from, to) * step.hours / (to - from) else 0L
        val avgLabel = if (average > 0) measurer.measure("avg ${compactTime(average)}", axisStyle) else null
        val avgAt = avgLabel?.let { Offset(size.width - it.size.width - 4.dp.toPx(), y(average) - it.size.height - 2.dp.toPx()) }

        // The time over the busiest bar, or over the one bar picked.
        val pickedBars = if (picked.any) bars.indices.filter { picked.includes(step, bars[it]) && values[it] > 0 } else emptyList()
        val labelled = if (picked.any) pickedBars.singleOrNull() else busiest.takeIf { it >= 0 }
        val valueLabel = labelled?.let { measurer.measure(compactTime(values[it]), valueStyle) }
        val valueAt = labelled?.let { i ->
            val text = valueLabel!!
            val centre = x(bars[i].toDouble()) + slot / 2
            Offset(
                (centre - text.size.width / 2).coerceIn(plotLeft, size.width - text.size.width),
                (y(values[i]) - text.size.height - 6.dp.toPx()).coerceAtLeast(0f),
            )
        }

        // The gridlines, the bars and the average's line stop short of those two labels, so
        // they don't run through them: the card is see-through, so nothing can be painted
        // over them behind a label.
        val room = 4.dp.toPx()
        val labels = Path().apply {
            if (avgLabel != null && avgAt != null) addRect(Rect(avgAt.x - room, avgAt.y, avgAt.x + avgLabel.size.width + room, avgAt.y + avgLabel.size.height))
            if (valueLabel != null && valueAt != null) addRect(Rect(valueAt.x - room, valueAt.y, valueAt.x + valueLabel.size.width + room, valueAt.y + valueLabel.size.height))
        }
        clipPath(labels, ClipOp.Difference) {
            // Gridlines at every step below the top of the scale (at it too, if there's no other),
            // labelled in the gutter, and 0 at the baseline.
            var g = gridStep
            while (g < scale || g == gridStep) {
                drawLine(c.border, Offset(plotLeft, y(g)), Offset(size.width, y(g)), strokeWidth = 1.dp.toPx())
                gutterLabel(formatScale(g), y(g))
                g += gridStep
            }
            gutterLabel("0", plotBottom)

            // The bars, on the baseline: the busiest (or what's picked) in full, the rest fainter.
            clipRect(plotLeft, 0f, size.width, size.height) {
                bars.forEachIndexed { i, start ->
                    val value = values[i]
                    if (value <= 0) return@forEachIndexed
                    val h = (plotHeight * value / scale).coerceAtLeast(2.dp.toPx())
                    val alpha = when {
                        picked.any -> if (picked.includes(step, start)) 1f else 0.3f
                        i == busiest -> 1f
                        else -> 0.55f
                    }
                    val left = x(start.toDouble()) + (slot - barWidth) / 2
                    drawPath(barPath(left, plotBottom - h, barWidth, h, 6.dp.toPx(), 2.dp.toPx()), c.accent.copy(alpha = alpha))
                }
            }
            drawLine(c.axis, Offset(plotLeft, plotBottom), Offset(size.width, plotBottom), strokeWidth = 1.dp.toPx())

            if (average > 0) {
                val ay = y(average)
                drawLine(
                    c.textSecondary.copy(alpha = 0.55f),
                    Offset(plotLeft, ay),
                    Offset(size.width, ay),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                )
            }
        }
        if (avgLabel != null && avgAt != null) drawText(avgLabel, c.textSecondary, avgAt)
        if (valueLabel != null && valueAt != null) drawText(valueLabel, c.text, valueAt)

        // The labels along the bottom, as many as fit, never cut off at the edges: a day's
        // weekday over its day of the month when every day has one.
        val minGap = LabelGap.toPx() / pxPerHour
        ticks(step, window.start, window.end, minGap.toDouble()).forEach { tick ->
            val text = measurer.measure(tick.text, axisStyle)
            val left = x(tick.at) - text.size.width / 2
            if (left < plotLeft || left + text.size.width > size.width) return@forEach
            val labelTop = plotBottom + 6.dp.toPx()
            drawText(text, c.textFaint, Offset(left, labelTop))
            tick.sub?.let { sub ->
                val second = measurer.measure(sub, axisStyle)
                drawText(second, c.textMuted, Offset(x(tick.at) - second.size.width / 2, labelTop + text.size.height))
            }
        }

        // The bar held down: its date and time over it.
        held?.let { (heldStep, start) ->
            val value = series.value(heldStep, start)
            val first = measurer.measure(barTitle(heldStep, start), tipTitle)
            val second = measurer.measure(if (value > 0) formatWatchTime(value) else "Nothing watched", tipText)
            val pad = 8.dp.toPx()
            val w = max(first.size.width, second.size.width) + 2 * pad
            val h = first.size.height + second.size.height + 2 * pad
            val centre = x(start.toDouble()) + heldStep.hours * pxPerHour / 2
            val barTop = if (value > 0) y(value) else plotBottom
            val bx = (centre - w / 2).coerceIn(0f, max(0f, size.width - w))
            val by = (barTop - h - 8.dp.toPx()).coerceAtLeast(0f)
            drawRoundRect(c.text, Offset(bx, by), Size(w, h), CornerRadius(8.dp.toPx()))
            drawText(first, c.onText, Offset(bx + pad, by + pad))
            drawText(second, c.onText, Offset(bx + pad, by + pad + first.size.height))
        }
    }
}

private val tipDay = DateTimeFormatter.ofPattern("EEE, MMM d")

/** What a bar is, over its time when held: "Fri, Nov 27", "Fri, Nov 27, 21:00–22:00", "Week of Nov 23". */
private fun barTitle(step: Step, start: Long): String {
    val day = LocalDate.ofEpochDay(Math.floorDiv(start, 24L))
    return when (step) {
        Step.Hour -> {
            val hour = Math.floorMod(start, 24L).toInt()
            "${day.format(tipDay)}, $hour:00–${(hour + 1) % 24}:00"
        }
        Step.Day -> day.format(tipDay)
        Step.Week -> "Week of ${day.format(dayFormat)}"
    }
}

/** "2 h", "30 min", "0": a gridline's amount. */
private fun formatScale(ms: Long): String {
    val minutes = ms / 60_000
    return when {
        ms <= 0 -> "0"
        minutes < 60 -> "$minutes min"
        minutes % 60 == 0L -> "${minutes / 60} h"
        else -> "${minutes / 60} h ${minutes % 60}"
    }
}

/** The plot (200 dp), the room above it for the busiest bar's time, below it for the dates (two lines), and on its left for the scale. */
private val TopBand = 20.dp
private val LabelBand = 34.dp
private val ChartHeight = 200.dp + TopBand + LabelBand
private val AxisWidth = 48.dp

/** The widest a bar gets, a few days zoomed in. */
private val MaxBarWidth = 36.dp

/** Labels along the bottom are at least this far apart (centre to centre). */
private val LabelGap = 36.dp
