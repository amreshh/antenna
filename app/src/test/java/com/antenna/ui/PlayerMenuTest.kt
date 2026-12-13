package com.antenna.ui

import android.view.Gravity
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the player's menus go (⚙, the chapters): above their button when they fit, else on the side with more room. */
class PlayerMenuTest {

    private val tablet = IntSize(2560, 1600)
    private val phone = IntSize(1080, 2400)
    private val gap = 16
    private val width = 480

    @Test
    fun `it opens above the button, its right edge lined up with the button's`() {
        val gear = IntRect(left = 1530, top = 960, right = 1630, bottom = 1060)
        val place = menuPlace(gear, tablet, height = 300, width = width, gap = gap)
        assertEquals(Gravity.BOTTOM or Gravity.LEFT, place.gravity)
        assertEquals(1630 - width, place.x)
        assertEquals(tablet.height - gear.top + gap, place.y) // from the bottom: just above the button
        assertEquals(gear.top - gap * 2, place.room)
    }

    @Test
    fun `it opens below when it doesn't fit above and there's more room below`() {
        // A phone's player at the top of the screen: little room above its ⚙.
        val gear = IntRect(left = 900, top = 520, right = 1000, bottom = 620)
        val place = menuPlace(gear, phone, height = 900, width = width, gap = gap)
        assertEquals(Gravity.TOP or Gravity.LEFT, place.gravity)
        assertEquals(gear.bottom + gap, place.y)
        assertEquals(phone.height - gear.bottom - gap * 2, place.room)
    }

    @Test
    fun `when it fits on neither side it goes where there's more room and scrolls`() {
        val gear = IntRect(left = 900, top = 1300, right = 1000, bottom = 1400)
        val place = menuPlace(gear, phone, height = 2000, width = width, gap = gap)
        assertEquals(Gravity.BOTTOM or Gravity.LEFT, place.gravity) // 1268 above beats 968 below
        assertEquals(gear.top - gap * 2, place.room)
    }

    @Test
    fun `the chapters open from the time pill, their left edges lined up`() {
        val pill = IntRect(left = 40, top = 960, right = 420, bottom = 1060)
        val place = menuPlace(pill, tablet, height = 300, width = width, gap = gap, alignLeft = true)
        assertEquals(Gravity.BOTTOM or Gravity.LEFT, place.gravity)
        assertEquals(40, place.x)
        // Not past the window's right edge, with a pill near it.
        val far = IntRect(left = 2300, top = 960, right = 2500, bottom = 1060)
        assertEquals(tablet.width - width - gap, menuPlace(far, tablet, height = 300, width = width, gap = gap, alignLeft = true).x)
    }

    @Test
    fun `it stays inside Android's bars`() {
        // A phone's player at the top: Android's status bar above it, its navigation bar at the bottom.
        val bars = IntRect(left = 0, top = 63, right = phone.width, bottom = phone.height - 63)
        val pill = IntRect(left = 21, top = 560, right = 600, bottom = 660)
        val place = menuPlace(pill, phone, height = 2000, width = width, gap = gap, alignLeft = true, area = bars)
        assertEquals(Gravity.TOP or Gravity.LEFT, place.gravity)
        assertEquals(bars.bottom - pill.bottom - gap * 2, place.room) // not under the navigation bar
        // Above, not under the status bar; and with a bar on the left (a phone on its side), right of it.
        val side = IntRect(left = 130, top = 0, right = tablet.width, bottom = tablet.height)
        val gear = IntRect(left = 100, top = 960, right = 200, bottom = 1060)
        val above = menuPlace(gear, tablet, height = 300, width = width, gap = gap, area = side)
        assertEquals(side.left + gap, above.x)
        assertEquals(gear.top - gap * 2, above.room)
    }

    @Test
    fun `it stays on the screen beside a button at its edge`() {
        val nearLeft = IntRect(left = 0, top = 960, right = 100, bottom = 1060)
        assertEquals(gap, menuPlace(nearLeft, tablet, height = 300, width = width, gap = gap).x)
        val pastRight = IntRect(left = 2500, top = 960, right = 2600, bottom = 1060)
        assertEquals(tablet.width - width - gap, menuPlace(pastRight, tablet, height = 300, width = width, gap = gap).x)
    }
}
