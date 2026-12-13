package com.antenna.player

import org.junit.Assert.assertEquals
import org.junit.Test
import org.schabi.newpipe.extractor.stream.StreamSegment

/** A video's chapters, from what YouTube says about them, and which one a moment of it is in. */
class ChaptersTest {

    private fun segment(title: String?, startSeconds: Int, preview: String? = null) =
        StreamSegment(title, startSeconds).apply { previewUrl = preview }

    @Test
    fun `chapters come in order, one to a start, inside the video`() {
        val chapters = chaptersOf(
            listOf(
                segment("Outro", 600),
                segment(" Intro ", 0, "https://i.ytimg.com/a.jpg"),
                segment("Main part", 90, ""),
                segment("Main part again", 90),
                segment("After the end", 900),
            ),
            durationMs = 720_000,
        )
        assertEquals(
            listOf(
                Chapter(0, "Intro", "https://i.ytimg.com/a.jpg"),
                Chapter(90_000, "Main part", null),
                Chapter(600_000, "Outro", null),
            ),
            chapters,
        )
    }

    @Test
    fun `a video's length not known yet keeps them all, and one chapter is none`() {
        assertEquals(2, chaptersOf(listOf(segment("A", 0), segment("B", 5000)), durationMs = 0).size)
        assertEquals(emptyList<Chapter>(), chaptersOf(listOf(segment("Only", 0)), durationMs = 60_000))
        assertEquals(emptyList<Chapter>(), chaptersOf(emptyList(), durationMs = 60_000))
        // A title YouTube left out is empty, not a crash.
        assertEquals("", chaptersOf(listOf(segment(null, 0), segment("B", 10)), durationMs = 0)[0].title)
    }

    @Test
    fun `a moment is in the last chapter to start at or before it`() {
        val chapters = listOf(Chapter(0, "A", null), Chapter(90_000, "B", null), Chapter(600_000, "C", null))
        assertEquals(0, chapterAt(chapters, 0))
        assertEquals(0, chapterAt(chapters, 89_999))
        assertEquals(1, chapterAt(chapters, 90_000))
        assertEquals(1, chapterAt(chapters, 599_999))
        assertEquals(2, chapterAt(chapters, 10_000_000))
        assertEquals(-1, chapterAt(listOf(Chapter(5_000, "Late start", null), Chapter(9_000, "B", null)), 1_000))
        assertEquals(-1, chapterAt(emptyList(), 1_000))
    }
}
