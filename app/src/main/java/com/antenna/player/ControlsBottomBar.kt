package com.antenna.player

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.isGone
import androidx.media3.ui.R as Media3R

/**
 * The bar along the bottom of the player's controls (layout/exo_player_control_view.xml): the
 * time pill on the left and the buttons' pill on the right, as in a FrameLayout, except that
 * the time pill only gets the room the buttons leave it, less a gap. So a chapter's long name
 * in it (ControlsChapters) is cut short, "· A long chapt… ›", rather than running under ⚙.
 */
@SuppressLint("PrivateResource") // Media3's ids for the controls' views, which its layout uses
internal class ControlsBottomBar(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    private val gap = (GAP_DP * resources.displayMetrics.density).toInt()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val time = findViewById<View>(Media3R.id.exo_time) ?: return
        val buttons = findViewById<View>(Media3R.id.exo_basic_controls)
        if (time.isGone) return
        val taken = if (buttons != null && !buttons.isGone) buttons.measuredWidth + gap else 0
        val room = (measuredWidth - paddingLeft - paddingRight - taken).coerceAtLeast(0)
        if (time.measuredWidth > room) {
            time.measure(
                MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(time.measuredHeight, MeasureSpec.EXACTLY),
            )
        }
    }

    private companion object {
        /** The least room between the time pill and the buttons'. */
        const val GAP_DP = 8
    }
}
