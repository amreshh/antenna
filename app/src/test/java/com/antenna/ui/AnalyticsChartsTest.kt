package com.antenna.ui

import com.antenna.data.hourIndex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

/** What the Analytics tab's charts work out: where a treemap's tiles go, a waffle's squares, the heatmap, and the words and numbers on them. */
class AnalyticsChartsTest {

    private val day = LocalDate.of(2026, 11, 24).toEpochDay() // a Tuesday

    @Test
    fun `a treemap fills its space, each tile as big as its value, none overlapping, none too thin`() {
        // The example from the paper: 6 × 4, so each tile's area is its value.
        val values = listOf(6.0, 6.0, 4.0, 3.0, 2.0, 2.0, 1.0)
        val tiles = squarify(values, 6f, 4f)
        assertEquals(values.size, tiles.size)
        tiles.forEachIndexed { i, t ->
            assertEquals(values[i], (t.width * t.height).toDouble(), 1e-4)
            assertTrue(t.x >= -1e-4f && t.y >= -1e-4f && t.x + t.width <= 6f + 1e-4f && t.y + t.height <= 4f + 1e-4f)
            assertTrue("tile $i is ${t.width} × ${t.height}", max(t.width, t.height) / min(t.width, t.height) <= 3f)
        }
        for (i in tiles.indices) for (j in i + 1 until tiles.size) {
            val a = tiles[i]
            val b = tiles[j]
            val overlapX = min(a.x + a.width, b.x + b.width) - max(a.x, b.x)
            val overlapY = min(a.y + a.height, b.y + b.height) - max(a.y, b.y)
            assertTrue("tiles $i and $j overlap", overlapX <= 1e-3f || overlapY <= 1e-3f)
        }
        // The largest first: the two sixes side by side down the left.
        assertEquals(TileRect(0f, 0f, 3f, 2f), tiles[0])
        assertEquals(TileRect(0f, 2f, 3f, 2f), tiles[1])
    }

    @Test
    fun `a treemap of one fills it all, and of nothing has no room`() {
        assertEquals(listOf(TileRect(0f, 0f, 300f, 200f)), squarify(listOf(5.0), 300f, 200f))
        assertEquals(listOf(TileRect(0f, 0f, 0f, 0f)), squarify(listOf(0.0), 300f, 200f))
        assertEquals(emptyList<TileRect>(), squarify(emptyList(), 300f, 200f))
    }

    @Test
    fun `a waffle's square is a video while they fit, else as many as it takes`() {
        assertEquals(1, waffleUnit(230, 500))
        assertEquals(1, waffleUnit(400, 400))
        assertEquals(2, waffleUnit(401, 400))
        assertEquals(3, waffleUnit(1200, 400))
        assertEquals(1, waffleUnit(50, 0)) // not measured yet
    }

    @Test
    fun `a waffle's squares go in order, each kind about its share`() {
        assertArrayEquals(intArrayOf(0, 0, 0, 1, 3, 3), waffleCells(listOf(3, 1, 0, 2), unit = 1))
        assertArrayEquals(intArrayOf(0, 1, 3), waffleCells(listOf(3, 1, 0, 2), unit = 2))
        assertArrayEquals(intArrayOf(), waffleCells(listOf(0, 0, 0, 0), unit = 1))
        val big = waffleCells(listOf(600, 100, 200, 300), unit = 3)
        assertEquals(400, big.size)
        assertEquals(200, big.count { it == 0 })
        assertEquals(100, big.count { it == 3 })
    }

    @Test
    fun `the heatmap adds up watch time by weekday, Monday first, and hour, in the stretch asked for`() {
        val hourly = mapOf(
            hourIndex(day, 9) to 10L, // Tuesday
            hourIndex(day + 7, 9) to 5L, // the next Tuesday
            hourIndex(day - 2, 23) to 7L, // Sunday
            hourIndex(day - 1, 0) to 3L, // Monday
        )
        val all = weekHours(hourly, null)
        assertEquals(15L, all[1 * 24 + 9])
        assertEquals(7L, all[6 * 24 + 23])
        assertEquals(3L, all[0])
        assertEquals(25L, all.sum())
        val firstWeek = weekHours(hourly, hourIndex(day - 2, 0) until hourIndex(day + 1, 0))
        assertEquals(10L, firstWeek[1 * 24 + 9])
        assertEquals(20L, firstWeek.sum())
    }

    @Test
    fun `heat steps go by rank among the hours with any, the most always the top`() {
        assertArrayEquals(intArrayOf(0, 3, 3, 4, 1, 1, 2), heatSteps(longArrayOf(0, 5, 5, 10, 1, 2, 3)))
        assertArrayEquals(intArrayOf(0, 4, 0), heatSteps(longArrayOf(0, 8, 0)))
        assertArrayEquals(intArrayOf(4, 4), heatSteps(longArrayOf(3, 3)))
        assertArrayEquals(intArrayOf(0, 0), heatSteps(longArrayOf(0, 0)))
    }

    @Test
    fun `when you usually watch, in words`() {
        assertEquals("night owl", usualTimeWord(23))
        assertEquals("night owl", usualTimeWord(2))
        assertEquals("early bird", usualTimeWord(6))
        assertEquals("mornings", usualTimeWord(10))
        assertEquals("afternoons", usualTimeWord(13))
        assertEquals("evenings", usualTimeWord(19))
        assertEquals("midnight", hourOfDayLabel(0))
        assertEquals("noon", hourOfDayLabel(12))
        assertEquals("9 am", hourOfDayLabel(9))
        assertEquals("11 pm", hourOfDayLabel(23))
    }

    @Test
    fun `amounts split into numbers and units, for the units to be smaller`() {
        assertEquals(listOf("52" to "h", "6" to "min"), unitParts("52 h 6 min"))
        assertEquals(listOf("3" to "min", "40" to "s"), unitParts("3 min 40 s"))
        assertEquals(listOf("< 1" to "min"), unitParts("< 1 min"))
        assertEquals(listOf("12" to "h"), durationParts(12 * 3_600_000L))
    }

    @Test
    fun `short watch times, shares, and initials`() {
        assertEquals("6 h 26", compactTime((6 * 60 + 26) * 60_000L))
        assertEquals("45 min", compactTime(45 * 60_000L))
        assertEquals("2 h", compactTime(2 * 3_600_000L))
        assertEquals("33%", percent(1, 3))
        assertEquals("67%", percent(2, 3))
        assertEquals("0%", percent(0, 0))
        assertEquals("ST", initialsOf("Secular Talk"))
        assertEquals("K", initialsOf("Kai"))
        assertEquals("TD", initialsOf("the-daily show"))
        assertEquals("M", initialsOf("🎵 Music"))
        assertEquals("?", initialsOf(""))
    }

    // The others' tile in Top channels: a square for each channel. In dp: squares 12 to 28
    // across, 4 apart, at most 150; the chip says how many more ("+N"), 7 dp a digit and 12 of room.
    private fun grid(count: Int, width: Float, height: Float) =
        squaresGrid(count, width, height, smallest = 12f, largest = 28f, gap = 4f, most = 150) { hidden -> 12f + 7f * hidden.toString().length }

    @Test
    fun `a few channels get the biggest squares`() {
        val g = grid(8, 300f, 100f)!!
        assertEquals(28f, g.size)
        assertEquals(8, g.squares)
        assertEquals(0, g.chipCells)
        assertEquals(0, g.hidden)
    }

    @Test
    fun `more channels get smaller squares, as big as still fit them all`() {
        val g = grid(81, 300f, 100f)!!
        assertEquals(81, g.squares)
        assertEquals(0, g.chipCells)
        assertTrue("${g.size} is too small", g.size >= 12f)
        val rows = (81 + g.columns - 1) / g.columns
        assertTrue(g.columns * (g.size + 4f) - 4f <= 300f + 1e-3f)
        assertTrue(rows * (g.size + 4f) - 4f <= 100f + 1e-3f)
        // One size up and they wouldn't fit.
        val bigger = g.size + 0.5f
        val columns = ((300f + 4f) / (bigger + 4f)).toInt()
        val fitRows = ((100f + 4f) / (bigger + 4f)).toInt()
        assertTrue(columns * fitRows < 81)
    }

    @Test
    fun `too many for the smallest squares end in a chip saying how many more`() {
        // 19 columns and 3 rows of the smallest: 57 cells, the chip in the last ones.
        val g = grid(200, 300f, 50f)!!
        assertEquals(12f, g.size)
        assertEquals(19, g.columns)
        assertEquals(57, g.squares + g.chipCells)
        // "+146": 12 + 21 = 33 wide, so three squares and the gaps between.
        assertEquals(3, g.chipCells)
        assertEquals(54, g.squares)
        assertEquals(146, g.hidden)
    }

    @Test
    fun `squares never get tiny, past 150 the last is a chip even with room to spare`() {
        val g = grid(400, 1000f, 600f)!!
        assertTrue(g.size > 12f)
        assertEquals(150, g.squares + g.chipCells)
        assertEquals(400 - g.squares, g.hidden)
    }

    @Test
    fun `the chip stays on one row, at the end of the row above when the last is too short`() {
        // 150 cells in rows of 37 leave 2 in the last row, too few for a chip 3 squares wide.
        val g = squaresGrid(400, 37 * 32f - 4f, 5 * 32f - 4f, smallest = 12f, largest = 28f, gap = 4f, most = 150) { 70f }!!
        assertEquals(28f, g.size)
        assertEquals(37, g.columns)
        assertEquals(3, g.chipCells)
        assertEquals(148, g.squares + g.chipCells)
        assertEquals(g.squares / g.columns, (g.squares + g.chipCells - 1) / g.columns)
        assertEquals(400 - g.squares, g.hidden)
    }

    @Test
    fun `no squares where not one of the smallest fits`() {
        assertEquals(null, grid(10, 300f, 10f))
        assertEquals(null, grid(10, 8f, 300f))
        assertEquals(null, grid(0, 300f, 300f))
    }

    @Test
    fun `squares are shaded by quarters of the watch time, brighter for more`() {
        val watched = (1L..100L).map { it * 60_000 }
        val levels = shadeLevels(watched)
        assertEquals(0, levels.first())
        assertEquals(3, levels.last())
        // Never darker for more watch time, and about a quarter in each shade.
        for (i in 1 until levels.size) assertTrue(levels[i] >= levels[i - 1])
        (0..3).forEach { level -> assertEquals(25.0, levels.count { it == level }.toDouble(), 2.0) }
        // The same however long: the shades follow the spread, not the minutes.
        assertArrayEquals(levels, shadeLevels(watched.map { it * 10 }))
        // All the same: one shade, the second brightest.
        assertArrayEquals(intArrayOf(2, 2, 2), shadeLevels(listOf(5L, 5L, 5L)))
        assertEquals(0, shadeLevels(emptyList()).size)
    }
}
