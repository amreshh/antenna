package com.antenna.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.abs

/** Taps that seek (DoubleTapSeek): which way, how far in all, and when the last was (each tap a new one). */
@Immutable
internal data class SeekTaps(val forward: Boolean, val ms: Long, val at: Long)

/**
 * What double-tapping the video does, over it, like YouTube's: on the side tapped, a half-round
 * shade (dark, like the controls' pills, so the white on it reads on a bright picture too)
 * with arrows rippling that way, and "10 seconds" (more as taps add up). It
 * fades out a moment after the last tap ([onDone] then lets go of [taps]). It doesn't take
 * touches: the next tap goes to the video, to seek further.
 */
@Composable
internal fun SeekFeedback(taps: SeekTaps?, onDone: () -> Unit, modifier: Modifier = Modifier) {
    // The last taps, kept while it fades out.
    var last by remember { mutableStateOf<SeekTaps?>(null) }
    val alpha by animateFloatAsState(
        if (taps != null) 1f else 0f,
        tween(if (taps != null) 100 else 350),
        label = "seek feedback",
        finishedListener = { if (it == 0f) last = null },
    )
    LaunchedEffect(taps) {
        if (taps != null) {
            last = taps
            delay(SEEK_FEEDBACK_MS)
            onDone()
        }
    }
    val seen = taps ?: last ?: return
    Box(modifier.fillMaxSize().clipToBounds().graphicsLayer { this.alpha = alpha }) {
        // A circle much taller than the picture, its middle past the picture's edge: its curve faces the middle.
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.height * 1.1f
            val edge = size.width * SIDE_SHARE
            val x = if (seen.forward) size.width - edge + radius else edge - radius
            drawCircle(Color.Black.copy(alpha = 0.3f), radius, Offset(x, size.height / 2))
        }
        Column(
            Modifier.align(if (seen.forward) Alignment.CenterEnd else Alignment.CenterStart).fillMaxWidth(SIDE_SHARE),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SeekArrows(seen.forward)
            Text(
                secondsLabel(seen.ms),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    shadow = Shadow(Color.Black.copy(alpha = 0.5f), Offset(0f, 1f), blurRadius = 6f),
                ),
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/** Three arrows pointing the way it seeks, lighting up one after the other that way. */
@Composable
private fun SeekArrows(forward: Boolean) {
    val phase by rememberInfiniteTransition(label = "seek arrows").animateFloat(
        0f,
        3f,
        infiniteRepeatable(tween(750, easing = LinearEasing), RepeatMode.Restart),
        label = "seek arrows phase",
    )
    Row(Modifier.graphicsLayer { scaleX = if (forward) 1f else -1f }, horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
        repeat(3) { i ->
            // Brightest the one the ripple is at, dimmer behind it.
            val lit = 1f - (abs(phase - i - 0.5f) / 1.5f).coerceIn(0f, 1f)
            Icon(
                Icons.Default.PlayArrow,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.35f + 0.65f * lit),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** "10 seconds", "1 second". */
internal fun secondsLabel(ms: Long): String {
    val seconds = ms / 1000
    return if (seconds == 1L) "1 second" else "$seconds seconds"
}

/** How much of the picture's width a side's wash covers. */
private const val SIDE_SHARE = 0.42f

/** How long it shows after the last tap, a little more than a tap has to seek further. */
private const val SEEK_FEEDBACK_MS = 800L
