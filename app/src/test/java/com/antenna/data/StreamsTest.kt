package com.antenna.data

import com.antenna.data.TestData.DAY_MS
import com.antenna.data.TestData.NOW
import com.antenna.data.TestData.video
import com.antenna.ui.FeedPart
import com.antenna.ui.feedParts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Live streams: told from videos by their channel's Live tab, with their lengths, and shown on their own. */
class StreamsTest {

    private val fiveDaysAgo = NOW - 5 * DAY_MS

    /** As the RSS feed has it: no length, and not a word that it was a stream. */
    private fun inFeed(n: Int) = video(n, uploadedAtMs = fiveDaysAgo).copy(durationSeconds = 0)
    private fun inLiveTab(n: Int) = video(n, uploadedAtMs = fiveDaysAgo + 1).copy(durationSeconds = 3784, isStream = true)

    @Test
    fun `a stream in the feed gets its length from the Live tab, and keeps its exact time`() {
        val (stream, other) = listOf(inFeed(1), inFeed(2)).withStreams(listOf(inLiveTab(1), inLiveTab(3)))
        assertTrue(stream.isStream)
        assertEquals(3784, stream.durationSeconds)
        assertEquals(fiveDaysAgo, stream.uploadedAtMs)
        assertEquals(inFeed(2), other)
    }

    @Test
    fun `one that was on and has ended isn't live anymore, and has a length`() {
        val live = inFeed(1).copy(isStream = true, isLive = true)
        assertEquals("1:03:04", formatDuration(listOf(live).withStreams(listOf(inLiveTab(1))).single().also { assertFalse(it.isLive) }.durationSeconds))
    }

    @Test
    fun `a past stream was streamed, one on now or coming up wasn't yet`() {
        assertEquals("Streamed 5 days ago", inLiveTab(1).copy(uploadedAtMs = fiveDaysAgo).ageLabel(NOW))
        assertEquals("5 days ago", inFeed(1).ageLabel(NOW))
        assertEquals("5 days ago", inFeed(1).copy(isStream = true).ageLabel(NOW)) // announced then, not on yet
        assertEquals("upcoming", inFeed(1).copy(isStream = true, uploadedAtMs = NOW + DAY_MS).ageLabel(NOW))
        // YouTube's own words, when there's no time to go by.
        assertEquals("Streamed 2 weeks ago", inLiveTab(1).copy(uploadedAtMs = 0, uploadedText = "Streamed 2 weeks ago").ageLabel(NOW))
    }

    @Test
    fun `it's saved as a stream`() {
        assertTrue(videoFromJson(inLiveTab(1).toJson()).isStream)
        assertFalse(videoFromJson(video(1).toJson()).isStream)
        assertFalse("stream" in video(1).toJson().toString())
    }

    @Test
    fun `the feed's parts are those there's something in`() {
        val short = video(9).copy(url = "https://www.youtube.com/shorts/${TestData.id(9)}")
        assertEquals(
            mapOf(FeedPart.Videos to listOf(video(2)), FeedPart.Shorts to listOf(short), FeedPart.Live to listOf(inLiveTab(1))),
            feedParts(listOf(inLiveTab(1), video(2), short), withLive = false),
        )
        assertEquals(listOf(FeedPart.Videos), feedParts(listOf(video(2)), withLive = false).keys.toList())
        assertEquals(listOf(FeedPart.Videos, FeedPart.Live), feedParts(emptyList(), withLive = true).keys.toList())
    }
}
