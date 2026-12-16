package com.antenna.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** A channel's description, on one line under its name. */
class ChannelAboutTest {

    @Test
    fun `a description goes on one line`() {
        assertEquals("Finance and economics. New videos every Friday.", oneLine("  Finance and economics.\n\nNew videos   every Friday.\n"))
        assertEquals("", oneLine(" \n\t "))
    }
}
