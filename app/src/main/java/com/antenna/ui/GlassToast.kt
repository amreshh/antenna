package com.antenna.ui

import android.app.Dialog
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
import android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.antenna.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The app's toasts, in frosted glass like its dialogs and menus: Android draws its own toasts
 * itself, in grey, and an app can't change how they look. A short message in a pill near the
 * bottom, for a moment; a new one takes the place of the one showing. [GlassToastHost] shows
 * them.
 */
internal object GlassToast {
    /** A message, and for how long it shows. Not a data class: the same message twice shows twice. */
    class Message(val text: String, val millis: Long)

    val showing = MutableStateFlow<Message?>(null)

    /** Shows [text] for 2 seconds, or 3.5 when it's [long], as long as Android's toasts. */
    fun show(text: String, long: Boolean = false) {
        showing.value = Message(text, if (long) 3_500L else 2_000L)
    }
}

/** Between a toast and the dock under it. */
private val ToastGap = 12.dp

/** How far above Android's navigation bar a toast sits where the dock is: just over it. */
internal val ToastOverDock = DockReach + ToastGap

/** How far above Android's navigation bar a toast sits where nothing's in its way (the player). */
internal val ToastLow = 24.dp

/** Half a toast's height when it's one line: a pill. */
private val ToastCorner = 24.dp
private val ToastShape = RoundedCornerShape(ToastCorner)

/** As the menus: less than the dialogs' 30 dp, as it's small. */
private val ToastBlur = 24.dp

/**
 * Shows [GlassToast]'s messages, [lift] above Android's navigation bar: [ToastOverDock] where
 * the dock is, [ToastLow] where the player covers it.
 */
@Composable
internal fun GlassToastHost(lift: Dp) {
    val message = GlassToast.showing.collectAsState().value
    // TalkBack reads it out from here, in the app's window: a window that takes no touches, as
    // the toast's, is left out of what TalkBack sees. It's drawn in the toast's window.
    Box(Modifier.size(1.dp).semantics { liveRegion = LiveRegionMode.Polite; message?.let { contentDescription = it.text } })
    if (message == null) return
    LaunchedEffect(message) {
        delay(message.millis)
        GlassToast.showing.compareAndSet(message, null)
    }
    GlassToastWindow(lift) {
        Text(message.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
    }
}

/**
 * A snackbar, a message with an action (For you's Undo), as a glass toast that takes a tap:
 * over the dock, like the toasts.
 */
@Composable
internal fun GlassSnackbar(data: SnackbarData) {
    GlassToastWindow(ToastOverDock, touchable = true) {
        Row(Modifier.padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(data.visuals.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 14.dp))
            data.visuals.actionLabel?.let { label ->
                TextButton(onClick = data::performAction, modifier = Modifier.padding(start = 8.dp)) { Text(label) }
            }
        }
    }
}

/**
 * A toast's window, in the middle, [lift] above Android's navigation bar: [content] on the
 * frosted glass of the app's dialogs and menus, a pill around one line. It's a window of its
 * own, as a dialog's, so that Android blurs what's behind it (a video too), but one that never
 * takes the focus: taking it, even for a moment as Compose's dialogs do when they open, would
 * bring back Android's bars over a video playing full screen, or close the keyboard. Taps go
 * through it to what's under it, unless it's [touchable] (a snackbar's action).
 */
@Composable
private fun GlassToastWindow(lift: Dp, touchable: Boolean = false, content: @Composable () -> Unit) {
    val host = LocalView.current
    val parent = rememberCompositionContext()
    val current by rememberUpdatedState(content)
    val density = LocalDensity.current
    val y = with(density) { lift.roundToPx() }
    val dialog = remember(host) {
        // See-through (the theme), as Android blurs only behind a window that is.
        Dialog(ContextThemeWrapper(host.context, R.style.GlassToastWindow)).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setCancelable(false)
            setCanceledOnTouchOutside(false)
            val window = checkNotNull(window)
            // Clear, with the glass's rounded corners, which the blur takes from it.
            window.setBackgroundDrawable(
                GradientDrawable().apply {
                    setColor(android.graphics.Color.TRANSPARENT)
                    cornerRadius = with(density) { ToastCorner.toPx() }
                },
            )
            setContentView(
                ComposeView(context).apply {
                    setViewTreeLifecycleOwner(host.findViewTreeLifecycleOwner())
                    setViewTreeViewModelStoreOwner(host.findViewTreeViewModelStoreOwner())
                    setViewTreeSavedStateRegistryOwner(host.findViewTreeSavedStateRegistryOwner())
                    setParentCompositionContext(parent)
                    setContent { ToastGlass(current) }
                },
            )
            window.setLayout(WRAP_CONTENT, WRAP_CONTENT)
            window.setFormat(PixelFormat.TRANSLUCENT)
            window.clearFlags(FLAG_DIM_BEHIND)
            window.addFlags(FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCH_MODAL or (if (touchable) 0 else FLAG_NOT_TOUCHABLE))
            window.setBackgroundBlurRadius(with(density) { ToastBlur.roundToPx() })
            window.attributes = window.attributes.apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                this.y = y
                // Fading in and out, the blur too, as Android's toasts.
                windowAnimations = android.R.style.Animation_Toast
            }
        }
    }
    DisposableEffect(dialog) {
        dialog.show()
        onDispose { dialog.dismiss() }
    }
    SideEffect {
        val window = dialog.window ?: return@SideEffect
        if (window.attributes.y != y) window.attributes = window.attributes.apply { this.y = y }
    }
}

/** A toast's glass, around [content]: the frost of the dialogs and menus, nearly solid where there's no blur. */
@Composable
private fun ToastGlass(content: @Composable () -> Unit) {
    RoundBlurCorners()
    Box(Modifier.frost(ToastShape, frostColors(windowBlurOn()))) { content() }
}
