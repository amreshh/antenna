package com.antenna.player

import org.schabi.newpipe.extractor.stream.StreamSegment

/**
 * A chapter of a video, as its creator marked it on YouTube: where it starts, its title, and a
 * picture from it (null when YouTube gives none).
 */
data class Chapter(val startMs: Long, val title: String, val thumbnailUrl: String?)

/**
 * A video's chapters from YouTube's ([StreamSegment]s, which NewPipe reads from the video's page
 * with the rest of its details, so they cost no request of their own): in order, one to a
 * start, none at or past [durationMs] (when it's known), titles trimmed. None when there would
 * be fewer than two: one chapter is just the video.
 */
fun chaptersOf(segments: List<StreamSegment>, durationMs: Long): List<Chapter> {
    val chapters = segments
        .map { Chapter(it.startTimeSeconds * 1000L, it.title.orEmpty().trim(), it.previewUrl?.takeIf(String::isNotBlank)) }
        .filter { it.startMs >= 0 && (durationMs <= 0 || it.startMs < durationMs) }
        .sortedBy { it.startMs }
        .distinctBy { it.startMs }
    return if (chapters.size < 2) emptyList() else chapters
}

/** Which of [chapters] (in order) [positionMs] is in: the last to start at or before it; -1 before the first, or with none. */
fun chapterAt(chapters: List<Chapter>, positionMs: Long): Int {
    var low = 0
    var high = chapters.size - 1
    var found = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (chapters[mid].startMs <= positionMs) {
            found = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return found
}
