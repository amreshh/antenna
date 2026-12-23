package com.antenna.player

import android.os.SystemClock
import com.antenna.data.OpenSource
import com.antenna.data.VideoItem
import com.antenna.data.WatchHistoryStore
import com.antenna.data.WatchLogStore
import com.antenna.data.WatchSpan
import com.antenna.data.channelKey
import com.antenna.data.videoIdOf

/**
 * The stretch of watching going on in the player, for the watch log ([WatchLogStore]): it ends
 * when the video pauses, seeks or stops. Opening a video puts it in the history; one taken out
 * of it since (removed, or the history cleared) while it's still in the player leaves nothing
 * in the log either, until it's opened again.
 */
class WatchTracker(
    private val history: WatchHistoryStore,
    private val log: WatchLogStore,
    /** Milliseconds, only ever going up: what a live stream's stretches are timed by. */
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {

    /** Where the videos opened since the app started were opened from, by id. */
    private val sources = HashMap<String, OpenSource>()

    private var span: WatchSpan? = null

    /** When [span] started, by the [clock]. */
    private var startedAt = 0L

    /** Whether a stretch is going on. */
    val isWatching: Boolean get() = span != null

    /** You opened [url] from [source] (not Back to it). */
    fun opened(url: String, source: OpenSource) {
        videoIdOf(url)?.let { sources[it] = source }
    }

    /**
     * A stretch of [video] starts, at [at] in it. One still going on is dropped: [end] it first
     * to keep it. A [live] stream's is timed by the clock, wherever in it the player says it is
     * ([WatchSpan.live]).
     */
    fun start(video: VideoItem, at: Long, live: Boolean = false) {
        startedAt = clock()
        val from = if (live) 0 else at
        span = videoIdOf(video.url)?.let { WatchSpan(it, video.channelKey(), System.currentTimeMillis(), from, from, sources[it], live) }
    }

    /** The stretch so far, up to [at], kept in case the app is closed before it ends. */
    fun checkpoint(at: Long) {
        span?.takeIf(::inHistory)?.let { log.checkpoint(it.upTo(at)) }
    }

    /** The stretch ends, at [at] in the video (null when that isn't known): into the log. */
    fun end(at: Long?) {
        val s = span ?: return
        span = null
        if (inHistory(s)) log.add(s.upTo(at))
    }

    private fun WatchSpan.upTo(at: Long?) = copy(toMs = if (live) clock() - this@WatchTracker.startedAt else at ?: toMs)

    private fun inHistory(s: WatchSpan) = s.videoId in history.entries.value
}
