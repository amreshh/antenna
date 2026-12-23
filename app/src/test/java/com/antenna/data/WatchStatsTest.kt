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

    /** Stream 1, on day and night: watched for two hours every day for 30 days, the first at 5:00 and the second at 6:00. */
    private val daily = (0 until 30).flatMap { d -> listOf(3, 2).map { h -> live(1, hour, at = NOW - d * TestData.DAY_MS - h * hour) } }

    /** As it's in the history: opened last today. */
    private val radio = stream(1, "radio").copy(lastWatchedAt = NOW - 3 * hour)

    private fun daily(range: StatsRange, vararg filters: StatsFilter, hours: LongRange? = null) =
        analytics(listOf(radio), filters.toList(), NOW, utc, spans = daily, range = range, hours = hours)

    private val today = Instant.ofEpochMilli(NOW).atZone(utc).toLocalDate().toEpochDay()

    @Test
    fun `a stream watched on several days counts on each of them, as in Sittings`() {
        val week = daily(StatsRange.Week)
        assertEquals(14 * hour, week.shown.watchedMs)
        assertEquals(week.sittings!!.playedMs, week.shown.watchedMs)
        assertEquals(1, week.shown.videos)
        assertEquals((0L until 7).flatMap { d -> listOf(5, 6).map { hourIndex(today - d, it) to hour } }.toMap(), week.shown.hourly)
        assertEquals(mapOf(5 to 7 * hour, 6 to 7 * hour), week.shown.byHour.withIndex().filter { it.value > 0 }.associate { it.index to it.value })
        assertEquals(14 * hour, week.shown.topChannels.single().watchedMs)
        assertEquals(Share(14 * hour, 1), week.previous)
        assertEquals(NOW - 6 * TestData.DAY_MS - 3 * hour, week.firstWatched)
        listOf(StatsRange.Month, StatsRange.All).forEach {
            val a = daily(it)
            assertEquals(60 * hour, a.shown.watchedMs)
            assertEquals(a.sittings!!.playedMs, a.shown.watchedMs)
        }
    }

    @Test
    fun `a day or an hour picked, or zoomed to, has what was watched of a stream then`() {
        val day = StatsFilter(StatsFilter.Kind.Day, (today - 3).toString(), "3 days ago")
        val six = StatsFilter(StatsFilter.Kind.Hour, "6", "6:00")
        val onDay = daily(StatsRange.Week, day)
        assertEquals(2 * hour, onDay.shown.watchedMs)
        assertEquals(onDay.sittings!!.playedMs, onDay.shown.watchedMs)
        assertEquals(14 * hour, onDay.forCard(StatsFilter.Kind.Day).watchedMs) // the chart: all of the range
        assertEquals(7 * hour, daily(StatsRange.Week, six).shown.watchedMs)
        assertEquals(hour, daily(StatsRange.Week, day, six).shown.watchedMs)
        val zoomed = daily(StatsRange.Week, hours = (today - 4) * 24 until (today - 2) * 24)
        assertEquals(4 * hour, zoomed.shown.watchedMs)
        assertEquals(zoomed.sittings!!.playedMs, zoomed.shown.watchedMs)
        assertEquals(0, daily(StatsRange.Week, day, StatsFilter(StatsFilter.Kind.Hour, "7", "7:00")).shown.videos)
    }

    @Test
    fun `a stream's replay counts when it was watched, its live time when that was`() {
        // Watched live 10 days ago, half of its replay today.
        val replay = watched(video(1, channel = "streamer"), fraction = 0.5)
        val spans = listOf(live(1, 3 * hour, at = NOW - 10 * TestData.DAY_MS))
        val week = analytics(listOf(replay), emptyList(), NOW, utc, spans = spans, range = StatsRange.Week)
        assertEquals(tenMin / 2, week.shown.watchedMs)
        assertEquals(Share(3 * hour, 1), week.previous)
        assertEquals(3 * hour + tenMin / 2, analytics(listOf(replay), emptyList(), NOW, utc, spans = spans).shown.watchedMs)
    }
}
