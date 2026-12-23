package com.antenna.player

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
class WatchTracker(private val history: WatchHistoryStore, private val log: WatchLogStore) {

    /** Where the videos opened since the app started were opened from, by id. */
    private val sources = HashMap<String, OpenSource>()

    private var span: WatchSpan? = null

    /** Whether a stretch is going on. */
    val isWatching: Boolean get() = span != null

    /** You opened [url] from [source] (not Back to it). */
    fun opened(url: String, source: OpenSource) {
        videoIdOf(url)?.let { sources[it] = source }
    }

    /** A stretch of [video] starts, at [at] in it. One still going on is dropped: [end] it first to keep it. */
    fun start(video: VideoItem, at: Long) {
        span = videoIdOf(video.url)?.let { WatchSpan(it, video.channelKey(), System.currentTimeMillis(), at, at, sources[it]) }
    }

    /** The stretch so far, up to [at], kept in case the app is closed before it ends. */
    fun checkpoint(at: Long) {
        span?.takeIf(::inHistory)?.let { log.checkpoint(it.copy(toMs = at)) }
    }

    /** The stretch ends, at [at] in the video (null when that isn't known): into the log. */
    fun end(at: Long?) {
        val s = span ?: return
        span = null
        if (inHistory(s)) log.add(s.copy(toMs = at ?: s.toMs))
    }

    private fun inHistory(s: WatchSpan) = s.videoId in history.entries.value
}
