package com.antenna.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the seek bar is cut between chapters. */
class ChapterTimeBarTest {

    @Test
    fun `a gap where each chapter starts, but the first`() {
        // A 100 s video on a bar from 10 to 110 px: a px a second.
        val gaps = chapterGaps(longArrayOf(0, 25_000, 50_000, 100_000), durationMs = 100_000, left = 10, right = 110, handleAtMs = 90_000, clear = 8f)
        assertEquals(listOf(35f, 60f), gaps) // none at the start, nor at the very end
    }

    @Test
    fun `no gap under the handle, which it would notch`() {
        val gaps = chapterGaps(longArrayOf(0, 25_000, 50_000), durationMs = 100_000, left = 10, right = 110, handleAtMs = 27_000, clear = 8f)
        assertEquals(listOf(60f), gaps)
        // A handle before the start or past the end is at that end.
        assertEquals(listOf(35f, 60f), chapterGaps(longArrayOf(0, 25_000, 50_000), 100_000, 10, 110, handleAtMs = -5, clear = 8f))
    }

    @Test
    fun `nothing while the length isn't known or there's no bar`() {
        assertEquals(emptyList<Float>(), chapterGaps(longArrayOf(0, 25_000), durationMs = 0, left = 10, right = 110, handleAtMs = 0, clear = 8f))
        assertEquals(emptyList<Float>(), chapterGaps(longArrayOf(0, 25_000), durationMs = 100_000, left = 10, right = 10, handleAtMs = 0, clear = 8f))
        assertEquals(emptyList<Float>(), chapterGaps(longArrayOf(), durationMs = 100_000, left = 10, right = 110, handleAtMs = 0, clear = 8f))
    }
}
