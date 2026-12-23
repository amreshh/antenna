package com.antenna.player

/**
 * How often a video that stops gets fresh links by itself: [max] times in a row, so one that
 * can't play isn't fetched for ever. Once it has played for [smoothMs] since the last ones they
 * did help, and it starts counting again: a long stream can stop any number of times. Times
 * are of a clock that keeps going (SystemClock.elapsedRealtime).
 */
internal class RefreshLimit(private val max: Int = 3, private val smoothMs: Long = 60_000) {

    private var used = 0

    /** How long it played since the last fresh links, up to [playingSince] if it's playing. */
    private var playedMs = 0L
    private var playingSince: Long? = null

    fun onPlaying(playing: Boolean, now: Long) {
        playingSince?.let { playedMs += now - it }
        playingSince = if (playing) now else null
    }

    /** The video stopped with an error: whether to get fresh links for it, which counts as one. */
    fun take(now: Long): Boolean {
        onPlaying(false, now)
        if (playedMs >= smoothMs) used = 0
        playedMs = 0
        if (used >= max) return false
        used++
        return true
    }

    /** Another video, or you asked to try again. */
    fun reset() {
        used = 0
        playedMs = 0
    }
}
