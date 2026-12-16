package com.antenna.data

import com.antenna.data.StatsFilter.Kind
import com.antenna.data.TestData.NOW
import com.antenna.data.TestData.channelUrl
import com.antenna.data.TestData.video
import com.antenna.data.TestData.watched
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * What SponsorBlock skipped, and narrowing the Analytics tab down by tapping its cards.
 * TestData's videos are 10 minutes long.
 */
class AnalyticsFiltersTest {

    private val utc = ZoneOffset.UTC
    private val tenMin = 600_000L
    private fun analyticsOf(vararg entries: WatchEntry, filters: List<StatsFilter> = emptyList()) =
        analytics(entries.toList(), filters, NOW, utc)

    private fun channel(name: String) = StatsFilter(Kind.Channel, channelUrl(name), name)
    private fun WatchEntry.skipping(vararg skips: SkippedSegment) = copy(skipped = skips.toList())

    // --- What was skipped -----------------------------------------------------------

    @Test
    fun `skips add up by kind, the most time first`() {
        val s = analyticsOf(
            watched(video(1)).skipping(
                SkippedSegment("sponsor", 0, 60_000),
                SkippedSegment("sponsor", 300_000, 30_000),
                SkippedSegment("selfpromo", 500_000, 10_000),
            ),
            watched(video(2)).skipping(SkippedSegment("sponsor", 100_000, 45_000)),
            watched(video(3)),
        ).shown
        assertEquals(
            listOf(SkipTime("sponsor", 135_000, segments = 3, videos = 2), SkipTime("selfpromo", 10_000, segments = 1, videos = 1)),
            s.skips,
        )
        assertEquals(145_000L, s.skippedMs)
        assertEquals(4, s.skippedSegments)
        assertEquals(2, s.videosWithSkips)
    }

    @Test
    fun `a segment skipped again counts once, at its longest`() {
        val e = watched(video(1))
            .withSkip(SkippedSegment("sponsor", 10_000, 20_000)) // from part of the way in
            .withSkip(SkippedSegment("sponsor", 10_000, 30_000)) // again, from its start
            .withSkip(SkippedSegment("sponsor", 10_000, 5_000)) // and once more, near its end
            .withSkip(SkippedSegment("selfpromo", 10_000, 8_000)) // another kind at the same spot
        assertEquals(listOf(SkippedSegment("sponsor", 10_000, 30_000), SkippedSegment("selfpromo", 10_000, 8_000)), e.skipped)
    }

    // --- Picking --------------------------------------------------------------------

    @Test
    fun `nothing picked, every card shows everything`() {
        val a = analyticsOf(watched(video(1)), watched(video(2)))
        Kind.entries.forEach { assertEquals(2, a.forCard(it).videos) }
        assertEquals(a.all, a.shown)
    }

    @Test
    fun `a pick narrows every number to its videos`() {
        val a = analyticsOf(
            watched(video(1, channel = "a"), fraction = 1.0),
            watched(video(2, channel = "a"), fraction = 0.5),
            watched(video(3, channel = "b"), fraction = 1.0),
            filters = listOf(channel("a")),
        )
        assertEquals(2, a.shown.videos)
        assertEquals(tenMin + tenMin / 2, a.shown.watchedMs)
        assertEquals(listOf(1, 1, 0, 0), a.forCard(Kind.Completion).completion)
        assertEquals(3, a.all.videos) // for the share of all your watch time
    }

    @Test
    fun `picks in different cards combine`() {
        val a = analyticsOf(
            watched(video(1, channel = "a"), fraction = 1.0),
            watched(video(2, channel = "a"), fraction = 0.05),
            watched(video(3, channel = "b"), fraction = 1.0),
            filters = listOf(channel("a"), StatsFilter(Kind.Completion, "0", "Finished")),
        )
        assertEquals(1, a.shown.videos)
        assertEquals(tenMin, a.shown.watchedMs)
    }

    @Test
    fun `each card leaves out its own pick, so it still lists what else could be picked`() {
        val a = analyticsOf(
            watched(video(1, channel = "a"), fraction = 1.0),
            watched(video(2, channel = "a"), fraction = 0.05),
            watched(video(3, channel = "b"), fraction = 0.05),
            filters = listOf(channel("a"), StatsFilter(Kind.Completion, "3", "Barely started")),
        )
        // Top channels: the channels of every barely started video.
        assertEquals(listOf("a", "b"), a.forCard(Kind.Channel).topChannels.map { it.name }.sorted())
        // How much you finish: all of a's videos.
        assertEquals(listOf(1, 0, 0, 1), a.forCard(Kind.Completion).completion)
        // A card with nothing picked: the videos that match everything.
        assertEquals(1, a.forCard(Kind.Hour).videos)
        assertEquals(channel("a"), a.picked(Kind.Channel))
        assertNull(a.picked(Kind.Category))
    }

    @Test
    fun `days, hours, categories and kinds of skip pick their videos`() {
        val now = Instant.ofEpochMilli(NOW).atZone(utc)
        val first = watched(video(1).copy(title = "Rust compiler"), daysAgo = 0.0)
            .copy(category = "Science & Technology")
            .skipping(SkippedSegment("sponsor", 0, 1_000))
        val dayBefore = watched(video(2).copy(title = "Rust borrow checker"), daysAgo = 1.0).copy(category = "Gaming")
        val hoursBefore = watched(video(3).copy(title = "Gardening"), daysAgo = 1.0 / 24)
        fun count(filter: StatsFilter) = analyticsOf(first, dayBefore, hoursBefore, filters = listOf(filter)).shown.videos

        val today = if (now.hour >= 1) 2 else 1 // the video an hour earlier is today too, unless it's past midnight
        assertEquals(today, count(StatsFilter(Kind.Day, now.toLocalDate().toEpochDay().toString(), "today")))
        assertEquals(2, count(StatsFilter(Kind.Hour, now.hour.toString(), "this hour"))) // and the day before, at the same time
        assertEquals(1, count(StatsFilter(Kind.Category, "Gaming", "Gaming")))
        assertEquals(1, count(StatsFilter(Kind.Skipped, "sponsor", "Sponsors")))
        assertEquals(0, count(StatsFilter(Kind.Skipped, "intro", "Intros")))
    }

    @Test
    fun `the watch time chart leaves out both its picks, the day and the hour`() {
        val now = Instant.ofEpochMilli(NOW).atZone(utc)
        val a = analyticsOf(
            watched(video(1, channel = "a"), daysAgo = 0.0),
            watched(video(2, channel = "a"), daysAgo = 1.0 / 24), // an hour earlier
            watched(video(3, channel = "a"), daysAgo = 2.0),
            watched(video(4, channel = "b"), daysAgo = 2.0),
            filters = listOf(
                StatsFilter(Kind.Day, now.toLocalDate().toEpochDay().toString(), "today"),
                StatsFilter(Kind.Hour, now.hour.toString(), "this hour"),
                channel("a"),
            ),
        )
        assertEquals(1, a.shown.videos)
        // The chart (the Day and the Hour cards are the same one): every day and hour, of channel a.
        assertEquals(3, a.forCard(Kind.Day).videos)
        assertEquals(a.forCard(Kind.Day), a.forCard(Kind.Hour))
        // Other cards still have both picks.
        assertEquals(listOf("a"), a.forCard(Kind.Channel).topChannels.map { it.name })
        assertEquals(1, a.forCard(Kind.Channel).videos)
    }

    @Test
    fun `every channel is listed, the most watched first (the card shows the top ones, See all the rest)`() {
        val many = (1..10).map { watched(video(it, channel = "c$it"), fraction = 1.0) }
        val small = watched(video(11, channel = "small"), fraction = 0.1)
        val channels = analytics(many + small, emptyList(), NOW, utc).shown.topChannels
        assertEquals(11, channels.size)
        assertEquals("small", channels.last().name)
    }

    @Test
    fun `nothing matches every pick`() {
        val a = analyticsOf(
            watched(video(1, channel = "a"), fraction = 1.0),
            watched(video(2, channel = "b"), fraction = 0.05),
            filters = listOf(channel("a"), StatsFilter(Kind.Completion, "3", "Barely started")),
        )
        assertEquals(0, a.shown.videos)
        assertEquals(0L, a.shown.watchedMs)
    }

    @Test
    fun `picks are kept as text and read back`() {
        val filters = listOf(channel("a"), StatsFilter(Kind.Hour, "22", "22:00–23:00"), StatsFilter(Kind.Category, "Science & Technology", "Science & Technology"))
        assertEquals(filters, StatsFilter.restore(StatsFilter.save(filters)))
        // Something unknown, or cut short, is left out.
        assertEquals(emptyList<StatsFilter>(), StatsFilter.restore(listOf("NoSuchKind", "x", "y", "Hour")))
    }

    @Test
    fun `a channel's link comes back out of its key, unless it's known only by name`() {
        assertEquals(channelUrl("a"), channelUrlOfKey(watched(video(1, channel = "a")).channelKey()))
        assertNull(channelUrlOfKey(watched(video(2, channel = "old", withChannelUrl = false)).channelKey()))
    }

    // --- Zoomed in the watch time chart ----------------------------------------------

    /** The hour index [at] is in, in UTC. */
    private fun hourOf(at: Long): Long = Instant.ofEpochMilli(at).atZone(utc).let { hourIndex(it.toLocalDate().toEpochDay(), it.hour) }

    @Test
    fun `zoomed in, every card but the chart has only the videos watched in the hours shown`() {
        val now = hourOf(NOW)
        val a = analytics(
            listOf(watched(video(1)), watched(video(2), daysAgo = 1.0), watched(video(3), daysAgo = 3.0), watched(video(4), daysAgo = 10.0)),
            emptyList(), NOW, utc,
            spans = listOf(
                WatchSpan(TestData.id(1), channelUrl("chan1"), NOW - 60_000, 0, 60_000, OpenSource.ForYou),
                WatchSpan(TestData.id(2), channelUrl("chan2"), NOW - 86_400_000L, 0, 60_000, OpenSource.ForYou),
            ),
            range = StatsRange.Week,
            hours = now - 30 until now - 10, // around yesterday's video, not today's
        )
        assertEquals(3, a.all.videos)
        assertEquals(1, a.shown.videos)
        assertEquals(1, a.forCard(Kind.Channel).videos)
        assertEquals(3, a.forCard(Kind.Day).videos) // the chart: all of the range, to scroll through
        assertEquals(1, a.sittings?.sittings) // yesterday's, not today's
        assertNull(a.previous) // no "vs the 7 days before" for a stretch of hours (video 4 is in those days)
    }

    @Test
    fun `zoomed in with a pick, both narrow the numbers`() {
        val now = hourOf(NOW)
        val a = analytics(
            listOf(watched(video(1, channel = "a")), watched(video(2, channel = "b")), watched(video(3, channel = "a"), daysAgo = 2.0)),
            listOf(channel("a")), NOW, utc,
            hours = now - 2 until now + 1,
        )
        assertEquals(1, a.shown.videos)
        assertEquals(2, a.forCard(Kind.Channel).videos) // its own pick left out: both of today's
        assertEquals(2, a.forCard(Kind.Day).videos) // the zoom left out: channel a's two
    }

    @Test
    fun `zoomed in, its first hour is in it and the hour after its last isn't`() {
        val now = hourOf(NOW)
        val a = analytics(
            listOf(watched(video(1)), watched(video(2), daysAgo = 1.0 / 24), watched(video(3), daysAgo = 2.0 / 24)),
            emptyList(), NOW, utc,
            hours = now - 1 until now,
        )
        assertEquals(1, a.shown.videos) // video 2, an hour ago; not video 1 (now) or 3 (two hours ago)
        assertEquals(now - 1 until now, a.hours)
    }

    @Test
    fun `a day picked in the chart is shown whole, wherever the chart is moved to`() {
        val now = hourOf(NOW)
        val yesterday = Math.floorDiv(now, 24L) - 1
        val a = analytics(
            listOf(watched(video(1)), watched(video(2), daysAgo = 1.0), watched(video(3), daysAgo = 1.1)),
            listOf(StatsFilter(Kind.Day, yesterday.toString(), "yesterday")), NOW, utc,
            hours = now - 3 until now + 1, // the chart moved on to today
        )
        assertNull(a.hours)
        assertEquals(2, a.shown.videos) // yesterday's two, not none
    }

    @Test
    fun `zoomed in with a pick, sittings have what the picked videos played in the stretch, and the days in a row with them`() {
        val now = hourOf(NOW)
        fun play(n: Int, channel: String, at: Long) = WatchSpan(TestData.id(n), channelUrl(channel), at, 0, 60_000, OpenSource.ForYou)
        val a = analytics(
            listOf(watched(video(1, channel = "a")), watched(video(2, channel = "b"), daysAgo = 1.0)),
            listOf(channel("a")), NOW, utc,
            spans = listOf(
                play(1, "a", NOW - 2 * TestData.DAY_MS),
                play(1, "a", NOW - TestData.DAY_MS), // in the stretch, though video 1 was last watched today
                play(1, "a", NOW - 60_000),
                play(2, "b", NOW - TestData.DAY_MS + 60_000), // in the stretch, but not picked
            ),
            hours = now - 26 until now - 20, // around yesterday's plays
        )
        assertEquals(0, a.shown.videos)
        assertEquals(1, a.sittings?.sittings)
        assertEquals(60_000L, a.sittings?.playedMs)
        assertEquals(3, a.sittings?.currentStreak) // the days with video 1, not cut by the zoom
    }

    @Test
    fun `when a range starts and a zoom's hours start, also on the days the clocks change`() {
        val amsterdam = ZoneId.of("Europe/Amsterdam")
        val spring = LocalDate.of(2026, 3, 29).toEpochDay() // 2:00 is skipped
        assertEquals(60 * 60_000L, hourStartMs(hourIndex(spring, 3), amsterdam) - hourStartMs(hourIndex(spring, 1), amsterdam))
        val autumn = LocalDate.of(2026, 10, 25).toEpochDay() // 2:00 to 3:00 comes twice
        assertEquals(2 * 60 * 60_000L, hourStartMs(hourIndex(autumn, 3), amsterdam) - hourStartMs(hourIndex(autumn, 2), amsterdam))
        val a = analytics(listOf(watched(video(1), daysAgo = 6.0), watched(video(2), daysAgo = 7.0)), emptyList(), NOW, utc, range = StatsRange.Week)
        assertEquals(hourStartMs(hourIndex(Math.floorDiv(hourOf(NOW), 24L) - 6, 0), utc), a.since)
        assertEquals(NOW, a.now)
        assertEquals(1, a.all.videos)
    }

    @Test
    fun `a day picked in the chart counts that day's sittings, as zooming in to it does`() {
        val now = hourOf(NOW)
        val yesterday = Math.floorDiv(now, 24L) - 1
        fun play(n: Int, at: Long) = WatchSpan(TestData.id(n), channelUrl("chan$n"), at, 0, 60_000, OpenSource.ForYou)
        val history = listOf(watched(video(1)), watched(video(2), daysAgo = 2.0))
        val spans = listOf(play(1, NOW - TestData.DAY_MS), play(1, NOW - 60_000), play(2, NOW - 2 * TestData.DAY_MS))
        val picked = analytics(history, listOf(StatsFilter(Kind.Day, yesterday.toString(), "yesterday")), NOW, utc, spans = spans)
        val zoomed = analytics(history, emptyList(), NOW, utc, spans = spans, hours = yesterday * 24 until yesterday * 24 + 24)
        assertEquals(1, picked.sittings?.sittings) // video 1's play yesterday, though it was last watched today
        assertEquals(zoomed.sittings, picked.sittings)
    }

    @Test
    fun `a channel moved to another category counts in it, all of its videos`() {
        val history = listOf(
            watched(video(1, channel = "cars")).copy(category = "Autos & Vehicles"),
            watched(video(2, channel = "cars")).copy(category = "Autos & Vehicles"),
            watched(video(3, channel = "cars")), // watched before categories were recorded
            watched(video(4, channel = "games")).copy(category = "Gaming"),
        )
        val moved = mapOf(channelUrl("cars") to "Science & Technology")
        fun category(name: String) = StatsFilter(Kind.Category, name, name)

        val before = analytics(history, emptyList(), NOW, utc).shown
        assertEquals(listOf("Autos & Vehicles" to 2, "Gaming" to 1), before.categories.map { it.key to it.videos })
        assertEquals(3, before.withCategory)

        val after = analytics(history, emptyList(), NOW, utc, categories = moved).shown
        assertEquals(listOf("Science & Technology" to 3, "Gaming" to 1), after.categories.map { it.key to it.videos })
        assertEquals(4, after.withCategory)
        assertEquals(3, analytics(history, listOf(category("Science & Technology")), NOW, utc, categories = moved).shown.videos)
        assertEquals(0, analytics(history, listOf(category("Autos & Vehicles")), NOW, utc, categories = moved).shown.videos)
    }
}
