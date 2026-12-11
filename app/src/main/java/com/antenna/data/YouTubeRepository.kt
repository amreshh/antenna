package com.antenna.data

import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.ContentAvailability
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

data class VideoItem(
    val url: String,
    val title: String,
    val uploader: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    /** Upload time in epoch millis, 0 if unknown. */
    val uploadedAtMs: Long = 0,
    /** YouTube's own text ("3 days ago"), used when no exact date is available. */
    val uploadedText: String? = null,
    /**
     * The uploader's channel (canonical /channel/UC… form) when known: search results, the
     * feed (which subscription it came from), channel pages and the playing video.
     */
    val channelUrl: String? = null,
    /** The uploader's avatar, when the list it came from has one (search results do). */
    val channelAvatarUrl: String? = null,
    /**
     * Only the channel's paying members can watch it ("Members only", or "Members first" until
     * it's public), as the list it came from says: search results, channel pages and Up next
     * do. Channels' RSS feeds (the Subscriptions feed) leave such videos out.
     */
    val membersOnly: Boolean = false,
    /**
     * Live now, as the list it came from said when it was fetched. Not saved with it (in the
     * history's Up next lists, say): by the time those are shown, the stream may have ended.
     */
    val isLive: Boolean = false,
) {
    /**
     * A YouTube Short. The Subscriptions feed (channels' RSS) links them as
     * youtube.com/shorts/…, and other videos as /watch?v=…; other lists don't tell them apart.
     */
    val isShort: Boolean get() = "/shorts/" in url
}

data class SearchPage(val items: List<VideoItem>, val nextPage: Page?)

/** A channel's page: who it is and its newest videos (more with [YouTubeRepository.channelMore]). */
data class ChannelPage(
    val channel: Channel,
    /** -1 when the channel hides it */
    val subscriberCount: Long,
    val videos: List<VideoItem>,
    /** The channel's Videos tab, to fetch more from; null if it has none. */
    val videosTab: ListLinkHandler?,
    val nextPage: Page?,
)

/** Thin wrapper around NewPipeExtractor. Everything here does network I/O. */
object YouTubeRepository {

    private val youtube get() = ServiceList.YouTube
    private val videosOnly = listOf(YoutubeSearchQueryHandlerFactory.VIDEOS)

    suspend fun search(query: String): SearchPage = withContext(Dispatchers.IO) {
        val extractor = youtube.getSearchExtractor(query, videosOnly, "")
        extractor.fetchPage()
        extractor.initialPage.toSearchPage()
    }

    /** What YouTube suggests while [query] is being typed, best first. */
    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        youtube.suggestionExtractor.suggestionList(query)
    }

    suspend fun searchMore(query: String, page: Page): SearchPage = withContext(Dispatchers.IO) {
        youtube.getSearchExtractor(query, videosOnly, "").getPage(page).toSearchPage()
    }

    suspend fun channel(url: String): ChannelPage = withContext(Dispatchers.IO) {
        val info = ChannelInfo.getInfo(youtube, url)
        val channel = Channel(
            url = normalizeChannelUrl(info.url) ?: url,
            name = info.name,
            avatarUrl = info.avatars.pick(CHANNEL_AVATAR_HEIGHT),
        )
        val tab = info.tabs.firstOrNull { ChannelTabs.VIDEOS in it.contentFilters }
            ?: return@withContext ChannelPage(channel, info.subscriberCount, emptyList(), null, null)
        val videos = ChannelTabInfo.getInfo(youtube, tab)
        ChannelPage(
            channel = channel,
            subscriberCount = info.subscriberCount,
            videos = videos.relatedItems.toChannelVideos(channel),
            videosTab = tab,
            nextPage = if (videos.hasNextPage()) videos.nextPage else null,
        )
    }

    /**
     * A channel's avatar (for subscriptions imported without one), or null if it has none.
     * First from a channel search for its name, about 15 KB, where the channel's own page is
     * about 180 KB; the result has to be that channel (its id), else it's the page after all.
     */
    suspend fun channelAvatar(channel: Channel): String? = withContext(Dispatchers.IO) {
        val searchable = channel.name.isNotBlank() && !Regex("""UC[\w-]{22}""").matches(channel.name) // Takeout's untitled ones
        if (searchable) {
            val found = try {
                val search = youtube.getSearchExtractor(channel.name, listOf(YoutubeSearchQueryHandlerFactory.CHANNELS), "")
                search.fetchPage()
                search.initialPage.items.filterIsInstance<ChannelInfoItem>()
                    .firstOrNull { normalizeChannelUrl(it.url) == channel.url }
                    ?.thumbnails?.pick(CHANNEL_AVATAR_HEIGHT)
            } catch (e: ReCaptchaException) {
                throw e // YouTube is limiting requests: the page wouldn't come either
            } catch (_: Exception) {
                null
            }
            if (found != null) return@withContext found
        }
        Log.d("Avatars", "${channel.name}: not found by search, using the channel's page")
        ChannelInfo.getInfo(youtube, channel.url).avatars.pick(CHANNEL_AVATAR_HEIGHT)
    }

    /**
     * What's popular on YouTube now, for For you before it has anything of its own: the lists
     * YouTube keeps for everyone ([POPULAR_LISTS]), each best first, for [country] (two
     * letters; null for NewPipe's default). A list that doesn't come is left out; when none
     * comes, what went wrong with the first is thrown.
     */
    suspend fun popular(country: String?): List<List<VideoItem>> = withContext(Dispatchers.IO) {
        val got = coroutineScope {
            POPULAR_LISTS.map { id -> async { runCatching { popularList(id, country) } } }.awaitAll()
        }
        val lists = got.mapNotNull { it.getOrNull() }.filter { it.isNotEmpty() }
        if (lists.isEmpty()) got.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
        lists
    }

    private fun popularList(id: String, country: String?): List<VideoItem> {
        val extractor = youtube.kioskList.getExtractorById(id, null)
        country?.let { extractor.forceContentCountry(ContentCountry(it)) }
        extractor.fetchPage()
        return extractor.initialPage.items.filterIsInstance<StreamInfoItem>().map { it.toVideoItem() }.distinctBy { it.url }
    }

    /**
     * NewPipe's lists of what's popular that give videos: trending gaming videos (about 50),
     * podcast episodes (about 100) and live streams (about 15). YouTube took its Trending page
     * down in 2025, and with NewPipeExtractor 0.27.1 its music and movie trailer charts
     * ("trending_music", "trending_movies_and_shows") come back empty: worth adding here once
     * a newer one fills them.
     */
    private val POPULAR_LISTS = listOf("trending_gaming", "trending_podcasts_episodes", "live")

    /** The next page of a channel's videos, and the page after it (null at the end). */
    suspend fun channelMore(channel: Channel, videosTab: ListLinkHandler, page: Page): Pair<List<VideoItem>, Page?> =
        withContext(Dispatchers.IO) {
            val more = ChannelTabInfo.getMoreItems(youtube, videosTab, page)
            more.items.toChannelVideos(channel) to (if (more.hasNextPage()) more.nextPage else null)
        }

    /** Videos on a channel's page often leave out who uploaded them: it's the channel. */
    private fun List<InfoItem>.toChannelVideos(channel: Channel): List<VideoItem> =
        filterIsInstance<StreamInfoItem>()
            .map { it.toVideoItem(fallbackUploader = channel.name).copy(channelUrl = channel.url, channelAvatarUrl = channel.avatarUrl) }
            .distinctBy { it.url }

    /**
     * A video's details and stream links. The last few are kept for [INFO_KEEP_MS], so going
     * Back through Up next doesn't fetch them again; [fresh] fetches them anyway (new links,
     * after a playback error). Links last some hours, far longer than they're kept.
     */
    suspend fun details(url: String, fresh: Boolean = false): VideoDetails {
        val id = videoIdOf(url)
        if (!fresh && id != null) kept(id)?.let { return it }
        return withContext(Dispatchers.IO) { fetchInfo(url, id) }
    }

    /** A video's details fetched in the last [INFO_KEEP_MS], if they're kept. */
    private fun kept(id: String): VideoDetails? = synchronized(recentInfo) {
        recentInfo[id]?.takeIf { System.currentTimeMillis() - it.first < INFO_KEEP_MS }?.second
    }

    /**
     * Fetches the details, as StreamInfo.getInfo(youtube, url) does, but with an extractor of
     * its own: it has the page data YouTube's "Made with AI" label is in, which NewPipe doesn't read.
     */
    private fun fetchInfo(url: String, id: String?): VideoDetails {
        val now = System.currentTimeMillis()
        val extractor = youtube.getStreamExtractor(url)
        val info = StreamInfo.getInfo(extractor)
        val aiLabel = extractor.pageData()?.let(::aiLabelIn)
        return VideoDetails(info, aiLabel).also { details ->
            if (id != null) synchronized(recentInfo) { recentInfo[id] = now to details }
        }
    }

    /** The last [INFO_KEPT] videos' details, by id, with when they were fetched; least recently used first. */
    private val recentInfo = object : LinkedHashMap<String, Pair<Long, VideoDetails>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, VideoDetails>>) = size > INFO_KEPT
    }
    private const val INFO_KEPT = 8
    private const val INFO_KEEP_MS = 30 * 60 * 1000L

    private fun InfoItemsPage<InfoItem>.toSearchPage(): SearchPage {
        val videos = items.filterIsInstance<StreamInfoItem>()
            .map { it.toVideoItem() }
            .distinctBy { it.url }
        return SearchPage(videos, if (hasNextPage()) nextPage else null)
    }
}

/** A video's details and stream links ([info]), and YouTube's "Made with AI" label if it has one. */
class VideoDetails(val info: StreamInfo, val aiLabel: AiLabel?)

/** Shared by search results and the subscription feed. */
fun StreamInfoItem.toVideoItem(fallbackUploader: String = ""): VideoItem = VideoItem(
    url = url,
    title = name,
    uploader = uploaderName?.takeIf { it.isNotBlank() } ?: fallbackUploader,
    durationSeconds = duration,
    thumbnailUrl = thumbnails.pick(THUMBNAIL_HEIGHT),
    uploadedAtMs = runCatching { uploadDate?.instant?.toEpochMilli() }.getOrNull() ?: 0L,
    uploadedText = textualUploadDate,
    channelUrl = uploaderUrl?.let(::normalizeChannelUrl),
    channelAvatarUrl = uploaderAvatars.pick(CHANNEL_AVATAR_HEIGHT),
    // YouTube's "Members only" badge (also on "Members first" videos)
    membersOnly = contentAvailability == ContentAvailability.MEMBERSHIP,
    isLive = streamType == StreamType.LIVE_STREAM || streamType == StreamType.AUDIO_LIVE_STREAM,
)

/** The video currently being played, in the same shape as list items. */
fun StreamInfo.toVideoItem(): VideoItem = VideoItem(
    url = url,
    title = name,
    uploader = uploaderName.orEmpty(),
    durationSeconds = duration,
    thumbnailUrl = thumbnails.pick(THUMBNAIL_HEIGHT),
    uploadedAtMs = runCatching { uploadDate?.instant?.toEpochMilli() }.getOrNull() ?: 0L,
    uploadedText = textualUploadDate,
    channelUrl = normalizeChannelUrl(uploaderUrl.orEmpty()),
    channelAvatarUrl = uploaderAvatars.pick(CHANNEL_AVATAR_HEIGHT),
)

/**
 * Thumbnails are about 270 px tall: sharp in phone lists and on tablet cards (up to
 * ~450 px wide) without fetching the largest images.
 */
private const val THUMBNAIL_HEIGHT = 270

/** Channel avatars are at most 72 dp (the channel page), so about 216 px at 3x. */
private const val CHANNEL_AVATAR_HEIGHT = 176

/** The smallest image at least [minHeight] tall, or the largest there is. */
fun List<Image>.pick(minHeight: Int): String? {
    val bySize = sortedBy { it.height }
    return (bySize.firstOrNull { it.height >= minHeight } ?: bySize.lastOrNull())?.url
}

fun formatDuration(totalSeconds: Long): String {
    if (totalSeconds <= 0) return ""
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** "3 hours ago", "2 weeks ago", "17 years ago": when a video came out, the way YouTube says it ([timeAgo]). */
fun VideoItem.ageLabel(now: Long = System.currentTimeMillis()): String = when {
    uploadedAtMs > 0 -> timeAgo(now - uploadedAtMs)
    else -> uploadedText.orEmpty()
}

/**
 * How long ago something was, in its largest whole unit, the way YouTube writes it. Not a
 * date: most lists (Up next, search) only say "17 years ago", and the date worked out from
 * that ("Nov 23, 2009": the day it was fetched, 17 years back) would be made up.
 */
internal fun timeAgo(ms: Long): String {
    if (ms < 0) return "upcoming" // a premiere, or a stream not started yet
    val minutes = ms / 60_000
    val hours = minutes / 60
    val days = hours / 24
    fun ago(n: Long, unit: String) = "$n $unit${if (n == 1L) "" else "s"} ago"
    return when {
        minutes < 1 -> "just now"
        hours < 1 -> ago(minutes, "minute")
        days < 1 -> ago(hours, "hour")
        days < 7 -> ago(days, "day")
        days < 30 -> ago(days / 7, "week")
        days < 365 -> ago(days / 30, "month")
        else -> ago(days / 365, "year")
    }
}
