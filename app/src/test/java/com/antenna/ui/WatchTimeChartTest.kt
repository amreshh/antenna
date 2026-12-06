package com.antenna.ui

import androidx.compose.runtime.saveable.SaverScope
import com.antenna.data.hourIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** The Analytics tab's zoomable watch time chart: its bars, scale, labels, and zooming and scrolling. */
class WatchTimeChartTest {

    private val day = LocalDate.of(2026, 11, 24).toEpochDay() // a Tuesday

    @Test
    fun `bars are hours while they're wide enough, then days, then weeks`() {
        // 600 px wide, bars at least 5 px.
        assertEquals(Step.Hour, stepFor(spanHours = 24.0, widthPx = 600f, minSlotPx = 5f)) // 25 px an hour
        assertEquals(Step.Hour, stepFor(spanHours = 72.0, widthPx = 600f, minSlotPx = 5f)) // 3 days, 8 px an hour
        assertEquals(Step.Day, stepFor(spanHours = 73.0, widthPx = 6000f, minSlotPx = 5f)) // over 3 days: days, however wide
        assertEquals(Step.Day, stepFor(spanHours = 48.0, widthPx = 200f, minSlotPx = 5f)) // hours too narrow
        assertEquals(Step.Day, stepFor(spanHours = 30 * 24.0, widthPx = 600f, minSlotPx = 5f))
        assertEquals(Step.Week, stepFor(spanHours = 365 * 24.0, widthPx = 600f, minSlotPx = 5f))
    }

    @Test
    fun `weeks start on Monday, and bars at the start of their hour, day or week`() {
        assertEquals(DayOfWeek.MONDAY, LocalDate.ofEpochDay(mondayOf(day)).dayOfWeek)
        assertEquals(day - 1, mondayOf(day))
        assertEquals(day - 1, mondayOf(day - 1)) // a Monday is its own week's start
        val at = hourIndex(day, 15)
        assertEquals(at, barStart(at, Step.Hour))
        assertEquals(day * 24, barStart(at, Step.Day))
        assertEquals((day - 1) * 24, barStart(at, Step.Week))
    }

    @Test
    fun `gridlines are a round amount apart, at most 4 of them to reach over the tallest bar`() {
        val minute = 60_000L
        val hour = 60 * minute
        assertEquals(minute, gridStep(30_000))
        assertEquals(5 * minute, gridStep(12 * minute)) // 5, 10, 15
        assertEquals(15 * minute, gridStep(45 * minute))
        assertEquals(2 * hour, gridStep(6 * hour + 26 * minute)) // 2, 4, 6, 8 h: the handoff's chart
        assertEquals(hour, gridStep(4 * hour)) // exactly 4 steps
        assertEquals(48 * hour, gridStep(150 * hour)) // past the list: doubled
    }

    @Test
    fun `the total of a stretch adds whole days at once and the hours at its ends`() {
        val series = TimeSeries(
            mapOf(
                hourIndex(day - 1, 23) to 1L,
                hourIndex(day, 0) to 10L,
                hourIndex(day, 12) to 20L,
                hourIndex(day + 1, 2) to 300L,
                hourIndex(day + 1, 5) to 4000L,
            ),
        )
        assertEquals(30L, series.total(day * 24, (day + 1) * 24))
        assertEquals(331L, series.total(hourIndex(day - 1, 23), hourIndex(day + 1, 3)))
        assertEquals(4330L, series.total(day * 24, (day + 2) * 24))
        assertEquals(0L, series.total(hourIndex(day, 13), hourIndex(day, 13)))
    }

    @Test
    fun `days, and weeks, add up their hours`() {
        val series = TimeSeries(
            mapOf(
                hourIndex(day, 9) to 10L,
                hourIndex(day, 21) to 20L,
                hourIndex(day - 1, 21) to 5L, // Monday: the same week
                hourIndex(day - 2, 21) to 7L, // Sunday: the week before
            ),
        )
        assertEquals(20L, series.value(Step.Hour, hourIndex(day, 21)))
        assertEquals(0L, series.value(Step.Hour, hourIndex(day, 22)))
        assertEquals(30L, series.value(Step.Day, day * 24))
        assertEquals(35L, series.value(Step.Week, mondayOf(day) * 24))
        assertEquals(7L, series.value(Step.Week, mondayOf(day - 2) * 24))
        assertEquals(day - 2, series.firstDay)
    }

    @Test
    fun `labels are hours of the day with the date at midnight, days, or months, in view`() {
        val hours = ticks(Step.Hour, start = hourIndex(day, 0).toDouble(), end = hourIndex(day + 1, 0).toDouble(), minGap = 5.0)
        assertEquals(listOf("Nov 24", "6:00", "12:00", "18:00"), hours.map { it.text })
        assertEquals(hourIndex(day, 6) + 0.5, hours[1].at, 1e-9) // under the middle of its bar

        val days = ticks(Step.Day, start = day * 24.0, end = (day + 3) * 24.0, minGap = 24.0)
        assertEquals(listOf("Tue", "Wed", "Thu"), days.map { it.text }) // every day: its weekday, over its day of the month
        assertEquals(listOf("24", "25", "26"), days.map { it.sub })

        // Too narrow for every day: Mondays.
        val mondays = ticks(Step.Day, start = day * 24.0, end = (day + 14) * 24.0, minGap = 3 * 24.0)
        assertEquals(listOf("Nov 30", "Dec 7"), mondays.map { it.text })
        assertEquals(listOf(null, null), mondays.map { it.sub })

        // Far out: the first of the months, the year in January.
        val months = ticks(Step.Week, start = day * 24.0, end = (day + 70) * 24.0, minGap = 20 * 24.0)
        assertEquals(listOf("Dec", "2027", "Feb"), months.map { it.text })
    }

    @Test
    fun `zooming keeps the time under the fingers, within the bounds`() {
        val w = TimeWindow(first = 0.0, last = 2000.0)
        w.show(1000.0, 100.0)
        w.zoom(2f, focus = 0.5f) // around 1050
        assertEquals(50.0, w.span, 1e-9)
        assertEquals(1025.0, w.start, 1e-9)
        w.zoom(100f, focus = 0f)
        assertEquals(MIN_SPAN_HOURS, w.span, 1e-9) // no further in
        w.zoom(0.001f, focus = 0.5f)
        assertEquals(2000.0, w.span, 1e-9) // no further out than the history
        assertEquals(0.0, w.start, 1e-9)
    }

    @Test
    fun `scrolling stops at the first day and at today`() {
        val w = TimeWindow(first = 0.0, last = 2000.0)
        w.show(1000.0, 100.0)
        assertTrue(w.pan(500.0))
        assertEquals(1500.0, w.start, 1e-9)
        w.pan(10_000.0)
        assertEquals(1900.0, w.start, 1e-9) // ends at today
        assertFalse(w.pan(1.0)) // already there
        w.pan(-10_000.0)
        assertEquals(0.0, w.start, 1e-9)
    }

    @Test
    fun `at first it shows all of it, and goes on doing so on a new day or with another range, but not once zoomed in`() {
        val last = (day + 1) * 24.0
        val w = TimeWindow(first = last - 30 * 24.0, last = last)
        assertTrue(w.showsAll)
        assertEquals(30 * 24.0, w.span, 1e-9)
        assertNull(w.zoomedTo())
        w.setBounds(first = last - 30 * 24.0, last = last + 24.0) // the next day
        assertTrue(w.showsAll)
        assertEquals(31 * 24.0, w.span, 1e-9)
        assertNull(w.zoomedTo()) // not zoomed in to the 30 days before it
        w.show(last - 72.0, 48.0)
        w.setBounds(first = last - 30 * 24.0, last = last + 48.0)
        assertEquals(last - 72.0, w.start, 1e-9) // zoomed in: it stays
        assertEquals(48.0, w.span, 1e-9)
        assertFalse(w.showsAll)
    }

    @Test
    fun `with more than a year, it shows the last year, and zoomed out all the way that's all of it, moved back or not`() {
        val last = (day + 1) * 24.0
        val w = TimeWindow(first = last - 400 * 24.0, last = last)
        assertEquals(MAX_SPAN_HOURS, w.span, 1e-9)
        assertTrue(w.showsAll)
        w.pan(-240.0)
        assertFalse(w.showsAll) // Show all takes it back
        assertNull(w.zoomedTo()) // but the rest of the tab goes on showing all of it
        w.zoom(2f, focus = 0.5f)
        assertNotNull(w.zoomedTo())
    }

    @Test
    fun `zoomed in, the bars in view count whole, cut off at an edge or not, within the bounds`() {
        val w = TimeWindow(first = (day - 30) * 24.0, last = (day + 1) * 24.0)
        w.measured(plotWidthPx = 1000f, minSlotPx = 10f)
        // 4 days from 3:24: day bars, so all of the first and the last day.
        w.show((day - 5) * 24.0 + 3.4, 96.0)
        assertEquals(Step.Day, w.step)
        assertEquals((day - 5) * 24 to day * 24, w.zoomedTo())
        // A day from 6:30: hour bars.
        w.show((day - 2) * 24.0 + 6.5, 24.0)
        assertEquals(Step.Hour, w.step)
        assertEquals(((day - 2) * 24 + 6) to ((day - 1) * 24 + 7), w.zoomedTo())

        // Week bars: from a Monday to a Monday, but not before the first day.
        val year = TimeWindow(first = (day - 300) * 24.0, last = (day + 1) * 24.0)
        year.measured(plotWidthPx = 1000f, minSlotPx = 10f)
        year.show((day - 200) * 24.0 + 5, 150 * 24.0)
        assertEquals(Step.Week, year.step)
        assertEquals(mondayOf(day - 200) * 24 to (mondayOf(day - 50) + 7) * 24, year.zoomedTo())
        year.show((day - 300) * 24.0, 150 * 24.0)
        assertEquals((day - 300) * 24, year.zoomedTo()!!.first)
    }

    @Test
    fun `kept while the tab is away and brought back, it shows exactly what it did, with the same bars`() {
        val w = TimeWindow(first = (day - 30) * 24.0, last = (day + 1) * 24.0)
        w.measured(plotWidthPx = 1000f, minSlotPx = 10f)
        w.show((day - 4) * 24.0 + 5.5, 71.6) // hour bars: just under the 3 days where they become days
        val saved = with(TimeWindow.Saver) { object : SaverScope { override fun canBeSaved(value: Any) = true }.save(w) }!!
        val back = TimeWindow.Saver.restore(saved)!!
        assertEquals(w.start, back.start, 1e-9)
        assertEquals(w.span, back.span, 1e-9)
        assertEquals(Step.Hour, back.step)
        assertEquals(w.zoomedTo(), back.zoomedTo())
    }

    @Test
    fun `zoomed in a hair, with every bar still in view, it shows all of it, and follows a new day`() {
        val first = (day - 59) * 24.0
        val last = (day + 1) * 24.0
        val w = TimeWindow(first, last)
        w.measured(plotWidthPx = 1000f, minSlotPx = 10f)
        w.show(first + 5, last - first - 10) // day bars, all 60 in view
        assertNull(w.zoomedTo())
        w.setBounds(first, last + 24)
        assertTrue(w.showsAll)
        assertNull(w.zoomedTo()) // not zoomed in to the days before the new one
    }

    @Test
    fun `what's picked, a day, an hour of every day, or an hour of a day`() {
        val nine = hourIndex(day, 9)
        assertTrue(TimePick(day = day, hour = null).includes(Step.Hour, nine))
        assertFalse(TimePick(day = day, hour = null).includes(Step.Hour, hourIndex(day + 1, 9)))
        assertTrue(TimePick(day = null, hour = 9).includes(Step.Hour, hourIndex(day + 5, 9)))
        assertFalse(TimePick(day = day, hour = 9).includes(Step.Hour, hourIndex(day, 10)))
        assertTrue(TimePick(day = day, hour = 9).includes(Step.Day, day * 24))
        assertTrue(TimePick(day = day, hour = null).includes(Step.Week, mondayOf(day) * 24))
        assertFalse(TimePick(day = day, hour = null).includes(Step.Week, (mondayOf(day) + 7) * 24))
    }
}
