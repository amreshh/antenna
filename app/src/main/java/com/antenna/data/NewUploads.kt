package com.antenna.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How long an upload counts as new, while its channel isn't opened. */
const val NEW_UPLOAD_DAYS = 7

private const val DAY_MS = 24 * 60 * 60 * 1000L

/** A channel's uploads as they were when it was last opened: their [ids], and when the [newest] came out. */
data class SeenChannel(val ids: Set<String>, val newest: Long = 0) {

    /**
     * With [uploads] seen too. The ones before stay: the feed doesn't always have the same ones
     * (YouTube's RSS is behind at times, and when it fails the Videos tab stands in, without
     * the Shorts and streams), so one can be gone from it and come back.
     */
    fun plus(uploads: List<VideoItem>, now: Long): SeenChannel = SeenChannel(
        ids = (uploads.mapNotNull { videoIdOf(it.url) } + ids).asSequence().distinct().take(IDS_KEPT).toSet(),
        // Not a premiere's time, to come: what's uploaded before it is new.
        newest = maxOf(newest, uploads.maxOfOrNull { v -> v.uploadedAtMs.takeIf { it <= now } ?: 0 } ?: 0),
    )

    private companion object {
        const val IDS_KEPT = 100
    }
}

/**
 * Which uploads you've seen in the Subscriptions tab's channel list. A blue dot marks a channel
 * with an upload you haven't, like YouTube's ([channelsWithNewUploads]). Opening a channel in
 * the list counts as seeing all of its uploads in the feed: you've looked at the channel, not
 * necessarily watched them. Kept on the device, in SharedPreferences, for each channel opened
 * ([SeenChannel]).
 */
class SeenUploads private constructor(context: Context) {

    private val sp = context.getSharedPreferences("seen_uploads", Context.MODE_PRIVATE)
    private val _seen = MutableStateFlow(load())

    /** What was seen of each channel opened, by its url. */
    val seen: StateFlow<Map<String, SeenChannel>> = _seen.asStateFlow()

    /** The channel at [channelUrl] was opened, with [uploads] its videos in the feed. */
    @Synchronized
    fun markSeen(channelUrl: String, uploads: List<VideoItem>) {
        val before = _seen.value[channelUrl]
        val now = (before ?: SeenChannel(emptySet())).plus(uploads, System.currentTimeMillis())
        if (uploads.isEmpty() || now == before) return
        sp.edit {
            putStringSet(channelUrl, HashSet(now.ids))
            putLong(NEWEST + channelUrl, now.newest)
        }
        _seen.value += channelUrl to now
    }

    private fun load(): Map<String, SeenChannel> {
        val all = sp.all
        return all.mapNotNull { (url, ids) ->
            // Without the time when it was opened in an older version: its ids alone, then.
            (ids as? Set<*>)?.let { url to SeenChannel(it.filterIsInstance<String>().toSet(), all[NEWEST + url] as? Long ?: 0) }
        }.toMap()
    }

    companion object {
        /** Before a channel's url: when the newest of its uploads seen came out. */
        private const val NEWEST = "newest:"

        @Volatile
        private var instance: SeenUploads? = null

        fun get(context: Context): SeenUploads =
            instance ?: synchronized(this) {
                instance ?: SeenUploads(context.applicationContext).also { instance = it }
            }
    }
}

/**
 * The New activity order of the channel list: the channels with an upload you haven't seen
 * ([withNew], their urls) first, then the rest; each the ones you watch most first ([watched]:
 * videos in your history, by channel url), then newest upload in [feed] first, then A–Z.
 */
fun newActivityOrder(
    channels: List<Channel>,
    feed: List<VideoItem>,
    withNew: Set<String>,
    watched: Map<String, Int> = emptyMap(),
): List<Channel> {
    val newest = HashMap<String, Long>()
    feed.forEach { v ->
        val url = v.channelUrl ?: return@forEach
        if (v.uploadedAtMs > (newest[url] ?: 0L)) newest[url] = v.uploadedAtMs
    }
    return channels.sortedWith(
        compareByDescending<Channel> { it.url in withNew }
            .thenByDescending { watched[it.url] ?: 0 }
            .thenByDescending { newest[it.url] ?: 0L }
            .thenBy { it.name.lowercase() },
    )
}

/**
 * The new uploads in [feed]: those from the last [NEW_UPLOAD_DAYS] days that came out since the
 * newest one there was when their channel was last opened ([seen]), and weren't there yet.
 * Older ones that turn up later (the feed goes further back when an upload is deleted, or when
 * it's from the Videos tab) aren't new, nor is what you've [watched] (ids). Shorts and live
 * streams count: they're uploads too.
 */
fun newUploads(feed: List<VideoItem>, seen: Map<String, SeenChannel>, now: Long, watched: Set<String> = emptySet()): List<VideoItem> {
    val since = now - NEW_UPLOAD_DAYS * DAY_MS
    return feed.filter { v ->
        if (v.uploadedAtMs <= since) return@filter false
        val opened = seen[v.channelUrl ?: return@filter false]
        val id = videoIdOf(v.url) ?: return@filter false
        id !in watched && (opened == null || (v.uploadedAtMs > opened.newest && id !in opened.ids))
    }
}

/** The channels (urls) with [newUploads]. */
fun channelsWithNewUploads(feed: List<VideoItem>, seen: Map<String, SeenChannel>, now: Long, watched: Set<String> = emptySet()): Set<String> =
    newUploads(feed, seen, now, watched).mapNotNullTo(HashSet()) { it.channelUrl }
