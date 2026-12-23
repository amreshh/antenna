package com.antenna.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Where you opened a video from. */
enum class OpenSource { ForYou, Subscriptions, WatchLater, History, Search, Channel, Playlist, UpNext, Link }

/**
 * One stretch of watching: from where a video started playing to where it stopped (a pause,
 * a seek, a SponsorBlock skip, another video). Unlike the history, which keeps how far into
 * each video you got and when you last opened it, these add up to what you actually played,
 * and when: rewatches count, skipped parts don't.
 */
data class WatchSpan(
    val videoId: String,
    /** Its video's channel ([channelKey]). */
    val channel: String,
    /** When it started playing. */
    val startedAt: Long,
    /** The part of the video it played. */
    val fromMs: Long,
    val toMs: Long,
    /** Where the video was opened from; null when that isn't known (reopened after Android closed the app). */
    val source: OpenSource?,
    /**
     * Of a live stream: [fromMs] to [toMs] is how long it played, not where in it. (The player's
     * position in one counts from the start of what it can go back to, which moves along with it.)
     */
    val live: Boolean = false,
) {
    val playedMs: Long get() = (toMs - fromMs).coerceAtLeast(0)
}

/**
 * Every stretch of watching (WatchSpan), on the phone, in two files in the app's files:
 * the stretches so far, one line each, only ever added to; and the one playing now, saved
 * every few seconds, so a crash loses at most those seconds (it's added when the app next
 * starts). Kept for [KEEP_DAYS]. Removing a video from the history removes its stretches
 * ([remove]), clearing the history clears them all ([clear]).
 *
 * A log that's there but can't be read (an I/O error) isn't taken for an empty one: it's only
 * added to, never written again whole, until it reads.
 */
class WatchLogStore internal constructor(dir: File) {

    private val file = File(dir, "watch_log.jsonl")
    private val playing = File(dir, "watch_span.json")

    /** One change at a time, in the order they come; the files are read first. */
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _spans = MutableStateFlow<List<WatchSpan>>(emptyList())
    val spans: StateFlow<List<WatchSpan>> = _spans.asStateFlow()

    /** Whether the files have been read: until then [spans] is empty, not "nothing watched". */
    private val loaded = MutableStateFlow(false)

    /** Whether the log on the disk is in [spans]: not while it can't be read. Set by [io] only. */
    @Volatile
    var isRead = false
        private set

    /** The stretch that was playing when the app was closed, until it's in the log. */
    private var recovered: WatchSpan? = null

    // Removals while the log couldn't be read, to apply to it once it is (used by [io] only).
    private val removedEarly = HashSet<String>()
    private var clearedEarly = false

    init {
        io.launch {
            recovered = runCatching { spanFromJson(playing.readText()) }.getOrNull()
            load()
            loaded.value = true
        }
    }

    suspend fun awaitLoaded() {
        loaded.first { it }
    }

    /** A stretch has ended (shorter than [MIN_SPAN_MS] is left out: a quick seek, a stutter). */
    fun add(span: WatchSpan) {
        io.launch {
            if (!isRead) load()
            if (span.playedMs < MIN_SPAN_MS) {
                playing.delete()
                return@launch
            }
            try {
                file.appendLine(span.toJson())
                playing.delete() // only now: until it's in the log, its checkpoint is all there is of it
            } catch (e: IOException) {
                Log.w(TAG, "Save failed", e)
            }
            _spans.update { it + span }
        }
    }

    /** The stretch playing now, as far as it's got. */
    fun checkpoint(span: WatchSpan) {
        io.launch {
            try {
                playing.writeText(span.toJson())
            } catch (e: IOException) {
                Log.w(TAG, "Checkpoint failed", e)
            }
        }
    }

    /** Takes out [videoId]'s stretches (it was removed from the history). */
    fun remove(videoId: String) {
        io.launch {
            if (!isRead) load()
            // Still there when it couldn't be added to the log: not to come back from it.
            if (runCatching { spanFromJson(playing.readText()) }.getOrNull()?.videoId == videoId) playing.delete()
            if (recovered?.videoId == videoId) recovered = null
            if (!isRead) removedEarly += videoId
            if (_spans.value.none { it.videoId == videoId }) return@launch
            _spans.update { spans -> spans.filterNot { it.videoId == videoId } }
            if (isRead) rewrite(_spans.value)
        }
    }

    /** Takes out every stretch (the history was cleared). */
    fun clear() {
        io.launch {
            _spans.value = emptyList()
            recovered = null
            playing.delete()
            if (file.delete() || !file.exists()) isRead = true // there's nothing to read anymore
            if (!isRead) clearedEarly = true
        }
    }

    private fun load() {
        val lines = try {
            file.readOrNull()?.let { String(it).lines() }.orEmpty() // none: nothing watched yet
        } catch (e: IOException) {
            Log.w(TAG, "Load failed", e)
            return
        }
        val read = lines.mapNotNull(::spanFromJson) // a line cut short by a crash is skipped
        // The one that was playing when the app was closed, as far as it got (unless it got
        // into the log already: closed again before its checkpoint was deleted).
        val recovered = recovered
            ?.takeIf { r -> r.playedMs >= MIN_SPAN_MS && read.none { it.videoId == r.videoId && it.startedAt == r.startedAt } }
        val now = System.currentTimeMillis()
        // Removed while it couldn't be read; not what was played since, once opened again.
        val since = _spans.value.toSet()
        fun removed(s: WatchSpan) = (clearedEarly || s.videoId in removedEarly) && s !in since
        val kept = (read + listOfNotNull(recovered)).filter { now - it.startedAt <= KEEP_DAYS * DAY_MS && !removed(it) }
        // Also when as many old ones went as one came back: the count alone wouldn't tell.
        val saved = if (recovered != null || kept.size != read.size) rewrite(kept) else true
        if (saved) playing.delete() // else it's recovered again next time
        // Those added while it couldn't be read are in it, unless adding them failed.
        _spans.update { added -> (kept + added).distinct() }
        this.recovered = null
        removedEarly.clear()
        clearedEarly = false
        isRead = true
    }

    /** The whole file again ([replaceWith]). Whether that worked. */
    private fun rewrite(spans: List<WatchSpan>): Boolean = try {
        file.replaceWith(spans.joinToString("") { it.toJson() + "\n" }.toByteArray())
        true
    } catch (e: IOException) {
        Log.w(TAG, "Save failed", e)
        false
    }

    companion object {
        private const val TAG = "WatchLog"
        private const val KEEP_DAYS = 400L
        private const val MIN_SPAN_MS = 1_000L

        @Volatile
        private var instance: WatchLogStore? = null

        fun get(context: Context): WatchLogStore =
            instance ?: synchronized(this) {
                instance ?: WatchLogStore(context.applicationContext.filesDir).also { instance = it }
            }
    }
}

private const val DAY_MS = 24 * 60 * 60 * 1000L

/** Takes [url]'s video out of the history, and out of everything else recorded about it. */
fun forgetWatched(context: Context, url: String) {
    WatchHistoryStore.get(context).remove(url)
    videoIdOf(url)?.let { id ->
        WatchLogStore.get(context).remove(id)
        ShownInForYou.get(context).forget(id)
    }
}

/**
 * Clears the history, and everything else recorded about what was watched. What you told For
 * you (Not interested, channels not to recommend) stays: the Analytics tab lists it.
 */
fun clearWatched(context: Context) {
    WatchHistoryStore.get(context).clear()
    WatchLogStore.get(context).clear()
    ShownInForYou.get(context).clear()
}

internal fun WatchSpan.toJson(): String = JSONObject()
    .put("v", videoId)
    .put("c", channel)
    .put("at", startedAt)
    .put("from", fromMs)
    .put("to", toMs)
    .put("src", source?.name ?: JSONObject.NULL)
    .apply { if (live) put("live", true) }
    .toString()

/** A line of the log, or null when it can't be read. */
internal fun spanFromJson(line: String): WatchSpan? = runCatching {
    val o = JSONObject(line)
    WatchSpan(
        videoId = o.getString("v"),
        channel = o.optString("c"),
        startedAt = o.getLong("at"),
        fromMs = o.getLong("from"),
        toMs = o.getLong("to"),
        source = if (o.isNull("src")) null else OpenSource.entries.firstOrNull { it.name == o.optString("src") },
        live = o.optBoolean("live"),
    )
}.getOrNull()

// --- Sittings ------------------------------------------------------------------------------

/** What the stretches of watching say: how you sit down to watch. */
data class SittingStats(
    /** Sittings (from when they're counted), what they played, and how many videos they had in all. */
    val sittings: Int,
    val playedMs: Long,
    val videos: Int,
    /** Days in a row with something watched: the most, and the run up to today (or yesterday). */
    val longestStreak: Int,
    val currentStreak: Int,
    /** Videos with part of them played more than once, of those. */
    val rewatched: Int,
    /** The first stretch recorded: these numbers count from then. */
    val since: Long,
    /** The last day anything was played (an epoch day): the current streak ends on it. */
    val lastDay: Long? = null,
)

/** A pause longer than this starts a new sitting. */
private const val SITTING_GAP_MS = 30 * 60 * 1000L
const val SITTING_DAYS = 30

/** Playing a part again for longer than this makes a video rewatched (not a few seconds back). */
private const val REWATCH_MS = 30_000L

/**
 * The sittings in [spans] (null without any): stretches less than half an hour apart are one
 * sitting. The sittings, what they played and what was played again count from [since] (null:
 * everything) to [until] (null: now); the days in a row, over everything.
 */
fun sittingStats(
    spans: List<WatchSpan>,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    since: Long? = now - SITTING_DAYS * DAY_MS,
    until: Long? = null,
): SittingStats? {
    if (spans.isEmpty()) return null
    val sorted = spans.sortedBy { it.startedAt }
    val recent = sorted.filter { it.startedAt <= now && (until == null || it.startedAt < until) && (since == null || it.startedAt >= since) }

    var sittings = 0
    var videos = 0
    var lastEnd = Long.MIN_VALUE
    val inSitting = HashSet<String>()
    recent.forEach { s ->
        if (lastEnd == Long.MIN_VALUE || s.startedAt - lastEnd > SITTING_GAP_MS) {
            sittings++
            videos += inSitting.size
            inSitting.clear()
        }
        inSitting += s.videoId
        lastEnd = maxOf(lastEnd, s.startedAt + s.playedMs)
    }
    videos += inSitting.size

    // Streaks of days, over everything recorded.
    val days = sorted.mapTo(sortedSetOf<LocalDate>()) { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
    var longest = 0
    var run = 0
    var previous: LocalDate? = null
    days.forEach { day ->
        run = if (previous?.plusDays(1) == day) run + 1 else 1
        longest = maxOf(longest, run)
        previous = day
    }
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val current = if (previous == today || previous == today.minusDays(1)) run else 0

    // Rewatched: the parts played add up to more than the parts of the video they cover. (Which
    // part of a live stream was played isn't known.)
    val rewatched = recent.filterNot { it.live }.groupBy { it.videoId }.count { (_, parts) ->
        val played = parts.sumOf { it.playedMs }
        var covered = 0L
        var end = Long.MIN_VALUE
        parts.sortedBy { it.fromMs }.forEach { p ->
            val start = maxOf(p.fromMs, end)
            if (p.toMs > start) covered += p.toMs - start
            end = maxOf(end, p.toMs)
        }
        played - covered > REWATCH_MS
    }

    return SittingStats(
        sittings = sittings,
        playedMs = recent.sumOf { it.playedMs },
        videos = videos,
        longestStreak = longest,
        currentStreak = current,
        rewatched = rewatched,
        since = sorted.first().startedAt,
        lastDay = previous?.toEpochDay(),
    )
}
