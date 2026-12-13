package com.antenna.player

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import androidx.annotation.OptIn
import androidx.core.graphics.withSave
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.TimeBar
import androidx.media3.ui.R.styleable as Styleable
import kotlin.math.abs
import kotlin.math.max

/**
 * Media3's seek bar with a video's chapters on it, as YouTube has them: a small gap in the bar
 * where each one starts ([setChapters]; the first, at 0:00, has none). It's the controls' seek
 * bar (layout/exo_player_control_view.xml), so Media3 sets its position and duration and
 * handles its touches as before; SponsorBlock's segments (SeekBarSegments) show on it too, gaps
 * and all. No gap is cut where the round handle is, which would notch it.
 */
@SuppressLint("PrivateResource") // the bar's own attributes, which its style (ExoStyledControls.TimeBar) sets
@OptIn(UnstableApi::class)
class ChapterTimeBar(context: Context, attrs: AttributeSet?) : DefaultTimeBar(context, attrs) {

    // Where DefaultTimeBar draws the bar, which it keeps to itself: worked out the same way,
    // from the same attributes (onLayout).
    private val barHeight: Int
    private val bottomGravity: Boolean
    private val scrubberPadding: Int
    private val handleRadius: Int
    private var paddingOff = false
    private var barLeft = 0
    private var barRight = 0
    private var barTop = 0
    private var barBottom = 0

    /** Where the chapters start, in ms. */
    private var starts = LongArray(0)
    private var duration = 0L
    private var position = 0L
    /** Where the handle is while it's being dragged, else null. */
    private var scrubbing: Long? = null
    private val gap = resources.displayMetrics.density * GAP_DP

    init {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density + 0.5f).toInt()
        val a = context.obtainStyledAttributes(attrs, Styleable.DefaultTimeBar, 0, 0)
        try {
            barHeight = a.getDimensionPixelSize(Styleable.DefaultTimeBar_bar_height, dp(4))
            bottomGravity = a.getInt(Styleable.DefaultTimeBar_bar_gravity, BAR_GRAVITY_CENTER) == BAR_GRAVITY_BOTTOM
            val enabled = a.getDimensionPixelSize(Styleable.DefaultTimeBar_scrubber_enabled_size, dp(12))
            val disabled = a.getDimensionPixelSize(Styleable.DefaultTimeBar_scrubber_disabled_size, dp(0))
            val dragged = a.getDimensionPixelSize(Styleable.DefaultTimeBar_scrubber_dragged_size, dp(16))
            val drawable = a.getDrawable(Styleable.DefaultTimeBar_scrubber_drawable)
            scrubberPadding = if (drawable != null) (drawable.minimumWidth + 1) / 2 else (max(disabled, max(enabled, dragged)) + 1) / 2
            handleRadius = if (drawable != null) (drawable.intrinsicWidth + 1) / 2 else (max(enabled, dragged) + 1) / 2
        } finally {
            a.recycle()
        }
        addListener(
            object : TimeBar.OnScrubListener {
                override fun onScrubStart(timeBar: TimeBar, position: Long) = scrubTo(position)

                override fun onScrubMove(timeBar: TimeBar, position: Long) = scrubTo(position)

                override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) = scrubTo(null)
            },
        )
    }

    /** Marks chapters starting at [startsMs] (in ms) on the bar; none for an empty array. */
    fun setChapters(startsMs: LongArray) {
        if (startsMs.contentEquals(starts)) return
        starts = startsMs
        invalidate()
    }

    private fun scrubTo(at: Long?) {
        scrubbing = at
        invalidate()
    }

    override fun setPosition(position: Long) {
        super.setPosition(position)
        this.position = position
    }

    override fun setDuration(duration: Long) {
        super.setDuration(duration)
        this.duration = duration
    }

    // DefaultTimeBar leaves out the room for the handle at the bar's ends while it's hidden
    // in the small controls, from its next layout on.
    override fun showScrubber() {
        super.showScrubber()
        paddingOff = false
    }

    override fun showScrubber(showAnimationDurationMs: Long) {
        super.showScrubber(showAnimationDurationMs)
        paddingOff = false
    }

    override fun hideScrubber(disableScrubberPadding: Boolean) {
        super.hideScrubber(disableScrubberPadding)
        paddingOff = disableScrubberPadding
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val padding = if (paddingOff) 0 else scrubberPadding
        barLeft = paddingLeft + padding
        barRight = right - left - paddingRight - padding
        barTop = if (bottomGravity) {
            bottom - top - paddingBottom - barHeight - max(padding - barHeight / 2, 0)
        } else {
            (bottom - top - barHeight) / 2
        }
        barBottom = barTop + barHeight
    }

    override fun onDraw(canvas: Canvas) {
        val gaps = chapterGaps(starts, duration, barLeft, barRight, scrubbing ?: position, handleRadius + gap)
        if (gaps.isEmpty()) {
            super.onDraw(canvas)
            return
        }
        canvas.withSave {
            for (x in gaps) clipOutRect(x - gap / 2, barTop.toFloat(), x + gap / 2, barBottom.toFloat())
            super.onDraw(this)
        }
    }

    private companion object {
        /** How wide a gap between chapters is. */
        const val GAP_DP = 2f
    }
}

/**
 * Where to cut a gap in a seek bar from [left] to [right] (px) for each of the chapters starting
 * at [starts] in a video [durationMs] long: none for the one at the start (or past the end),
 * nor within [clear] of the handle, at [handleAtMs].
 */
internal fun chapterGaps(starts: LongArray, durationMs: Long, left: Int, right: Int, handleAtMs: Long, clear: Float): List<Float> {
    if (starts.isEmpty() || durationMs <= 0 || right <= left) return emptyList()
    val width = right - left
    // Where Media3 puts the handle: whole pixels, as it does.
    val handle = left + (width * handleAtMs.coerceIn(0, durationMs) / durationMs).toInt()
    return starts.filter { it in 1 until durationMs }
        .map { left + width * it.toFloat() / durationMs }
        .filter { abs(it - handle) >= clear }
}
