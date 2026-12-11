package com.antenna.ui

import android.annotation.SuppressLint
import android.graphics.Insets
import android.view.Gravity
import android.view.WindowInsetsController
import android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

// The app's menus, in frosted glass like its dialogs. Each is a window of its own, as a dialog
// is, so that the system blurs what's behind it: Compose's popups can only blur the whole screen.

/** Where a menu's window goes: its gravity and offsets, and how tall it may be ([room]), in pixels. */
internal data class MenuPlace(val gravity: Int, val x: Int, val y: Int, val room: Int)

private val GlassMenuShape = RoundedCornerShape(16.dp)

/** Less than the dialogs' 30 dp: a menu is small. */
private val GlassMenuBlur = 24.dp

/** Between a menu and the window's sides, or Android's bars. */
private val GlassMenuMargin = 8.dp

/**
 * A dropdown menu in frosted glass, in place of Material's: [content] (Material's
 * DropdownMenuItems) on the dialogs' glass, under the layout it's in (its button, in a Box with
 * it, as with Material's), or above it when it doesn't fit under it. Tapping outside it, or
 * Back, calls [onDismissRequest].
 */
@Composable
internal fun GlassMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    if (expanded) {
        // Where it opens from: the layout this is in, known once this has been placed, a frame
        // on. Nothing is there while it's closed, as there's one on every video.
        var anchor by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Layout(Modifier.onPlaced { anchor = it.parentLayoutCoordinates }) { _, _ -> layout(0, 0) {} }
        anchor?.takeIf { it.isAttached }?.let { GlassMenuWindow(it, onDismissRequest, content) }
    }
}

/** [GlassMenu], open from [button]: it shows once it knows how big it is, and so where it goes. */
@Composable
private fun GlassMenuWindow(button: LayoutCoordinates, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // In the pixels of the app's window, which a menu's window is placed in: from the screen's,
    // as the button may be in a dialog's window (the cleanup's).
    val app = LocalActivity.current?.window?.decorView ?: return
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val origin = IntArray(2).also(app::getLocationOnScreen)
    val anchor = IntRect(button.positionOnScreen().round() - IntOffset(origin[0], origin[1]), button.size)
    // Where it may go: inside Android's bars.
    val bars = app.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars()) ?: Insets.NONE
    val margin = with(density) { GlassMenuMargin.roundToPx() }
    val area = IntRect(bars.left + margin, bars.top + margin, app.width - bars.right - margin, app.height - bars.bottom - margin)
    // No taller than the room on the roomier side of the button, where it then goes.
    val room = maxOf(area.bottom - anchor.bottom, anchor.top - area.top, 0)
    var size by remember { mutableStateOf<IntSize?>(null) }
    val place = size?.let { dropdownPlace(anchor, it, area, IntSize(app.width, app.height), rtl) }
    MenuWindow(place, GlassMenuShape, GlassMenuBlur, onDismiss) { blurred ->
        Column(
            Modifier
                .onSizeChanged { size = it }
                .heightIn(max = with(density) { room.toDp() })
                .frost(GlassMenuShape, frostColors(blurred))
                .clip(GlassMenuShape)
                .padding(vertical = 8.dp)
                .width(IntrinsicSize.Max)
                .verticalScroll(rememberScrollState()),
            content = content,
        )
    }
}

/**
 * Where a dropdown menu [size] big goes, like Material's: under [anchor], starting where the
 * anchor starts, or else ending where it ends, or else at the end of [area], where it may go
 * (inside Android's bars). Above the anchor when it doesn't fit under it: it's never taller
 * than the room on the roomier side (it scrolls), so then it fits above. The offsets are from
 * the edges of the [window].
 *
 * LEFT, not START: [MenuPlace.x] is from the window's left edge, where the anchor's bounds are
 * measured from, in either direction of text; START would measure it from the right.
 */
@SuppressLint("RtlHardcoded")
internal fun dropdownPlace(anchor: IntRect, size: IntSize, area: IntRect, window: IntSize, rtl: Boolean = false): MenuPlace {
    val fromStart = if (rtl) anchor.right - size.width else anchor.left
    val fromEnd = if (rtl) anchor.left else anchor.right - size.width
    val x = listOf(fromStart, fromEnd).firstOrNull { it >= area.left && it + size.width <= area.right }
        ?: if (rtl) area.left else (area.right - size.width).coerceAtLeast(area.left)
    val below = area.bottom - anchor.bottom
    return if (size.height <= below) {
        MenuPlace(Gravity.TOP or Gravity.LEFT, x, anchor.bottom, below)
    } else {
        MenuPlace(Gravity.BOTTOM or Gravity.LEFT, x, window.height - anchor.top, (anchor.top - area.top).coerceAtLeast(0))
    }
}

/**
 * A menu's window, where [place] says, in [shape]: nothing shows until [place] is known. It's a
 * window of its own (a dialog's) so that the system can blur what's behind it, by [blur]: a
 * popup's window can only blur the whole screen, and a video, which the app can't blur itself,
 * is drawn on a surface of its own, under the app's window. [content] gets whether it's
 * blurred. Tapping outside it, or Back, calls [onDismiss].
 */
@Composable
internal fun MenuWindow(
    place: MenuPlace?,
    shape: Shape,
    blur: Dp,
    onDismiss: () -> Unit,
    content: @Composable (blurred: Boolean) -> Unit,
) {
    val host = LocalView.current.rootView
    // In fullscreen the system bars are hidden. The menu's window has the focus, so it decides
    // whether they show: it keeps them hidden too.
    val barsHidden = remember(host) { host.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.statusBars()) == false }
    // Android puts a new dialog's window in the middle, and it gets to its place a frame later:
    // until then it shows nothing, not even the blur.
    var placed by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            // placed in the whole window's pixels, like the anchor
            decorFitsSystemWindows = false,
            backgroundBlurRadius = if (placed) blur else Dp.Unspecified,
            // the blur takes the menu's rounded corners
            windowShape = shape,
            // no dimming: it's a menu (and the video plays on around the player's)
            scrimAlpha = 0f,
        ),
    ) {
        val window = (LocalView.current.parent as DialogWindowProvider).window
        SideEffect {
            if (barsHidden) {
                window.insetsController?.run {
                    systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(android.view.WindowInsets.Type.systemBars())
                }
            }
            val attrs = window.attributes
            // There at once, like a popup, and from the first frame on: a dialog's window fades
            // in where Android first puts it, in the middle, and stays there until the fade is
            // over, even when it's been moved meanwhile. And with no dim, not even a clear one
            // (scrimAlpha 0): Android takes the status bar to be dimmed then, and turns its
            // icons white, nearly invisible on a light page.
            if (attrs.windowAnimations != 0 || attrs.flags and FLAG_DIM_BEHIND != 0) {
                attrs.windowAnimations = 0
                attrs.flags = attrs.flags and FLAG_DIM_BEHIND.inv()
                window.attributes = attrs
            }
            if (place == null) return@SideEffect
            if (!placed || attrs.gravity != place.gravity || attrs.x != place.x || attrs.y != place.y) {
                attrs.gravity = place.gravity
                attrs.x = place.x
                attrs.y = place.y
                window.attributes = attrs
            }
            placed = true
        }
        RoundBlurCorners()
        Box(Modifier.alpha(if (placed) 1f else 0f)) {
            content(windowBlurOn())
        }
    }
}
