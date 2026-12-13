package com.antenna.player

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlin.math.abs

/**
 * Double-tap to seek on the player's picture, as on YouTube: a double tap on its left half goes
 * back (the player's seek-back increment, 10 seconds), on its right half forward; and while the
 * last tap was less than [CHAIN_MS] ago, each tap more goes as far again, on the side it's on.
 * [onSeek] hears of each, with the side and how far in all, for the picture to show it. The
 * controls, if they show, make way for that, as on YouTube.
 *
 * A single tap still shows or hides the controls, once it's sure it isn't the first of two (a
 * moment later, as on YouTube). Taps on the controls' buttons and seek bar are theirs, as before:
 * this only gets what they leave. Only while the controls are in use (the full-size player);
 * minimized, a tap is the sheet's, to bring it back.
 */
@SuppressLint("ClickableViewAccessibility") // a single tap still clicks the view, as TalkBack does
@OptIn(UnstableApi::class)
internal class DoubleTapSeek(
    private val view: PlayerView,
    private val onSeek: (forward: Boolean, ms: Long) -> Unit,
) : View.OnTouchListener {
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop

    /** Until when (uptime) a tap goes on seeking, after a double tap. */
    private var chainUntil = 0L
    /** This touch went down while seeking: its tap seeks further. */
    private var chained = false
    private var downX = 0f
    private var downY = 0f
    private var forward = false
    /** How far the taps since the double tap have gone, in all. */
    private var total = 0L

    private val detector = GestureDetector(
        view.context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                view.performClick()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                seek(e.x, further = false)
                return true
            }
        },
    ).apply {
        // A long press is a tap too, as it was before double taps: it shows or hides the controls.
        setIsLongpressEnabled(false)
    }

    override fun onTouch(v: View, event: MotionEvent): Boolean {
        if (!view.useController || view.player == null) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                chained = event.eventTime < chainUntil
                if (chained) {
                    downX = event.x
                    downY = event.y
                    return true
                }
            }
            MotionEvent.ACTION_UP -> if (chained) {
                chained = false
                if (abs(event.x - downX) < slop && abs(event.y - downY) < slop) seek(event.x, further = true)
                return true
            }
            MotionEvent.ACTION_CANCEL -> if (chained) {
                chained = false
                return true
            }
            else -> if (chained) return true
        }
        detector.onTouchEvent(event)
        return true
    }

    private fun seek(x: Float, further: Boolean) {
        val player = view.player ?: return
        val ahead = x >= view.width / 2f
        // Not in a live stream that can't go back, say.
        if (!player.isCommandAvailable(if (ahead) Player.COMMAND_SEEK_FORWARD else Player.COMMAND_SEEK_BACK)) return
        // A tap on the other side starts again, that way.
        if (!further || ahead != forward) total = 0
        forward = ahead
        if (ahead) player.seekForward() else player.seekBack()
        if (view.isControllerFullyVisible) view.hideController()
        total += if (ahead) player.seekForwardIncrement else player.seekBackIncrement
        chainUntil = SystemClock.uptimeMillis() + CHAIN_MS
        onSeek(ahead, total)
    }

    companion object {
        /** How long after a tap another one seeks further. */
        const val CHAIN_MS = 700L
    }
}
