package com.antenna.data

import com.antenna.data.TestData.NOW
import com.antenna.data.TestData.channelUrl
import com.antenna.data.TestData.video
import com.antenna.data.TestData.watched
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** The Analytics tab's numbers. TestData's videos are 10 minutes long. */
class WatchStatsTest {

    private val utc = ZoneOffset.UTC
    /** The numbers for all of [entries], as the tab works them out with nothing picked. */
    private fun stats(vararg entries: WatchEntry) = analytics(entries.toList(), filters = emptyList(), now = NOW, zone = utc).all
    private val tenMin = 600_000L

    @Test
    fun `totals add up`() {
        val s = stats(
            watched(video(1, channel = "a"), fraction = 1.0),
            watched(video(2, channel = "a"), fraction = 0.5),
            watched(video(3, channel = "b"), fraction = 0.05),
        )
        assertEquals(3, s.videos)
        assertEquals(tenMin + tenMin / 2 + tenMin / 20, s.watchedMs)
        assertEquals(2, s.channels)
        assertEquals(1, s.completion[0]) // finished
    }

    @Test
    fun `watch time lands on the hour it was watched`() {
        val hour = Instant.ofEpochMilli(NOW).atZone(utc).hour
        val s = stats(watched(video(1), fraction = 1.0))
        assertEquals(tenMin, s.byHour[hour])
        assertEquals(tenMin, s.byHour.sum())
    }

    @Test
    fun `the zoomable chart has every hour watched in, from the whole history`() {
        val now = Instant.ofEpochMilli(NOW).atZone(utc)
        val today = now.toLocalDate().toEpochDay()
        val s = stats(
            watched(video(1), fraction = 1.0, daysAgo = 0.0),
            watched(video(2), fraction = 0.5, daysAgo = 0.0), // the same hour
            watched(video(3), fraction = 1.0, daysAgo = 45.0), // before the 30 days, still there
            watched(video(4), fraction = 0.0, daysAgo = 3.0), // nothing watched: no hour
        )
        assertEquals(
            mapOf(hourIndex(today, now.hour) to tenMin + tenMin / 2, hourIndex(today - 45, now.hour) to tenMin),
            s.hourly,
        )
    }

    @Test
    fun `top channels are by time spent, with their video counts`() {
        val s = stats(
            watched(video(1, channel = "many"), fraction = 0.2),
            watched(video(2, channel = "many"), fraction = 0.2),
            watched(video(3, channel = "many"), fraction = 0.2),
            watched(video(4, channel = "long"), fraction = 1.0),
        )
        assertEquals(listOf("long", "many"), s.topChannels.map { it.name })
        assertEquals(3, s.topChannels[1].videos)
        assertEquals(channelUrl("long"), s.topChannels[0].url)
    }

    @Test
    fun `videos without a channel link are grouped by name`() {
        val s = stats(
            watched(video(1, channel = "old", withChannelUrl = false)),
            watched(video(2, channel = "old", withChannelUrl = false)),
        )
        assertEquals(1, s.channels)
        assertNull(s.topChannels.single().url)
        assertEquals(2, s.topChannels.single().videos)
    }

    @Test
    fun `completion buckets`() {
        val s = stats(
            watched(video(1), fraction = 0.95), // finished
            watched(video(2), fraction = 0.7), // over half
            watched(video(3), fraction = 0.3), // under half
            watched(video(4), fraction = 0.02), // barely
            watched(video(5), fraction = 0.02),
        )
        assertEquals(listOf(1, 1, 1, 2), s.completion)
    }

    @Test
    fun `no history, no numbers`() {
        val s = stats()
        assertEquals(0, s.videos)
        assertEquals(listOf(0, 0, 0, 0), s.completion)
        assertEquals(0L, s.watchedMs)
    }

    // --- Categories ---------------------------------------------------------------

    private fun titled(n: Int, title: String, category: String? = null, fraction: Double = 1.0) =
        watched(video(n).copy(title = title), fraction = fraction).copy(category = category)

    @Test
    fun `categories by watch time, and how many videos have one`() {
        val s = stats(
            titled(1, "a", category = "Music", fraction = 0.5),
            titled(2, "b", category = "Gaming", fraction = 1.0),
            titled(3, "c", category = "Music", fraction = 1.0),
            titled(4, "d"), // watched before categories were recorded
        )
        assertEquals(listOf("Music", "Gaming"), s.categories.map { it.name })
        assertEquals(2, s.categories.first().videos)
        assertEquals(3, s.withCategory)
    }

    @Test
    fun `watch time reads in hours and minutes`() {
        assertEquals("0 min", formatWatchTime(0))
        assertEquals("< 1 min", formatWatchTime(13_000))
        assertEquals("45 min", formatWatchTime(45 * 60_000L))
        assertEquals("1 h", formatWatchTime(60 * 60_000L))
        assertEquals("3 h 5 min", formatWatchTime((3 * 60 + 5) * 60_000L))
        assertEquals("120 h", formatWatchTime(120 * 3_600_000L + 7 * 60_000L))
    }

    @Test
    fun `watch time per channel is how far into its videos you got`() {
        val time = watchTimeByChannel(
            listOf(
                watched(video(1, channel = "a"), fraction = 0.5),
                watched(video(2, channel = "a"), fraction = 1.0),
                // Saved past the end: counts to the end.
                watched(video(3, channel = "b"), fraction = 1.5),
                // No channel link: left out.
                watched(video(4, withChannelUrl = false)),
            ),
            spans = emptyList(),
        )
        assertEquals(mapOf(channelUrl("a") to tenMin * 3 / 2, channelUrl("b") to tenMin), time)
    }

    // --- Live streams -------------------------------------------------------------

    private val hour = 3_600_000L

    /** A live stream in the history: no length, and no position. */
    private fun stream(n: Int, channel: String) =
        watched(video(n, channel).copy(isStream = true, durationSeconds = 0)).copy(positionMs = 0, durationMs = 0, category = "Music")

    /** [ms] of video [n], watched live. */
    private fun live(n: Int, ms: Long, at: Long = NOW - 4 * hour) =
        WatchSpan(TestData.id(n), "c", at, 0, ms, OpenSource.Subscriptions, live = true)

    @Test
    fun `a live stream counts for as long as it was watched, and isn't one you finish or not`() {
        val history = listOf(stream(1, "streamer"), watched(video(2, channel = "b"), fraction = 1.0))
        val spans = listOf(live(1, 2 * hour), live(1, hour, at = NOW - hour))
        val a = analytics(history, emptyList(), NOW, utc, spans = spans)
        val s = a.all
        assertEquals(3 * hour + tenMin, s.watchedMs)
        assertEquals(3 * hour, a.sittings!!.playedMs) // the same, as far as the log goes
        assertEquals("streamer" to 3 * hour, s.topChannels.first().let { it.name to it.watchedMs })
        assertEquals(3 * hour, s.categories.single().watchedMs)
        assertEquals(3 * hour, s.bySource.single().watchedMs)
        assertEquals(listOf(1, 0, 0, 0), s.completion)
        assertEquals(1, s.byLength.sumOf { it.videos })
        assertEquals(
            mapOf(channelUrl("streamer") to 3 * hour, channelUrl("b") to tenMin),
            watchTimeByChannel(history, spans),
        )
    }

    @Test
    fun `watched live, it still counts once its replay is opened`() {
        val replay = watched(video(1, channel = "streamer"), fraction = 0.05)
        // The replay's own stretch is in how far into it you got.
        val spans = listOf(live(1, 3 * hour), live(1, tenMin / 20, at = NOW).copy(live = false))
        val s = analytics(listOf(replay), emptyList(), NOW, utc, spans = spans).all
        assertEquals(3 * hour + tenMin / 20, s.watchedMs)
        assertEquals(listOf(0, 0, 0, 1), s.completion)
        assertEquals(mapOf(channelUrl("streamer") to s.watchedMs), watchTimeByChannel(listOf(replay), spans))
    }
}
