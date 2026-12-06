package com.antenna.ui

import android.view.Gravity
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the player's ⚙ menu goes: above its button when it fits, else on the side with more room. */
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
    fun `it stays on the screen beside a button at its edge`() {
        val nearLeft = IntRect(left = 0, top = 960, right = 100, bottom = 1060)
        assertEquals(gap, menuPlace(nearLeft, tablet, height = 300, width = width, gap = gap).x)
        val pastRight = IntRect(left = 2500, top = 960, right = 2600, bottom = 1060)
        assertEquals(tablet.width - width - gap, menuPlace(pastRight, tablet, height = 300, width = width, gap = gap).x)
    }
}
