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
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.ContentAvailability
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * What YouTube's lists have: a video ([VideoItem]), a channel ([ChannelItem]) or a playlist
 * ([PlaylistItem]). Search results can be any of them; a channel's tabs have videos or playlists.
 */
sealed interface YouTubeItem {
    /** Where it is on YouTube: what tells it apart in a list. */
    val url: String
}

data class VideoItem(
    override val url: String,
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
    /**
     * A live stream: on now, coming up or past. Lists that word its time as "Streamed 5 days
     * ago" tell, and a channel's Live tab, which has nothing else; the RSS feed doesn't
     * ([withStreams]).
     */
    val isStream: Boolean = false,
) : YouTubeItem {
    /**
     * A YouTube Short. The Subscriptions feed (channels' RSS) and a channel's Shorts tab link
     * them as youtube.com/shorts/…, and other videos as /watch?v=…; other lists don't tell them apart.
     */
    val isShort: Boolean get() = "/shorts/" in url
}

/**
 * A channel in search results: who it is, how many people subscribe ([subscriberCount], -1
 * when it hides that or the result doesn't say) and the start of its [description].
 */
data class ChannelItem(val channel: Channel, val subscriberCount: Long, val description: String) : YouTubeItem {
    override val url: String get() = channel.url
}

/**
 * A playlist, as lists show it: its name, who made it ([uploaderUrl]: their channel, when
 * known), how many videos it has ([videoCount], -1 when the list doesn't say) and its thumbnail.
 */
data class PlaylistItem(
    override val url: String,
    val name: String,
    val uploader: String,
    val uploaderUrl: String? = null,
    val videoCount: Long = -1,
    val thumbnailUrl: String? = null,
) : YouTubeItem

/** A page of search results: videos, channels and playlists, in YouTube's order. */
data class SearchPage(val items: List<YouTubeItem>, val nextPage: Page?)

/**
 * What a channel's page says about it under its name: how many people subscribe
 * ([subscriberCount], -1 when the channel hides it) and its [description], as the channel wrote
 * it (empty when it has none).
 */
data class ChannelAbout(val subscriberCount: Long, val description: String)

/**
 * The tabs of a channel's page that are shown here, as YouTube names them: its videos, its
 * Shorts, its live streams (on now, coming up and past) and its playlists.
 */
enum class ChannelTab(internal val filter: String) {
    Videos(ChannelTabs.VIDEOS),
    Shorts(ChannelTabs.SHORTS),
    Live(ChannelTabs.LIVESTREAMS),
    Playlists(ChannelTabs.PLAYLISTS),
}

/** A channel's page: who it is, the tabs it has, and its newest videos (more with [YouTubeRepository.channelTab]). */
data class ChannelPage(
    val channel: Channel,
    val about: ChannelAbout,
    /** Its tabs, those shown here, in YouTube's order, with what fetches each. */
    val tabs: Map<ChannelTab, ListLinkHandler>,
    val videos: List<VideoItem>,
    /** The Videos tab's next page; null at its end, or with no Videos tab. */
    val nextPage: Page?,
) {
    /** The channel's Videos tab, to fetch more from; null if it has none. */
    val videosTab: ListLinkHandler? get() = tabs[ChannelTab.Videos]
}

/** A page of one of a channel's tabs: its videos, Shorts or streams, or its playlists; and the page after it (null at the end). */
class TabPage(val items: List<YouTubeItem>, val next: Page?)

/**
 * A playlist's page: the playlist as it says (its name, who made it, how many videos), its
 * [description] (empty when it has none) and its first videos, in its order; more with
 * [YouTubeRepository.playlistMore] from [nextPage].
 */
data class PlaylistPage(val playlist: PlaylistItem, val description: String, val videos: List<VideoItem>, val nextPage: Page?)

/** Thin wrapper around NewPipeExtractor. Everything here does network I/O. */
object YouTubeRepository {

    private val youtube get() = ServiceList.YouTube

    /** YouTube's results for everything a search can find: videos, channels and playlists. */
    private val everything = listOf(YoutubeSearchQueryHandlerFactory.ALL)

    suspend fun search(query: String): SearchPage = withContext(Dispatchers.IO) {
        val extractor = youtube.getSearchExtractor(query, everything, "")
        extractor.fetchPage()
        extractor.initialPage.toSearchPage()
    }

    /** What YouTube suggests while [query] is being typed, best first. */
    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        youtube.suggestionExtractor.suggestionList(query)
    }

    suspend fun searchMore(query: String, page: Page): SearchPage = withContext(Dispatchers.IO) {
        youtube.getSearchExtractor(query, everything, "").getPage(page).toSearchPage()
    }

    /**
     * A channel's page, in one request: NewPipe reads who the channel is (its name, picture,
     * subscriber count and description) from its Videos tab, which it fetches for that, and
     * keeps the tab's first page, so getting those videos takes no request of its own. Its
     * other tabs are fetched as they're shown ([channelTab]).
     */
    suspend fun channel(url: String): ChannelPage = withContext(Dispatchers.IO) {
        val info = ChannelInfo.getInfo(youtube, url)
        val channel = Channel(
            url = normalizeChannelUrl(info.url) ?: url,
            name = info.name,
            avatarUrl = info.avatars.pick(CHANNEL_AVATAR_HEIGHT),
        )
        val about = ChannelAbout(info.subscriberCount, info.description.orEmpty().trim())
        val tabs = LinkedHashMap<ChannelTab, ListLinkHandler>()
        info.tabs.forEach { handler ->
            ChannelTab.entries.firstOrNull { it.filter in handler.contentFilters }?.let { tabs.putIfAbsent(it, handler) }
        }
        val tab = tabs[ChannelTab.Videos] ?: return@withContext ChannelPage(channel, about, tabs, emptyList(), null)
        val videos = ChannelTabInfo.getInfo(youtube, tab)
        ChannelPage(
            channel = channel,
            about = about,
            tabs = tabs,
            videos = videos.relatedItems.toChannelVideos(channel),
            nextPage = if (videos.hasNextPage()) videos.nextPage else null,
        )
    }

    /**
     * A page of one of [channel]'s tabs ([tab], fetched with [handler] from its [ChannelPage]):
     * the first, or the one at [page]. Shorts come with Shorts links, as the feed has them.
     */
    suspend fun channelTab(channel: Channel, tab: ChannelTab, handler: ListLinkHandler, page: Page? = null): TabPage =
        withContext(Dispatchers.IO) {
            val (items, next) = if (page == null) {
                val info = ChannelTabInfo.getInfo(youtube, handler)
                info.relatedItems to (if (info.hasNextPage()) info.nextPage else null)
            } else {
                val more = ChannelTabInfo.getMoreItems(youtube, handler, page)
                more.items to (if (more.hasNextPage()) more.nextPage else null)
            }
            val found = items.mapNotNull { item ->
                when (item) {
                    is StreamInfoItem -> item.toVideoItem(fallbackUploader = channel.name)
                        .copy(channelUrl = channel.url, channelAvatarUrl = channel.avatarUrl)
                        .let {
                            when (tab) {
                                ChannelTab.Shorts -> it.asShort()
                                ChannelTab.Live -> it.copy(isStream = true)
                                else -> it
                            }
                        }
                    is PlaylistInfoItem -> item.toPlaylistItem(owner = channel)
                    else -> null
                }
            }
            TabPage(found.distinctBy { it.url }, next)
        }

    /** A playlist's page: what it says about itself, and its first videos. */
    suspend fun playlist(url: String): PlaylistPage = withContext(Dispatchers.IO) {
        val info = PlaylistInfo.getInfo(youtube, url)
        val playlist = PlaylistItem(
            url = info.url,
            name = info.name,
            uploader = info.uploaderName.orEmpty(),
            uploaderUrl = info.uploaderUrl?.takeIf { it.isNotBlank() }?.let(::normalizeChannelUrl),
            videoCount = info.streamCount,
            thumbnailUrl = info.thumbnails.pick(THUMBNAIL_HEIGHT),
        )
        PlaylistPage(
            playlist = playlist,
            description = info.description?.content.orEmpty().trim(),
            videos = info.relatedItems.map { it.toVideoItem() }.distinctBy { it.url },
            nextPage = if (info.hasNextPage()) info.nextPage else null,
        )
    }

    /** The playlist at [url]'s next videos, from [page], and the page after them (null at the end). */
    suspend fun playlistMore(url: String, page: Page): Pair<List<VideoItem>, Page?> = withContext(Dispatchers.IO) {
        val more = PlaylistInfo.getMoreItems(youtube, url, page)
        more.items.map { it.toVideoItem() }.distinctBy { it.url } to (if (more.hasNextPage()) more.nextPage else null)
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
        val found = items.mapNotNull { item ->
            when (item) {
                is StreamInfoItem -> item.toVideoItem()
                is ChannelInfoItem -> item.toChannelItem()
                is PlaylistInfoItem -> item.toPlaylistItem()
                else -> null
            }
        }
        return SearchPage(found.distinctBy { it.url }, if (hasNextPage()) nextPage else null)
    }
}

/** A channel in search results. */
private fun ChannelInfoItem.toChannelItem(): ChannelItem = ChannelItem(
    channel = Channel(url = normalizeChannelUrl(url) ?: url, name = name, avatarUrl = thumbnails.pick(CHANNEL_AVATAR_HEIGHT)),
    subscriberCount = subscriberCount,
    description = description.orEmpty().trim(),
)

/**
 * A playlist in a list; [owner] is the channel whose tab it's on, which those lists often
 * leave out. Not YouTube's mixes: lists it makes up as they play, which never end.
 */
private fun PlaylistInfoItem.toPlaylistItem(owner: Channel? = null): PlaylistItem? {
    if (playlistType != null && playlistType != PlaylistInfo.PlaylistType.NORMAL) return null
    return PlaylistItem(
        url = url,
        name = name,
        uploader = uploaderName?.takeIf { it.isNotBlank() } ?: owner?.name.orEmpty(),
        uploaderUrl = uploaderUrl?.takeIf { it.isNotBlank() }?.let(::normalizeChannelUrl) ?: owner?.url,
        videoCount = streamCount,
        thumbnailUrl = thumbnails.pick(THUMBNAIL_HEIGHT),
    )
}

/** The video as a Short: with its Shorts link, which the app tells Shorts by ([VideoItem.isShort]). */
private fun VideoItem.asShort(): VideoItem = videoIdOf(url)?.let { copy(url = "https://www.youtube.com/shorts/$it") } ?: this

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
    isStream = streamType == StreamType.LIVE_STREAM || streamType == StreamType.AUDIO_LIVE_STREAM ||
        textualUploadDate.orEmpty().startsWith(STREAMED, ignoreCase = true),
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

/** How YouTube words a past stream's time: "Streamed 5 days ago". */
private const val STREAMED = "Streamed"

/**
 * "3 hours ago", "2 weeks ago", "17 years ago": when a video came out, the way YouTube says it
 * ([timeAgo]); of a past live stream, "Streamed 3 hours ago". One that's on or coming up has no
 * length yet, and hasn't been streamed.
 */
fun VideoItem.ageLabel(now: Long = System.currentTimeMillis()): String = when {
    uploadedAtMs <= 0 -> uploadedText.orEmpty()
    isStream && !isLive && durationSeconds > 0 && uploadedAtMs <= now -> "$STREAMED ${timeAgo(now - uploadedAtMs)}"
    else -> timeAgo(now - uploadedAtMs)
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
