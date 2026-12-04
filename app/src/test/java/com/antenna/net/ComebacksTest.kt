package com.antenna.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the device counts as come (back) online, from Android's default-network callbacks. */
class ComebacksTest {

    private val wifi = "wifi"
    private val mobile = "mobile"

    /** Wi-Fi up and checked, as Android reports it when the app starts with a connection. */
    private fun online() = Comebacks().apply {
        available(wifi)
        checked(wifi, validated = true)
    }

    @Test
    fun `a network becoming the default, then reaching the internet, are each a comeback`() {
        val c = Comebacks()
        assertTrue(c.available(wifi))
        assertFalse(c.checked(wifi, validated = false))
        assertTrue(c.checked(wifi, validated = true))
    }

    @Test
    fun `changes to a network that's already online aren't`() {
        val c = online()
        assertFalse(c.checked(wifi, validated = true)) // signal strength and the like
        assertFalse(c.available(wifi))
    }

    @Test
    fun `Wi-Fi dropping and coming back is`() {
        val c = online()
        c.lost(wifi)
        assertTrue(c.available(wifi))
        assertTrue(c.checked(wifi, validated = true))
    }

    @Test
    fun `losing the internet and getting it back on the same network is`() {
        val c = online()
        assertFalse(c.checked(wifi, validated = false))
        assertTrue(c.checked(wifi, validated = true))
    }

    @Test
    fun `another network taking over is`() {
        val c = online()
        assertTrue(c.available(mobile))
        assertTrue(c.checked(mobile, validated = true))
    }

    @Test
    fun `callbacks for a network that isn't the default don't count`() {
        val c = online()
        c.available(mobile)
        c.checked(mobile, validated = true)
        assertFalse(c.checked(wifi, validated = true))
        c.lost(wifi) // the old one going doesn't take the new one with it
        assertFalse(c.checked(mobile, validated = true))
    }
}
