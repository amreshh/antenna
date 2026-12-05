package com.antenna.data

import com.antenna.data.GuessReason.ForYou
import com.antenna.data.GuessReason.NewUpload
import com.antenna.data.GuessReason.Unfinished
import com.antenna.data.GuessReason.WatchLater
import com.antenna.data.TestData.DAY_MS
import com.antenna.data.TestData.NOW
import com.antenna.data.TestData.channelUrl
import com.antenna.data.TestData.id
import com.antenna.data.TestData.video
import com.antenna.data.TestData.watched
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** Guessing which videos you'll open next, and keeping score (Guesses.kt, for Prefetcher). */
class GuessesTest {

    private val utc = ZoneOffset.UTC
    private val minute = 60_000L
    private val hour = 60 * minute

    private fun guess(
        n: Int,
        at: Long = NOW - hour,
        reason: GuessReason = ForYou,
        channel: String = "c",
        rank: Int = 1,
        fetched: Boolean = true,
        used: Boolean = false,
    ) = Guess(id(n), at, reason, channel, rank, fetched, used)

    private fun ids(candidates: List<Candidate>) = candidates.map { videoIdOf(it.video.url) }

    // --- Candidates and ranking -------------------------------------------------------------

    @Test
    fun `candidates are unfinished videos, Watch later, For you and new uploads, not Shorts`() {
        val history = listOf(
            watched(video(1), fraction = 0.4, daysAgo = 1.0), // unfinished
            watched(video(2), fraction = 1.0, daysAgo = 1.0), // finished
            watched(video(3), fraction = 0.4, daysAgo = 20.0), // started too long ago
            watched(video(4), fraction = 0.01, daysAgo = 1.0), // barely opened
        )
        val short = video(31).copy(url = "https://www.youtube.com/shorts/${id(31)}")
        val feed = listOf(video(32, uploadedAtMs = 1), short.copy(uploadedAtMs = 3), video(30, uploadedAtMs = 2))
        val c = candidates(history, watchLater = listOf(video(10)), forYou = listOf(video(20), video(21)), feed = feed, now = NOW)
        assertEquals(listOf(Unfinished, WatchLater, ForYou, ForYou, NewUpload, NewUpload), c.map { it.reason })
        assertEquals(listOf(id(1), id(10), id(20), id(21), id(30), id(32)), ids(c)) // newest upload first
        assertEquals(listOf(0, 0, 0, 1, 0, 1), c.map { it.position })
    }

    /** A channel's upload, [daysOld] days before NOW. */
    private fun upload(n: Int, channel: String, daysOld: Int) = video(n, channel = channel, uploadedAtMs = NOW - daysOld * DAY_MS)

    @Test
    fun `next in line is the oldest upload after the newest you finished`() {
        val history = listOf(
            watched(upload(1, "series", daysOld = 10), fraction = 1.0), // finished
            watched(upload(2, "series", daysOld = 8), fraction = 1.0), // finished: the last one
            watched(upload(4, "series", daysOld = 4), fraction = 0.2), // started, not finished
        )
        val feed = listOf(
            upload(1, "series", 10), upload(2, "series", 8), upload(3, "series", 6),
            upload(4, "series", 4), upload(5, "series", 2),
        )
        assertEquals(listOf(id(3)), nextInLine(history, feed).map { videoIdOf(it.url) })
    }

    @Test
    fun `no next in line when caught up, never watched, or further behind than the feed goes`() {
        val caughtUp = listOf(watched(upload(1, "a", daysOld = 2), fraction = 1.0))
        assertEquals(emptyList<VideoItem>(), nextInLine(caughtUp, listOf(upload(1, "a", 2))))
        assertEquals(emptyList<VideoItem>(), nextInLine(emptyList(), listOf(upload(1, "a", 2))))
        // Finished one from 60 days ago, but the feed only goes back 20 days: there may be others in between.
        val farBehind = listOf(watched(upload(9, "a", daysOld = 60), fraction = 1.0))
        assertEquals(emptyList<VideoItem>(), nextInLine(farBehind, listOf(upload(1, "a", 20), upload(2, "a", 5))))
    }

    @Test
    fun `watching in order, next in line wins over new uploads`() {
        val next = Candidate(upload(3, "series", 6), GuessReason.NextInLine, 0)
        val newest = Candidate(upload(5, "series", 2), NewUpload, 0)
        val log = GuessLog(
            guesses = (1..10).map { guess(100 + it, reason = NewUpload, channel = channelUrl("other")) } + // all missed
                (11..20).map { guess(100 + it, reason = GuessReason.NextInLine, channel = channelUrl("other"), used = true) },
        )
        assertEquals(id(3), ids(rankCandidates(listOf(newest, next), emptyList(), log, NOW, utc)).first())
    }

    @Test
    fun `the channel you watch at this hour comes first`() {
        // NOW is 8:00 UTC. "morning" is watched at 8:00, "evening" (more often) at 20:00.
        val history = (1..3).map { watched(video(it, channel = "morning"), daysAgo = it.toDouble()) } +
            (4..9).map { watched(video(it, channel = "evening"), daysAgo = it + 0.5) }
        val candidates = listOf(
            Candidate(video(50, channel = "evening"), NewUpload, 0),
            Candidate(video(51, channel = "morning"), NewUpload, 0),
        )
        assertEquals(listOf(id(51), id(50)), ids(rankCandidates(candidates, history, GuessLog(), NOW, utc)))
    }

    @Test
    fun `a kind of guess that keeps missing goes down`() {
        val candidates = listOf(Candidate(video(50), ForYou, 0), Candidate(video(51), NewUpload, 0))
        assertEquals(id(50), ids(rankCandidates(candidates, emptyList(), GuessLog(), NOW, utc)).first()) // listed first
        val missed = GuessLog(guesses = (1..10).map { guess(100 + it, reason = ForYou, channel = "other") })
        assertEquals(id(51), ids(rankCandidates(candidates, emptyList(), missed, NOW, utc)).first())
    }

    @Test
    fun `so does a channel whose guesses keep missing`() {
        val a = video(50, channel = "a")
        val b = video(51, channel = "b")
        val candidates = listOf(Candidate(a, ForYou, 0), Candidate(b, ForYou, 1))
        val missedA = GuessLog(guesses = (1..10).map { guess(100 + it, channel = channelUrl("a")) })
        assertEquals(id(51), ids(rankCandidates(candidates, emptyList(), missedA, NOW, utc)).first())
    }

    @Test
    fun `finished videos aren't guessed, and each video only once`() {
        val history = listOf(watched(video(1), fraction = 1.0))
        val candidates = listOf(Candidate(video(1), ForYou, 0), Candidate(video(2), ForYou, 1), Candidate(video(2), NewUpload, 0))
        assertEquals(listOf(id(2)), ids(rankCandidates(candidates, history, GuessLog(), NOW, utc)))
    }

    // --- How many are fetched -----------------------------------------------------------

    private fun round(n: Int, rank: Int, used: Boolean, at: Long = NOW - hour) = guess(n, at = at, rank = rank, used = used)

    @Test
    fun `it fetches one to begin with, and more as guesses are opened`() {
        assertEquals(1, fetchCount(GuessLog(), NOW))
        val log = GuessLog(
            guesses = (1..10).map { round(it, rank = 1, used = it <= 5) } + // 50% opened
                (11..20).map { round(it, rank = 2, used = it <= 13) } + // 30%
                (21..30).map { round(it, rank = 3, used = it <= 21) }, // 10%
        )
        assertEquals(2, fetchCount(log, NOW))
    }

    @Test
    fun `when its guesses keep missing it stops fetching, and starts again once they'd be opened`() {
        val missing = (1..20).map { round(it, rank = 1, used = it == 1, at = NOW - 3 * hour + it * minute) } // 1 in 20
        assertEquals(0, fetchCount(GuessLog(guesses = missing), NOW))
        // It still guesses, without fetching, and those guesses are checked too.
        val newer = (21..30).map { guess(it, at = NOW - 2 * hour + it * minute, fetched = false, used = it % 2 == 0) }
        assertEquals(1, fetchCount(GuessLog(guesses = missing + newer), NOW)) // 5 of the last 20 opened
    }

    @Test
    fun `each moment keeps its own score`() {
        // When the app opens, its guesses keep missing: none fetched there.
        val missing = (1..20).map { round(it, rank = 1, used = it == 1, at = NOW - 3 * hour + it * minute) }
        val log = GuessLog(guesses = missing)
        assertEquals(0, fetchCount(log, NOW, GuessMoment.AppOpen))
        // Near the end of a video it hasn't guessed yet: its first guess is fetched.
        assertEquals(1, fetchCount(log, NOW, GuessMoment.VideoEnding))
        val upNextHits = (21..30).map { guess(it, at = NOW - 2 * hour, used = it % 2 == 0).copy(moment = GuessMoment.VideoEnding) }
        assertEquals(1, fetchCount(GuessLog(guesses = missing + upNextHits), NOW, GuessMoment.VideoEnding))
        assertEquals(0, fetchCount(GuessLog(guesses = missing + upNextHits), NOW, GuessMoment.AppOpen))
    }

    @Test
    fun `a picked channel guesses where you left off first, then the next in line, then its newest`() {
        val series = channelUrl("series")
        val feed = (1..5).map { upload(it, "series", daysOld = 10 - it) } // video 5 is the newest
        val history = listOf(
            watched(feed[1], daysAgo = 3.0), // finished video 2
            watched(video(9, channel = "series"), fraction = 0.4, daysAgo = 1.0), // started, not finished
        )
        val picks = channelCandidates(series, history, feed, NOW)
        assertEquals(listOf(id(9), id(3), id(5)), ids(picks)) // left off, next after 2, newest
        assertEquals(listOf(Unfinished, GuessReason.NextInLine, NewUpload), picks.map { it.reason })
        // A channel never finished: its newest.
        assertEquals(listOf(id(5)), ids(channelCandidates(series, emptyList(), feed, NOW)))
    }

    @Test
    fun `the top of Up next and of For you, in their order`() {
        val list = (1..7).map { video(it) }
        assertEquals((1..5).map { id(it) }, ids(upNextCandidates(list)))
        assertEquals(GuessReason.UpNext, upNextCandidates(list).first().reason)
        assertEquals(listOf(0, 1, 2, 3, 4), forYouCandidates(list).map { it.position })
    }

    @Test
    fun `a video still waiting to be opened after a guess isn't guessed again meanwhile`() {
        val log = GuessLog(guesses = listOf(guess(1, at = NOW - 10 * minute), guess(2, at = NOW - hour), guess(3, at = NOW - 5 * minute, used = true)))
        assertEquals(setOf(id(1)), log.unsettledIds(NOW))
    }

    @Test
    fun `how many opened videos were ready, by where they were opened from`() {
        val log = GuessLog()
            .guessed(listOf(guess(1, at = NOW - minute)), NOW - minute)
            .opened(id(1), NOW, OpenSource.UpNext)
            .opened(id(2), NOW, OpenSource.UpNext)
            .opened(id(3), NOW, OpenSource.Subscriptions)
            .opened(id(4), NOW) // from before sources were recorded
        val s = guessStats(log, NOW)
        assertEquals(listOf(SourceReady(OpenSource.UpNext, 2, 1), SourceReady(OpenSource.Subscriptions, 1, 0)), s.bySource)
        assertEquals(listOf(GuessMoment.AppOpen), s.moments.map { it.moment })
    }

    // --- Where in a list you tap --------------------------------------------------------

    /** [n] taps in [source]'s list at [position]. */
    private fun taps(source: OpenSource, position: Int, n: Int) = (1..n).map { Opened(id(500 + it), NOW, ready = false, source = source, position = position) }

    @Test
    fun `before there are enough taps, the higher up the likelier, and the usual number of guesses`() {
        val taps = tapPositions(taps(OpenSource.UpNext, position = 0, n = 4))
        assertEquals(null, taps.usual(OpenSource.UpNext))
        assertEquals(2, taps.depth(OpenSource.UpNext, default = 2))
        assertTrue(taps.share(OpenSource.ForYou, 0) > taps.share(OpenSource.ForYou, 1))
    }

    @Test
    fun `nearly always the first in Up next gives one guess, spread over For you goes deeper`() {
        val opens = taps(OpenSource.UpNext, position = 0, n = 9) + taps(OpenSource.UpNext, position = 2, n = 1) +
            (0..4).flatMap { p -> taps(OpenSource.ForYou, position = p, n = 2) }
        val taps = tapPositions(opens)
        assertEquals(1, taps.usual(OpenSource.UpNext))
        assertEquals(1, taps.depth(OpenSource.UpNext, default = 2))
        assertEquals(4, taps.usual(OpenSource.ForYou)) // 70% of 10 taps are within the top 4
        assertEquals(4, taps.depth(OpenSource.ForYou, default = 2))
        assertEquals(3, taps.depth(OpenSource.ForYou, default = 2, max = 3))
    }

    @Test
    fun `a place you often tap ranks its video above the ones above it`() {
        // In For you you mostly take the third.
        val log = GuessLog(opens = taps(OpenSource.ForYou, position = 2, n = 12))
        val list = (1..5).map { video(it, channel = "c") }
        assertEquals(id(3), ids(rankCandidates(forYouCandidates(list), emptyList(), log, NOW, utc)).first())
        // Without those taps, the top one.
        assertEquals(id(1), ids(rankCandidates(forYouCandidates(list), emptyList(), GuessLog(), NOW, utc)).first())
    }

    @Test
    fun `where in its list a video was opened is noted, and shown with where it was opened from`() {
        val log = GuessLog().opened(id(1), NOW, OpenSource.UpNext, position = 0)
        assertEquals(0, log.opens.single().position)
        val many = GuessLog(opens = taps(OpenSource.UpNext, position = 0, n = 6))
        assertEquals(1, guessStats(many, NOW).bySource.single().usualDepth)
    }

    @Test
    fun `guesses still within their half hour don't count yet`() {
        val pending = (1..20).map { round(it, rank = 1, used = false, at = NOW - 10 * minute) }
        assertEquals(1, fetchCount(GuessLog(guesses = pending), NOW)) // too early to tell
    }

    @Test
    fun `nothing is fetched while paused`() {
        assertEquals(0, fetchCount(GuessLog(pausedUntil = NOW + hour), NOW))
        assertEquals(1, fetchCount(GuessLog(pausedUntil = NOW - 1), NOW))
    }

    // --- Keeping score ------------------------------------------------------------------

    @Test
    fun `a guess opened within its half hour was right, and ready if it was fetched`() {
        val log = GuessLog().guessed(listOf(guess(1, at = NOW), guess(2, at = NOW, rank = 2, fetched = false)), NOW)
        val first = log.opened(id(1), NOW + 10 * minute)
        assertTrue(first.guesses[0].used)
        assertTrue(first.opens.single().ready)
        val second = first.opened(id(2), NOW + 20 * minute)
        assertTrue(second.guesses[1].used) // right, though only noted
        assertFalse(second.opens.last().ready)
    }

    @Test
    fun `a fetched guess whose details were pushed out before it was opened was right, but not ready`() {
        val log = GuessLog().guessed(listOf(guess(1, at = NOW)), NOW).opened(id(1), NOW + 10 * minute, kept = false)
        assertTrue(log.guesses.single().used)
        assertFalse(log.opens.single().ready)
    }

    @Test
    fun `older guesses are kept when they were fetched, so the numbers cover all 30 days`() {
        val old = (0 until 1000).map { i -> guess(i, at = NOW - 20 * DAY_MS + i * minute, fetched = i % 10 == 0) }
        val log = GuessLog().guessed(old, NOW)
        assertEquals(GuessLog.MAX_RECORDS + 50, log.guesses.size) // the newest 500, and the 50 fetched among the 500 before them
        assertEquals(100, log.guesses.count { it.fetched })
        assertEquals(old.map { it.at }.filterIndexed { i, _ -> i >= 500 || i % 10 == 0 }, log.guesses.map { it.at }) // in order still
    }

    @Test
    fun `opened later than that, it was a miss`() {
        val log = GuessLog().guessed(listOf(guess(1, at = NOW)), NOW).opened(id(1), NOW + 31 * minute)
        assertFalse(log.guesses.single().used)
        assertFalse(log.opens.single().ready)
    }

    @Test
    fun `a guess that couldn't be fetched isn't ready`() {
        val g = guess(1, at = NOW)
        val log = GuessLog().guessed(listOf(g), NOW).notFetched(g).opened(id(1), NOW + minute)
        assertTrue(log.guesses.single().used)
        assertFalse(log.opens.single().ready)
    }

    @Test
    fun `how long the details took is noted on the video opened`() {
        val log = GuessLog().opened(id(1), NOW).opened(id(2), NOW + minute).started(id(1), 1_234, NOW + 2 * minute)
        assertEquals(listOf(1_234L, -1L), log.opens.map { it.detailsMs })
    }

    @Test
    fun `the numbers for the Analytics tab`() {
        val opens = listOf(
            Opened(id(1), NOW - hour, ready = true, detailsMs = 100),
            Opened(id(2), NOW - hour, ready = true, detailsMs = 200),
            Opened(id(3), NOW - hour, ready = false, detailsMs = 1_200),
            Opened(id(4), NOW - hour, ready = false, detailsMs = 1_400),
            Opened(id(5), NOW - hour, ready = false, detailsMs = 1_000),
            Opened(id(6), NOW - 40 * DAY_MS, ready = false, detailsMs = 9_000), // too long ago
        )
        val guesses = listOf(
            guess(1, reason = ForYou, used = true), guess(7, reason = ForYou), guess(8, reason = ForYou),
            guess(2, reason = Unfinished, used = true), guess(9, reason = Unfinished, used = true),
            guess(10, reason = WatchLater, fetched = false), // only noted
            guess(11, reason = NewUpload, at = NOW - minute), // not settled yet
        )
        val s = guessStats(GuessLog(guesses, opens), NOW)
        assertEquals(5, s.opened)
        assertEquals(2, s.ready)
        assertEquals((1_200L - 100) + (1_200L - 200), s.savedMs) // against the others' median
        assertEquals(5, s.fetched)
        assertEquals(listOf(ReasonScore(ForYou, 3, 1), ReasonScore(Unfinished, 2, 2)), s.byReason)
    }

    @Test
    fun `the numbers for part of the log, each by its own time, with how far down you usually tap from all of it`() {
        val today = NOW - hour
        val old = NOW - 20 * DAY_MS
        val opens = List(15) { Opened(id(100 + it), old, ready = false, source = OpenSource.ForYou, position = 3) } +
            List(5) { Opened(id(200 + it), today, ready = it < 2, source = OpenSource.ForYou, position = 0) }
        val guesses = listOf(guess(1, at = old), guess(2, at = today, used = true))
        val s = guessStats(GuessLog(guesses, opens), NOW, from = NOW - DAY_MS, until = NOW)
        assertEquals(5, s.opened)
        assertEquals(2, s.ready)
        assertEquals(1, s.fetched)
        // Today's taps are all at the top, but the guessing goes by all of them: the top 4.
        assertEquals(listOf(SourceReady(OpenSource.ForYou, 5, 2, usualDepth = 4)), s.bySource)
        val before = guessStats(GuessLog(guesses, opens), NOW, until = NOW - DAY_MS)
        assertEquals(15, before.opened)
        assertEquals(1, before.fetched)
    }

    @Test
    fun `the wait a ready video saved is the usual one over all of the log, not only in the time shown`() {
        val opens = listOf(
            Opened(id(1), NOW - 10 * DAY_MS, ready = false, detailsMs = 2_500),
            Opened(id(2), NOW - 10 * DAY_MS, ready = false, detailsMs = 2_500),
            Opened(id(3), NOW - hour, ready = true, detailsMs = 200),
            Opened(id(4), NOW - hour, ready = false, detailsMs = 250), // a quick one today
        )
        val s = guessStats(GuessLog(opens = opens), NOW, from = NOW - DAY_MS)
        assertEquals(2_500L - 200, s.savedMs) // the median of 2.5 s, 2.5 s and 0.25 s
    }

    // --- A list stopping ----------------------------------------------------------------------

    private fun onScreen(n: Int, at: Long, used: Boolean = false, fetched: Boolean = true, list: OpenSource = OpenSource.Channel) =
        guess(n, at = at, reason = GuessReason.OnScreen, used = used, fetched = fetched).copy(moment = GuessMoment.ListSettled, list = list)

    @Test
    fun `a list that stops gets the videos on screen in its usual places ready, the places tapped most first`() {
        val shown = (0..7).map { video(it + 1) to it } // 8 on screen, places 0 to 7
        val history = listOf(watched(video(2), daysAgo = 1.0)) // finished: not guessed
        // Before there are taps: the top ones, the higher the likelier.
        val first = onScreenCandidates(shown, OpenSource.Channel, depth = 4, history, tapPositions(emptyList()))
        assertEquals(listOf(id(1), id(3), id(4)), ids(first))
        assertTrue(first.all { it.reason == GuessReason.OnScreen })
        // Taps mostly at the third place: that one first.
        val taps = tapPositions((1..10).map { Opened(id(50 + it), NOW, ready = false, source = OpenSource.Channel, position = 2) })
        assertEquals(id(3), ids(onScreenCandidates(shown, OpenSource.Channel, depth = 4, history, taps)).first())
        // Scrolled down past the usual places: nothing.
        val further = (10..15).map { video(it) to it }
        assertTrue(onScreenCandidates(further, OpenSource.Channel, depth = 4, emptyList(), taps).isEmpty())
    }

    @Test
    fun `with a channel picked, where you left off in it comes first, wherever it is in its list`() {
        val series = channelUrl("series")
        val list = (1..12).map { upload(it, "series", daysOld = 20 - it) }.reversed() // newest first: video 12 on top
        // Started video 3, far down the list, and didn't finish it.
        val history = listOf(watched(list.first { it.url == video(3).url }, fraction = 0.4, daysAgo = 1.0))
        val first = leftOffOrNext(series, history, list, NOW)!!
        assertEquals(id(3), videoIdOf(first.video.url))
        assertEquals(Unfinished, first.reason)
        // Finished video 5 and nothing started since: the next one in line, video 6.
        assertEquals(id(6), videoIdOf(leftOffOrNext(series, listOf(watched(list.first { it.url == video(5).url }, daysAgo = 2.0)), list, NOW)!!.video.url))
        // Never watched: nothing (its newest is on screen anyway).
        assertEquals(null, leftOffOrNext(series, emptyList(), list, NOW))
    }

    @Test
    fun `a list fetches until its stops keep ending without one opened, and starts again once they would`() {
        assertTrue(listFetches(GuessLog(), OpenSource.Channel, NOW))
        // 20 stops on channel pages, 3 videos each, one opened in only one of them.
        val missing = (0 until 20).flatMap { r ->
            (1..3).map { k -> onScreen(r * 3 + k, at = NOW - 3 * hour + r * minute, used = r == 0 && k == 1) }
        }
        assertFalse(listFetches(GuessLog(guesses = missing), OpenSource.Channel, NOW))
        val rounds = listRounds(GuessLog(guesses = missing), OpenSource.Channel, NOW)
        assertEquals(20, rounds.size)
        assertEquals(1, rounds.count { it })
        // Each list keeps its own score.
        assertTrue(listFetches(GuessLog(guesses = missing), OpenSource.Search, NOW))
        // Still guessed without fetching; 3 of the next 6 stops would have been right.
        val newer = (0 until 6).map { r -> onScreen(200 + r, at = NOW - 2 * hour + r * minute, used = r % 2 == 0, fetched = false) }
        assertTrue(listFetches(GuessLog(guesses = missing + newer), OpenSource.Channel, NOW)) // 3 of the last 20
        // Nothing while paused, and stops not over yet don't count.
        assertFalse(listFetches(GuessLog(pausedUntil = NOW + hour), OpenSource.Channel, NOW))
        assertTrue(listRounds(GuessLog(guesses = listOf(onScreen(1, at = NOW - minute))), OpenSource.Channel, NOW).isEmpty())
    }

    @Test
    fun `a list stopping skips videos ready, already guessed on screen or just opened, not ones only noted elsewhere`() {
        val log = GuessLog(
            guesses = listOf(
                guess(1, at = NOW - minute), // fetched when For you loaded: ready
                guess(2, at = NOW - minute, fetched = false), // only noted: can still be fetched
                onScreen(3, at = NOW - minute, fetched = false), // a list stopping already guessed it
                guess(4, at = NOW - hour), // fetched too long ago
            ),
            opens = listOf(Opened(id(5), NOW - 2 * minute, ready = false), Opened(id(6), NOW - hour, ready = false)), // 5 is playing
        )
        assertEquals(setOf(id(1), id(3), id(5)), log.readyOrOnScreenIds(NOW))
        // Fetched, but pushed out of the details kept since: it can be fetched again.
        assertEquals(setOf(id(3), id(5)), log.readyOrOnScreenIds(NOW, kept = { it != id(1) }))
    }

    @Test
    fun `the Analytics numbers for each list that stopped`() {
        val guesses = (0 until 10).map { r -> onScreen(r + 1, at = NOW - 2 * hour + r * minute, used = r < 4) } +
            onScreen(40, at = NOW - hour, list = OpenSource.Search)
        val s = guessStats(GuessLog(guesses), NOW)
        assertEquals(listOf(ListScore(OpenSource.Search, true, 1, 0), ListScore(OpenSource.Channel, true, 10, 4)), s.lists)
        assertTrue(s.moments.none { it.moment == GuessMoment.ListSettled })
    }

    @Test
    fun `the log reads back as it was written, and a bad record is left out`() {
        val log = GuessLog(
            guesses = listOf(
                guess(1, channel = channelUrl("a"), used = true),
                guess(2, reason = Unfinished, rank = 2, fetched = false).copy(moment = GuessMoment.ChannelPicked),
                guess(3, reason = GuessReason.UpNext).copy(moment = GuessMoment.VideoEnding),
                onScreen(4, at = NOW - hour, list = OpenSource.Search),
            ),
            opens = listOf(Opened(id(1), NOW, ready = true, detailsMs = 120, source = OpenSource.UpNext, position = 3), Opened(id(2), NOW, ready = false)),
            pausedUntil = NOW + hour,
        )
        assertEquals(log, guessLogFromJson(log.toJson()))
        val damaged = log.toJson().replace("\"Unfinished\"", "\"NoSuchReason\"")
        assertEquals(3, guessLogFromJson(damaged).guesses.size)
        // Older records had no moment or source: the app opening, and not known.
        val old = guessLogFromJson("""{"guesses":[{"id":"${id(1)}","at":1,"reason":"ForYou","channel":"c","rank":1,"fetched":true,"used":false}],""" +
            """"opens":[{"id":"${id(1)}","at":2,"ready":false,"details":-1}],"pausedUntil":0}""")
        assertEquals(GuessMoment.AppOpen, old.guesses.single().moment)
        assertEquals(null, old.guesses.single().list)
        assertEquals(null, old.opens.single().source)
        assertEquals(-1, old.opens.single().position)
    }
}
