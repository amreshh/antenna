package com.antenna.player

import android.annotation.SuppressLint
import android.view.View
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerControlView
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TimeBar
import com.antenna.R

/**
 * A video's chapters in the player's controls, like YouTube's: gaps between them in the seek
 * bar ([ChapterTimeBar]), and in the time pill the name of the one playing, "· Intro ›", which
 * follows the video, and the finger while it drags the seek bar's handle; a long one is cut
 * short where the buttons start (ControlsBottomBar). With chapters,
 * tapping the pill calls [onOpen] with it, to list them; without, it's just the time.
 */
@SuppressLint("PrivateResource") // the ids are part of the controls' layout, which apps may replace
@OptIn(UnstableApi::class)
internal class ControlsChapters(view: PlayerView) {
    private val bar: ChapterTimeBar? = view.findViewById(androidx.media3.ui.R.id.exo_progress)
    private val controls: PlayerControlView? = view.findViewById(androidx.media3.ui.R.id.exo_controller)
    private val pill: View? = view.findViewById(androidx.media3.ui.R.id.exo_time)
    private val name: TextView? = view.findViewById(R.id.player_chapter)

    private var chapters: List<Chapter> = emptyList()
    /** The chapter named in the pill (its index; -1 for none yet), or -2 to name it afresh. */
    private var named = -2
    private var dragging = false

    /** Tapping the time pill, with it, while the video has chapters: list them. */
    var onOpen: ((View) -> Unit)? = null

    init {
        // Media3 calls this as it moves the time on (only while the controls show).
        controls?.setProgressUpdateListener { position, _ -> if (!dragging) nameAt(position) }
        bar?.addListener(
            object : TimeBar.OnScrubListener {
                override fun onScrubStart(timeBar: TimeBar, position: Long) {
                    dragging = true
                    nameAt(position)
                }

                override fun onScrubMove(timeBar: TimeBar, position: Long) = nameAt(position)

                override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
                    dragging = false
                }
            },
        )
        val open = View.OnClickListener { pill?.let { onOpen?.invoke(it) } }
        pill?.setOnClickListener(open)
        name?.setOnClickListener(open)
        pill?.isClickable = false
        name?.isClickable = false
    }

    /** Shows [chapters] (in order; none for a video without). */
    fun show(chapters: List<Chapter>) {
        if (chapters == this.chapters) return
        this.chapters = chapters
        bar?.setChapters(LongArray(chapters.size) { chapters[it].startMs })
        val any = chapters.isNotEmpty()
        name?.visibility = if (any) View.VISIBLE else View.GONE
        name?.importantForAccessibility = if (any) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
        pill?.isClickable = any
        name?.isClickable = any
        named = -2
        nameAt(controls?.player?.currentPosition ?: 0)
    }

    private fun nameAt(position: Long) {
        if (chapters.isEmpty()) return
        val i = chapterAt(chapters, position)
        if (i == named) return
        named = i
        val name = name ?: return
        val title = chapters.getOrNull(i)?.title?.ifBlank { null }
        val chapters = name.resources.getString(R.string.player_chapters)
        name.text = name.resources.getString(R.string.player_chapter, title ?: chapters)
        name.contentDescription = title?.let { name.resources.getString(R.string.player_chapter_description, it) } ?: chapters
    }
}
