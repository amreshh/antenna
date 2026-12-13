package com.antenna.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How the Analytics tab fits its cards to the room it has, whatever the device and however it's
 * held: pairs of cards side by side or one over the other, a chart beside its legend or over it,
 * tiles to a row, and the heatmap's cells.
 */
class AnalyticsLayoutTest {

    @Test
    fun `two cards go side by side only when each gets its least width`() {
        // A phone held sideways (866 wide): two of 425.
        assertEquals(425, pairSplit(866, 16, 1f to 1f, 400))
        // A tablet held upright (752): 368 each is too narrow, so one over the other.
        assertNull(pairSplit(752, 16, 1f to 1f, 400))
        // A phone held upright.
        assertNull(pairSplit(379, 16, 1f to 1f, 400))
        // Weighted 1.6 to 1: the narrower one decides.
        assertEquals(523, pairSplit(866, 16, 1.6f to 1f, 300))
        assertNull(pairSplit(752, 16, 1.6f to 1f, 300))
        assertNull(pairSplit(0, 16, 1f to 1f, 0))
    }

    @Test
    fun `a chart goes beside its legend when it can be at least its smallest there`() {
        // Room to spare: the chart at its biggest.
        assertEquals(160, chartBesideSize(width = 560, needs = 245, gap = 20, minChart = 112, maxChart = 160))
        // Less room: as big as fits.
        assertEquals(112, chartBesideSize(width = 377, needs = 245, gap = 20, minChart = 112, maxChart = 160))
        // Too little (a phone held upright, long category names): over the legend instead.
        assertNull(chartBesideSize(width = 339, needs = 245, gap = 20, minChart = 112, maxChart = 160))
    }

    @Test
    fun `a grid takes the most columns that fit, else its last choice`() {
        assertEquals(4, gridColumns(width = 866, needs = 150, gap = 16, choices = listOf(4, 2)))
        assertEquals(2, gridColumns(width = 379, needs = 150, gap = 16, choices = listOf(4, 2)))
        // Not even two fit: still the last choice.
        assertEquals(2, gridColumns(width = 200, needs = 150, gap = 16, choices = listOf(4, 2)))
        // A legend's longest name decides: two across need 2 × 180 + 16.
        assertEquals(1, gridColumns(width = 339, needs = 180, gap = 16, choices = listOf(2, 1)))
        assertEquals(2, gridColumns(width = 376, needs = 180, gap = 16, choices = listOf(2, 1)))
    }

    @Test
    fun `channels' tiles go two to five across, as many as fit`() {
        assertEquals(2, tileColumns(339f, 140f, 12f)) // a phone held upright
        assertEquals(4, tileColumns(704f, 140f, 12f)) // a tablet held upright
        assertEquals(5, tileColumns(818f, 140f, 12f)) // a phone held sideways
        assertEquals(5, tileColumns(1184f, 140f, 12f)) // a tablet held sideways: no more than five
        assertEquals(2, tileColumns(200f, 140f, 12f)) // never fewer than two
    }

    @Test
    fun `the heatmap's cells are about square on a phone, and no taller than 18 dp`() {
        val dp = 2.625f // a phone's 420 dpi
        // Upright: 339 dp across, 40 of it day names.
        val phone = heatCells(339 * dp, 40 * dp, dp)
        assertEquals(2 * dp, phone.gap, 0.01f)
        assertEquals(24 * phone.width + 23 * phone.gap, (339 - 40) * dp, 0.5f)
        assertEquals(14 * dp, phone.height, 0.01f) // the day names' room, more than the width
        assertTrue(phone.height / phone.width < 1.5f)
        // A tablet: wide cells, 18 dp tall, 3 apart.
        val tablet = heatCells(1184 * dp, 40 * dp, dp)
        assertEquals(3 * dp, tablet.gap, 0.01f)
        assertEquals(18 * dp, tablet.height, 0.01f)
        assertEquals(7 * tablet.height + 6 * tablet.gap, tablet.rows, 0.01f)
        // In between, as tall as wide.
        val mid = heatCells(450 * dp, 40 * dp, dp)
        assertEquals(mid.width, mid.height, 0.01f)
    }
}
