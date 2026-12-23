package com.antenna.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** How often a video that stops gets fresh links by itself (RefreshLimit). */
class RefreshLimitTest {

    private val limit = RefreshLimit(max = 3, smoothMs = 60_000)
    private var now = 1_000L

    private fun play(ms: Long) {
        limit.onPlaying(true, now)
        now += ms
        limit.onPlaying(false, now)
    }

    private fun stopped() = limit.take(now)

    @Test
    fun `a video that keeps failing is given up after 3`() {
        repeat(3) { assertTrue(stopped()) }
        assertFalse(stopped())
    }

    @Test
    fun `a few seconds of playing in between don't count`() {
        repeat(3) {
            assertTrue(stopped())
            play(5_000)
        }
        assertFalse(stopped())
    }

    @Test
    fun `a long stream can stop any number of times, a minute apart`() {
        repeat(20) {
            assertTrue(stopped())
            play(60_000)
        }
    }

    @Test
    fun `a minute in pieces is a minute, but waiting isn't playing`() {
        repeat(3) { stopped() }
        play(30_000)
        now += 600_000 // paused
        play(20_000)
        assertFalse(stopped())
        limit.reset()
        repeat(3) { stopped() }
        play(30_000)
        play(30_000)
        assertTrue(stopped())
    }

    @Test
    fun `the error comes while it still counts as playing`() {
        repeat(3) { stopped() }
        limit.onPlaying(true, now)
        now += 90_000
        assertTrue(stopped())
        limit.onPlaying(false, now + 10) // the player says so only after the error
        repeat(2) { assertTrue(stopped()) }
        assertFalse(stopped())
    }

    @Test
    fun `trying again starts over`() {
        repeat(4) { stopped() }
        limit.reset()
        assertTrue(stopped())
    }
}
