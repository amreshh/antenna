package com.antenna.ui

import android.view.Gravity
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where a dropdown menu (⋮, the channel order) goes: under its button, like Material's, else above it. */
class GlassMenuTest {

    private val tablet = IntSize(2560, 1600)

    /** Inside the status bar (72) and the taskbar (96), 16 in. */
    private val area = IntRect(left = 16, top = 72 + 16, right = 2560 - 16, bottom = 1600 - 96 - 16)
    private val menu = IntSize(500, 300)

    @Test
    fun `it opens under the button, its left edge at the button's`() {
        val dots = IntRect(left = 1000, top = 600, right = 1100, bottom = 700)
        val place = dropdownPlace(dots, menu, area, tablet)
        assertEquals(Gravity.TOP or Gravity.LEFT, place.gravity)
        assertEquals(1000, place.x)
        assertEquals(700, place.y)
        assertEquals(area.bottom - 700, place.room)
    }

    @Test
    fun `near the right side it ends where the button ends`() {
        val dots = IntRect(left = 2400, top = 600, right = 2500, bottom = 700)
        assertEquals(2500 - menu.width, dropdownPlace(dots, menu, area, tablet).x)
    }

    @Test
    fun `when it fits neither way it goes against the end of its room`() {
        val wide = IntSize(2200, 300)
        val dots = IntRect(left = 1000, top = 600, right = 1100, bottom = 700)
        assertEquals(area.right - wide.width, dropdownPlace(dots, wide, area, tablet).x)
    }

    @Test
    fun `it opens above the button when it doesn't fit under it`() {
        // ⋮ on a video at the bottom of the screen: 200 under it, before the taskbar.
        val dots = IntRect(left = 1000, top = 1188, right = 1100, bottom = 1288)
        val place = dropdownPlace(dots, menu, area, tablet)
        assertEquals(Gravity.BOTTOM or Gravity.LEFT, place.gravity)
        assertEquals(tablet.height - dots.top, place.y) // from the bottom: its bottom at the button's top
        assertEquals(dots.top - area.top, place.room)
    }

    @Test
    fun `it opens under the button when it just fits there`() {
        val dots = IntRect(left = 1000, top = 1088, right = 1100, bottom = area.bottom - menu.height)
        assertEquals(Gravity.TOP or Gravity.LEFT, dropdownPlace(dots, menu, area, tablet).gravity)
    }

    @Test
    fun `right to left, it lines up the right edges first`() {
        val dots = IntRect(left = 1000, top = 600, right = 1100, bottom = 700)
        assertEquals(1100 - menu.width, dropdownPlace(dots, menu, area, tablet, rtl = true).x)
        val nearLeft = IntRect(left = 100, top = 600, right = 200, bottom = 700)
        assertEquals(100, dropdownPlace(nearLeft, menu, area, tablet, rtl = true).x)
    }
}
