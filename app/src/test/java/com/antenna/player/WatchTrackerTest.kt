package com.antenna.player

import com.antenna.data.OpenSource
import com.antenna.data.TestData.id
import com.antenna.data.TestData.video
import com.antenna.data.WatchHistoryStore
import com.antenna.data.WatchLogStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** What playing a video records, and that it stays gone when its history is removed meanwhile (WatchTracker). */
class WatchTrackerTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var history: WatchHistoryStore
    private lateinit var log: WatchLogStore
    private lateinit var tracker: WatchTracker
    private val checkpoint get() = File(temp.root, "watch_span.json")

    @Before
    fun setUp() = runBlocking {
        history = WatchHistoryStore(temp.root)
        log = WatchLogStore(temp.root)
        history.awaitLoaded()
        log.awaitLoaded()
        tracker = WatchTracker(history, log)
    }

    /** Opens video [n] and plays it from its start. */
    private fun play(n: Int, source: OpenSource = OpenSource.Search) {
        tracker.opened(video(n).url, source)
        history.record(video(n), 0, 600_000)
        tracker.start(video(n), 0)
    }

    /** What's logged, once the log has done all it was asked: a stretch of another video, added last, says so. */
    private fun logged() = runBlocking {
        val last = video(99)
        history.record(last, 0, 600_000)
        WatchTracker(history, log).run {
            start(last, 0)
            end(5_000)
        }
        withTimeout(10_000) { while (log.spans.value.none { it.videoId == id(99) }) delay(5) }
        log.spans.value.filter { it.videoId != id(99) }
    }

    @Test
    fun `a stretch goes into the log as it ends, with where it was opened from`() {
        play(1)
        assertTrue(tracker.isWatching)
        tracker.end(30_000)
        assertFalse(tracker.isWatching)
        tracker.end(40_000) // ended already
        val s = logged().single()
        assertEquals(id(1), s.videoId)
        assertEquals(30_000, s.playedMs)
        assertEquals(OpenSource.Search, s.source)
    }

    @Test
    fun `a stretch still playing as the history is cleared isn't logged`() {
        play(1)
        tracker.checkpoint(10_000)
        history.clear()
        log.clear()
        tracker.checkpoint(15_000)
        tracker.end(20_000)
        assertEquals(emptyList<Any>(), logged())
        assertFalse(checkpoint.exists())
    }

    @Test
    fun `nor is what plays after the video was removed, also after a pause`() {
        play(1)
        history.remove(video(1).url)
        log.remove(id(1))
        tracker.end(20_000)
        tracker.start(video(1), 20_000)
        tracker.checkpoint(25_000)
        tracker.end(30_000)
        assertEquals(emptyList<Any>(), logged())
        assertFalse(checkpoint.exists())
    }

    @Test
    fun `opened again after it was removed, it's logged from there on`() {
        play(1)
        history.remove(video(1).url)
        log.remove(id(1))
        tracker.opened(video(1).url, OpenSource.WatchLater)
        history.record(video(1), 0, 600_000)
        tracker.start(video(1), 20_000) // while the first stretch is still going on
        tracker.end(50_000)
        val s = logged().single()
        assertEquals(20_000L to 50_000L, s.fromMs to s.toMs)
        assertEquals(OpenSource.WatchLater, s.source)
    }

    @Test
    fun `playing on doesn't put a removed video back in the history, opening it does`() {
        val related = listOf(video(2))
        history.record(video(1), 0, 600_000, related, "Music")
        history.saveProgress(video(1), 5_000, 600_000)
        val entry = history.entryFor(video(1).url)!!
        assertEquals(5_000, entry.positionMs)
        assertEquals(related to "Music", entry.related to entry.category)

        history.remove(video(1).url)
        history.saveProgress(video(1), 10_000, 600_000)
        assertNull(history.entryFor(video(1).url))

        history.record(video(1), 0, 600_000)
        history.clear()
        history.saveProgress(video(1), 15_000, 600_000)
        assertTrue(history.entries.value.isEmpty())

        history.record(video(1), 0, 600_000)
        history.saveProgress(video(1), 20_000, 600_000)
        assertEquals(20_000L, history.entryFor(video(1).url)?.positionMs)
    }

    @Test
    fun `a live stream is timed by the clock, wherever the player says it is in it`() {
        var now = 1_000_000L
        val tracker = WatchTracker(history, log) { now }
        tracker.opened(video(1).url, OpenSource.Subscriptions)
        history.record(video(1), 0, 0)
        tracker.start(video(1), 20_000, live = true)
        now += 60_000
        tracker.checkpoint(20_000) // what it can go back to moves along: the position doesn't
        tracker.end(18_000)
        tracker.start(video(1), 18_000, live = true)
        now += 5_000
        tracker.end(null)
        val spans = logged()
        assertEquals(listOf(60_000L, 5_000L), spans.map { it.playedMs })
        assertTrue(spans.all { it.live && it.source == OpenSource.Subscriptions })
    }
}
