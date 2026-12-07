package com.antenna.ui

import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import java.util.function.Consumer

/**
 * The app's dialogs, as frosted glass rather than Material's flat grey: what's behind the card
 * shows through it, blurred, under the page's own colour and a white frost (strongest at the
 * top), inside a light rim. The blur is the system's, only behind the card: its window is the
 * card's size, as the app's dialog theme sets no minimum width. Where there's no blur (battery
 * saver, a phone that can't) the card is nearly solid, so its text stays readable over busy
 * thumbnails.
 */
@Composable
internal fun FrostedDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
) {
    val shape = AlertDialogDefaults.shape
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            RoundBlurCorners()
            confirmButton()
        },
        modifier = Modifier.frost(shape, frostColors(windowBlurOn())),
        dismissButton = dismissButton,
        title = title,
        text = text,
        shape = shape,
        containerColor = Color.Transparent,
        titleContentColor = colors.onSurface,
        textContentColor = colors.onSurface,
        tonalElevation = 0.dp,
        properties = DialogProperties(
            // About 30 dp is a frosted look (Compose's own advice); more costs the GPU a lot.
            backgroundBlurRadius = 30.dp,
            // The blur takes the window's shape: the card's rounded corners, not a rectangle.
            windowShape = shape,
            // Lighter than the usual 0.6, so the colours behind still come through the glass.
            scrimAlpha = 0.35f,
        ),
    )
}

/**
 * The frost on the app's dialogs and menus, over the blur behind their windows: the page's own
 * colour, see-through ([tint]: just dark enough, in dark mode, for white text over a bright
 * thumbnail; more, and the colours behind turn to grey), a white [sheen], strongest at the top,
 * and a light [rim].
 */
@Immutable
internal class Frost(val tint: Color, val sheen: Brush, val rim: Color)

/**
 * The [Frost] for now: nearly solid where there's no blur ([blurred] false), so the text on it
 * stays readable over busy thumbnails.
 */
@Composable
internal fun frostColors(blurred: Boolean): Frost {
    val dark = isSystemInDarkTheme()
    return Frost(
        tint = MaterialTheme.colorScheme.surface.copy(alpha = if (!blurred) 0.94f else if (dark) 0.3f else 0.5f),
        sheen = Brush.verticalGradient(
            listOf(Color.White.copy(alpha = if (dark) 0.08f else 0.4f), Color.White.copy(alpha = if (dark) 0.03f else 0.2f)),
        ),
        rim = Color.White.copy(alpha = if (dark) 0.14f else 0.6f),
    )
}

/** [frost] in [shape], over the blur behind a window of its own (a dialog, a menu). */
internal fun Modifier.frost(shape: Shape, frost: Frost): Modifier =
    background(frost.tint, shape).background(frost.sheen, shape).border(1.dp, frost.rim, shape)

/**
 * Keeps the blur's corners rounded, working around Compose 1.13. Android takes the corners
 * from the window's background just before each frame. Compose gives the window a new
 * background each time the dialog updates, but the background only gets its size once drawn,
 * so the frame after an update gets square corners. Those stay, because a still dialog doesn't
 * draw again. When that happens, this asks for one more frame. Called from inside the dialog,
 * where the view is the dialog window's, not the screen's.
 */
@Composable
internal fun RoundBlurCorners() {
    val root = LocalView.current.rootView
    DisposableEffect(root) {
        val observer = root.viewTreeObserver
        val listener = ViewTreeObserver.OnPreDrawListener {
            // A background that hasn't been drawn has no size yet, so no rounded outline.
            if (root.background?.bounds?.isEmpty == true) root.post { root.invalidate() }
            true
        }
        observer.addOnPreDrawListener(listener)
        onDispose { if (observer.isAlive) observer.removeOnPreDrawListener(listener) }
    }
}

/**
 * Whether windows can blur what's behind them, now: on a device that can, while the system
 * allows it (not in battery saver, say). Follows it when that changes.
 */
@Composable
internal fun windowBlurOn(): Boolean {
    val context = LocalContext.current
    val windows = remember(context) { context.getSystemService(WindowManager::class.java) }
    var on by remember(windows) { mutableStateOf(windows.isCrossWindowBlurEnabled) }
    DisposableEffect(windows) {
        // Also called straight away, with how it is now.
        val listener = Consumer<Boolean> { on = it }
        windows.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
        onDispose { windows.removeCrossWindowBlurEnabledListener(listener) }
    }
    return on
}
