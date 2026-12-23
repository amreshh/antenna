package com.antenna.data

import com.antenna.data.StatsFilter.Kind
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Time spent on one of YouTube's categories, for the Analytics tab. */
data class CategoryTime(
    /** What it's grouped and filtered by: the category as YouTube writes it. */
    val key: String,
    /** How it's shown: the way it's written most often. */
    val name: String,
    val watchedMs: Long,
    val videos: Int,
)

/** Time spent on one channel, for the Analytics tab's top channels. */
data class ChannelTime(
    /** Which channel: [channelKey] of its videos. */
    val key: String,
    val name: String,
    /** null when its videos were saved without a channel link */
    val url: String?,
    val watchedMs: Long,
    val videos: Int,
)

/** What SponsorBlock skipped of one kind, for the Analytics tab. */
data class SkipTime(
    /** SponsorBlock's category ("sponsor", "selfpromo"…). */
    val category: String,
    val skippedMs: Long,
    val segments: Int,
    /** The videos it was skipped in. */
    val videos: Int,
)

/** Watch time, and the videos it's from. */
data class Share(val watchedMs: Long, val videos: Int)

/** Videos of one length ([WatchStats.LENGTH_LABELS]): watch time, how many, how many finished. */
data class LengthTime(val watchedMs: Long, val videos: Int, val finished: Int)

/** Videos opened from one place. */
data class SourceTime(val source: OpenSource, val watchedMs: Long, val videos: Int)

/**
 * The Analytics tab's numbers, worked out on the phone from the watch history (up to the
 * 1000 videos it keeps).
 *
 * Watch time is how far into each video you got: the history keeps one position per video,
 * so watching something twice, or skipping around, isn't counted separately. It's counted on
 * the day and hour you last watched it. (What you actually played is in the watch log:
 * [Analytics.sittings].) A live stream has no such position: how long you watched it live, from
 * the watch log, counts instead, each stretch on its own day and hour (one that's always on can
 * be watched every day), and still does once you've opened its replay.
 */
data class WatchStats(
    val videos: Int,
    val watchedMs: Long,
    val channels: Int,
    /** Every channel, the one you've spent the most time on first. */
    val topChannels: List<ChannelTime>,
    /** Channels you subscribe to, and the rest. */
    val subscribed: Share,
    val notSubscribed: Share,
    /** The channels you came back to ([MIN_VIDEOS_TO_SUBSCRIBE] videos or more) without subscribing to them, most first. */
    val unsubscribedChannels: List<ChannelTime>,
    /** Watch time by the hour of the day you watched, 0…23. */
    val byHour: List<Long>,
    /**
     * Watch time by the hour you watched in, over the whole history, for the zoomable chart:
     * by [hourIndex] (only hours with any).
     */
    val hourly: Map<Long, Long>,
    /**
     * How far you get into videos: [finished, over half, under half, barely (under 10%)]. Not
     * live streams, which have no end to get to.
     */
    val completion: List<Int>,
    /** By how long the videos are ([LENGTH_LABELS]); only videos whose length is known. */
    val byLength: List<LengthTime>,
    /** By where you opened them from, most first; only videos opened since that's recorded. */
    val bySource: List<SourceTime>,
    val withSource: Int,
    /** By how new videos were when you first watched them ([AGE_LABELS]); only those with an upload date. */
    val byAge: List<Share>,
    val withAge: Int,
    /** Half the videos were newer than this when you first watched them. */
    val medianAgeMs: Long?,
    /**
     * YouTube's categories, all of them, by watch time; only videos watched since categories are
     * recorded, and those from a channel you've put in a category, which count in that one.
     */
    val categories: List<CategoryTime>,
    /** How many videos have a category (the rest were watched before it was recorded, from channels left to the guess). */
    val withCategory: Int,
    /** What SponsorBlock skipped, by kind, most first; only in videos watched since skips are recorded. */
    val skips: List<SkipTime>,
    /** All of [skips] together: the time skipped, the segments, and the videos they were in. */
    val skippedMs: Long,
    val skippedSegments: Int,
    val videosWithSkips: Int,
) {
    companion object {
        /** A channel you don't subscribe to is suggested once you've watched this many of its videos. */
        const val MIN_VIDEOS_TO_SUBSCRIBE = 2
        val COMPLETION_LABELS = listOf("Finished", "Over half", "Under half", "Barely started")
        val LENGTH_LABELS = listOf("Under 5 min", "5–20 min", "20–60 min", "Over an hour")
        val AGE_LABELS = listOf("The day it came out", "Within a week", "Within a month", "Within a year", "Older")
    }
}

/** What the Analytics tab covers: the last 7 or 30 days (today among them), or the whole history. */
enum class StatsRange(val days: Int?, val label: String) {
    Week(7, "7 days"),
    Month(30, "30 days"),
    All(null, "All time"),
}

/**
 * Something the Analytics tab can be narrowed to, picked by tapping it in its card: a day, an
 * hour, a channel… [key] says which, the way its [Kind] describes; [label] is how it's shown.
 */
data class StatsFilter(val kind: Kind, val key: String, val label: String) {

    enum class Kind {
        /** Videos last watched on a day, and streams watched live on it: [key] is its epoch day. */
        Day,

        /** Last watched, or live, in an hour of the day, "0" to "23". */
        Hour,

        /** From a channel: its [channelKey]. */
        Channel,

        /** From channels you subscribe to ([SUBSCRIBED]) or not ([NOT_SUBSCRIBED]). */
        Subscribed,

        /** By how far you got into them: an index of [WatchStats.COMPLETION_LABELS]. */
        Completion,

        /** By length: an index of [WatchStats.LENGTH_LABELS]. */
        Length,

        /** Opened from somewhere: an [OpenSource]'s name. */
        Source,

        /** By how new they were when you first watched them: an index of [WatchStats.AGE_LABELS]. */
        Age,

        /** In one of YouTube's categories, as it writes it. */
        Category,

        /** With a kind of segment skipped: SponsorBlock's category ("sponsor"…). */
        Skipped,
    }

    companion object {
        const val SUBSCRIBED = "subscribed"
        const val NOT_SUBSCRIBED = "other"

        /** [filters] as strings, to keep with a screen's saved state; [restore] reads them back. */
        fun save(filters: List<StatsFilter>): List<String> = filters.flatMap { listOf(it.kind.name, it.key, it.label) }

        fun restore(saved: List<String>): List<StatsFilter> = saved.chunked(3).mapNotNull { part ->
            val kind = Kind.entries.firstOrNull { it.name == part.getOrNull(0) } ?: return@mapNotNull null
            if (part.size == 3) StatsFilter(kind, part[1], part[2]) else null
        }
    }
}

/**
 * An hour of a day as one number: the epoch day × 24 + the hour of the day (local time), so
 * the hours of all days are in order. A day of 23 or 25 hours (the clocks changing) still has
 * 24 of them: the hour skipped is empty, the one repeated counts both.
 */
fun hourIndex(epochDay: Long, hour: Int): Long = epochDay * 24 + hour

/** When the hour at [index] ([hourIndex]) starts, in [zone]. */
fun hourStartMs(index: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    LocalDateTime.of(LocalDate.ofEpochDay(Math.floorDiv(index, 24L)), LocalTime.of(Math.floorMod(index, 24L).toInt(), 0))
        .atZone(zone).toInstant().toEpochMilli()

/**
 * The card a pick is made in. The watch time chart picks a day, or an hour of a day, so its
 * day and hour are one card's picks: it leaves out both.
 */
private val Kind.card: Kind get() = if (this == Kind.Hour) Kind.Day else this

/**
 * The Analytics tab's numbers for the videos last watched in [range], with [filters] picked,
 * one of each [Kind] at most. The tiles show [shown], the videos matching every filter. Each
 * card shows [forCard]: the videos matching every filter but its own, so it still lists what
 * else could be picked in it, with its pick marked. With [hours] (the stretch the watch time
 * chart is zoomed to), only the videos last watched in it, except in the chart itself, which
 * goes on showing the whole range to scroll through. A live stream counts in each stretch of
 * time it was watched in, for what was watched of it then. A day picked in the chart is narrower
 * still: it's shown whole, wherever the chart is moved to ([hours] is null then).
 */
class Analytics internal constructor(
    val range: StatsRange,
    val filters: List<StatsFilter>,
    /** The hours the chart is zoomed to (hour indexes), or null for the whole [range] (or a day picked in it). */
    val hours: LongRange?,
    /** When this was worked out, and when the [range] starts (null: all time). */
    val now: Long,
    val since: Long?,
    /** The whole [range]. */
    val all: WatchStats,
    val shown: WatchStats,
    private val cards: Map<Kind, WatchStats>,
    /** From the watch log: how you sit down to watch, in the time shown and with the videos picked; null before anything's recorded. */
    val sittings: SittingStats?,
    /** Subscriptions you haven't watched in a while ([unwatchedSubscriptions]); null when it's too early to tell. */
    val unwatchedSubscriptions: List<Channel>?,
    /** The days before the [range], as many again, with the picks: null for all time, zoomed in, or when the history doesn't go back that far. */
    val previous: Share?,
    /** When the first video in the [range] was watched; null for none. */
    val firstWatched: Long?,
    /** When the watch log's first stretch was recorded (sittings, where videos were opened from); null for none. */
    val logSince: Long?,
) {
    fun forCard(kind: Kind): WatchStats = cards[kind.card] ?: shown

    /** What's picked in the card for [kind], if anything. */
    fun picked(kind: Kind): StatsFilter? = filters.firstOrNull { it.kind == kind }
}

/**
 * The Analytics tab's numbers ([Analytics]). [categories] are the ones you've put channels in
 * yourself (by url; [ChannelCategories]): all of such a channel's videos count in it, whatever
 * YouTube's category for each.
 */
fun analytics(
    history: Collection<WatchEntry>,
    filters: List<StatsFilter>,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    subscriptions: List<Channel> = emptyList(),
    spans: List<WatchSpan> = emptyList(),
    range: StatsRange = StatsRange.All,
    hours: LongRange? = null,
    categories: Map<String, String> = emptyMap(),
): Analytics {
    val subscribed = subscriptions.mapTo(HashSet()) { it.url }
    val spansOf = spans.groupBy { it.videoId }
    val since = range.days?.let { startOfDay(now, zone, daysBack = it - 1L) }
    val everything = history.map { e -> factsOf(e, zone, subscribed, spansOf, categories) }
    val facts = if (since == null) everything else everything.mapNotNull { f -> f.within { it.at >= since } }
    val picks = filters.map { it to it.pick() }
    // A day picked in the chart is shown whole, even with the chart moved away from it.
    val zoom = hours?.takeIf { filters.none { it.kind == Kind.Day } }
    /** The videos matching every filter but those picked in [card]; in the hours zoomed to, but in the chart's own. */
    fun matching(card: Kind?): List<Facts> {
        val zoomed = if (zoom == null || card == Kind.Day) facts else facts.mapNotNull { f -> f.within { hourIndex(it.day, it.hour) in zoom } }
        return zoomed.picked(picks.filter { (filter, _) -> filter.kind.card != card }.map { it.second })
    }
    val all = statsOf(facts, subscribed)
    val narrowed = filters.isNotEmpty() || zoom != null
    val shownFacts = if (narrowed) matching(card = null) else facts
    val shown = if (narrowed) statsOf(shownFacts, subscribed) else all
    val cards = (filters.map { it.kind.card } + listOfNotNull(Kind.Day.takeIf { zoom != null })).toSet()
        .associateWith { card -> statsOf(matching(card), subscribed) }
    // The sittings in the range, in the hours zoomed to, or on the day (or in the hour of a
    // day) picked in the chart: everything played then, or, with other picks, what the videos
    // picked played then. A play counts by when it was, not by when its video was last
    // watched, so those are the videos matching the other picks anywhere in the range; the
    // days in a row, with them, aren't cut by the time.
    val day = filters.firstOrNull { it.kind == Kind.Day }?.key?.toLongOrNull()
    val hourOfDay = filters.firstOrNull { it.kind == Kind.Hour }?.key?.toIntOrNull()?.takeIf { day != null && it in 0..23 }
    val stretch = zoom ?: day?.let { d -> if (hourOfDay != null) hourIndex(d, hourOfDay).let { it..it } else d * 24 until d * 24 + 24 }
    val idPicks = picks.filterNot { (filter, _) -> filter.kind == Kind.Day || (filter.kind == Kind.Hour && hourOfDay != null) }.map { it.second }
    val picked = if (idPicks.isEmpty()) null else facts.picked(idPicks).mapNotNullTo(HashSet()) { it.id }
    val sittings = sittingStats(
        picked?.let { ids -> spans.filter { it.videoId in ids } } ?: spans, now, zone,
        since = stretch?.let { maxOf(hourStartMs(it.first, zone), since ?: Long.MIN_VALUE) } ?: since,
        until = stretch?.let { hourStartMs(it.last + 1, zone) },
    )
    // The days before, as many again: only when the history goes back that far.
    val previous = range.days?.takeIf { zoom == null && everything.any { f -> f.moments.any { it.at < since!! } } }?.let { days ->
        val from = startOfDay(now, zone, daysBack = 2L * days - 1)
        val before = everything.mapNotNull { f -> f.within { it.at in from until since!! } }.picked(picks.map { it.second })
        Share(before.sumOf { it.watchedMs }, before.size)
    }
    return Analytics(
        range, filters, zoom, now, since, all, shown, cards, sittings,
        unwatchedSubscriptions(subscriptions, history, spans, now),
        previous = previous,
        firstWatched = facts.minOfOrNull { f -> f.moments.minOf { it.at } },
        logSince = spans.minOfOrNull { it.startedAt },
    )
}

/** When the day [daysBack] days before [now]'s (0: today) started. */
private fun startOfDay(now: Long, zone: ZoneId, daysBack: Long): Long =
    Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(daysBack).atStartOfDay(zone).toInstant().toEpochMilli()

/** Not watched for this long, a subscription counts as no longer watched. */
private const val UNWATCHED_DAYS = 90L
private const val DAY_MS = 24 * 60 * 60 * 1000L

/**
 * The subscriptions you haven't watched anything from in [UNWATCHED_DAYS] days (and that you
 * subscribed to longer ago than that), A–Z. Null when the history doesn't go back that far:
 * then it can't tell.
 */
fun unwatchedSubscriptions(
    subscriptions: List<Channel>,
    history: Collection<WatchEntry>,
    spans: List<WatchSpan>,
    now: Long,
): List<Channel>? {
    val window = UNWATCHED_DAYS * DAY_MS
    val oldest = minOf(history.minOfOrNull { it.lastWatchedAt } ?: Long.MAX_VALUE, spans.minOfOrNull { it.startedAt } ?: Long.MAX_VALUE)
    if (oldest == Long.MAX_VALUE || now - oldest < window) return null
    val watched = HashSet<String>()
    history.forEach { e -> if (now - e.lastWatchedAt <= window) e.video.channelUrl?.let(watched::add) }
    spans.forEach { s -> if (now - s.startedAt <= window) watched += s.channel }
    return subscriptions.filter { now - it.subscribedAt > window && it.url !in watched }.sortedBy { it.name.lowercase() }
}

/** When something was watched ([day] and [hour] of [at], local time), and for how long. */
private class Moment(val at: Long, val day: Long, val hour: Int, val watchedMs: Long)

private fun momentOf(at: Long, watchedMs: Long, zone: ZoneId): Moment =
    Instant.ofEpochMilli(at).atZone(zone).let { Moment(at, it.toLocalDate().toEpochDay(), it.hour, watchedMs) }

/** A history entry with what the Analytics tab counts, groups and filters it by, worked out once ([factsOf]). */
private data class Facts(
    val entry: WatchEntry,
    val id: String?,
    /** When it was watched ([momentsOf]), in the time looked at ([within]): never empty. */
    val moments: List<Moment>,
    /** Its category: the one its channel was put in, if it was, else YouTube's (null before those were recorded). */
    val category: String?,
    val completion: Int,
    val channel: String,
    val subscribed: Boolean,
    val length: Int,
    /** Where it was first opened from, when that's recorded. */
    val source: OpenSource?,
    /** How old it was when you first watched it (the watch log knows, else the history's last time). */
    val ageMs: Long?,
) {
    val watchedMs = moments.sumOf { it.watchedMs }
    val age = ageMs?.let(::ageOf) ?: -1

    /** This, with only what was watched in the moments [test] picks; null when that's none. */
    inline fun within(test: (Moment) -> Boolean): Facts? {
        val inIt = moments.filter(test)
        return when (inIt.size) {
            0 -> null
            moments.size -> this
            else -> copy(moments = inIt)
        }
    }
}

private fun factsOf(
    entry: WatchEntry,
    zone: ZoneId,
    subscribedUrls: Set<String>,
    spansOf: Map<String, List<WatchSpan>>,
    categories: Map<String, String>,
): Facts {
    val id = videoIdOf(entry.video.url)
    val spans = id?.let(spansOf::get).orEmpty()
    return Facts(
        entry = entry,
        id = id,
        moments = momentsOf(entry, spans, zone),
        category = entry.video.channelUrl?.let(categories::get) ?: entry.category,
        completion = entry.completion(),
        channel = entry.channelKey(),
        subscribed = entry.video.channelUrl?.let { it in subscribedUrls } == true,
        length = lengthOf(entry.durationMs),
        source = spans.filter { it.source != null }.minByOrNull { it.startedAt }?.source,
        ageMs = entry.video.uploadedAtMs.takeIf { it > 0 }?.let { uploaded ->
            val first = minOf(spans.minOfOrNull { it.startedAt } ?: Long.MAX_VALUE, entry.lastWatchedAt)
            (first - uploaded).coerceAtLeast(0)
        },
    )
}

/**
 * When [entry] was watched: how far into it you got, when you last watched it, and each stretch
 * of it watched live ([spans] are its own), when that was. A stream you've only watched live has
 * just those (or, watched before they were recorded, the last time, without any watch time).
 */
private fun momentsOf(entry: WatchEntry, spans: List<WatchSpan>, zone: ZoneId): List<Moment> {
    val live = spans.filter { it.live }.map { momentOf(it.startedAt, it.playedMs, zone) }
    return if (entry.durationMs <= 0 && live.isNotEmpty()) live else live + momentOf(entry.lastWatchedAt, entry.reachedMs(), zone)
}

/** An index of [WatchStats.LENGTH_LABELS], or -1 when the length isn't known. */
internal fun lengthOf(durationMs: Long): Int = when {
    durationMs <= 0 -> -1
    durationMs < 5 * 60_000 -> 0
    durationMs < 20 * 60_000 -> 1
    durationMs < 60 * 60_000 -> 2
    else -> 3
}

/** An index of [WatchStats.AGE_LABELS]. */
internal fun ageOf(ageMs: Long): Int = when {
    ageMs < DAY_MS -> 0
    ageMs < 7 * DAY_MS -> 1
    ageMs < 30 * DAY_MS -> 2
    ageMs < 365 * DAY_MS -> 3
    else -> 4
}

/** What each of [picks] leaves of these. */
private fun List<Facts>.picked(picks: List<(Facts) -> Facts?>): List<Facts> =
    if (picks.isEmpty()) this else mapNotNull { f -> picks.fold(f as Facts?) { left, pick -> left?.let(pick) } }

/** What this filter leaves of a video: what was watched of it on a day or in an hour, or else all of it or nothing (null). */
private fun StatsFilter.pick(): (Facts) -> Facts? {
    val number = key.toLongOrNull()
    val test: (Facts) -> Boolean = when (kind) {
        Kind.Day -> return { f -> f.within { it.day == number } }
        Kind.Hour -> return { f -> f.within { it.hour.toLong() == number } }
        Kind.Channel -> { f -> f.channel == key }
        Kind.Subscribed -> { f -> f.subscribed == (key == StatsFilter.SUBSCRIBED) }
        Kind.Completion -> { f -> f.completion.toLong() == number }
        Kind.Length -> { f -> f.length.toLong() == number }
        Kind.Source -> { f -> f.source?.name == key }
        Kind.Age -> { f -> f.age.toLong() == number }
        Kind.Category -> { f -> f.category == key }
        Kind.Skipped -> { f -> f.entry.skipped.any { it.category == key } }
    }
    return { f -> f.takeIf(test) }
}

/** The numbers for [facts]. */
private fun statsOf(facts: List<Facts>, subscribed: Set<String>): WatchStats {
    val byHour = LongArray(24)
    val hourly = HashMap<Long, Long>()
    val completion = IntArray(4)
    val channels = HashMap<String, ChannelTime>()
    val lengthMs = LongArray(WatchStats.LENGTH_LABELS.size)
    val lengthVideos = IntArray(WatchStats.LENGTH_LABELS.size)
    val lengthFinished = IntArray(WatchStats.LENGTH_LABELS.size)
    val ageMs = LongArray(WatchStats.AGE_LABELS.size)
    val ageVideos = IntArray(WatchStats.AGE_LABELS.size)
    val sources = HashMap<OpenSource, Share>()

    facts.forEach { f ->
        f.moments.forEach {
            byHour[it.hour] += it.watchedMs
            if (it.watchedMs > 0) hourly.merge(hourIndex(it.day, it.hour), it.watchedMs, Long::plus)
        }
        if (f.completion >= 0) completion[f.completion]++
        val old = channels[f.channel]
        channels[f.channel] = ChannelTime(
            key = f.channel,
            name = f.entry.video.uploader.ifBlank { "Unknown channel" },
            url = f.entry.video.channelUrl,
            watchedMs = (old?.watchedMs ?: 0) + f.watchedMs,
            videos = (old?.videos ?: 0) + 1,
        )
        if (f.length >= 0) {
            lengthMs[f.length] += f.watchedMs
            lengthVideos[f.length]++
            if (f.completion == 0) lengthFinished[f.length]++
        }
        if (f.age >= 0) {
            ageMs[f.age] += f.watchedMs
            ageVideos[f.age]++
        }
        f.source?.let { s -> sources[s] = (sources[s] ?: Share(0, 0)).let { Share(it.watchedMs + f.watchedMs, it.videos + 1) } }
    }

    val skips = skipsOf(facts)
    fun share(of: List<Facts>) = Share(of.sumOf { it.watchedMs }, of.size)
    val (fromSubscribed, fromOthers) = facts.partition { it.subscribed }
    val ages = facts.mapNotNull { it.ageMs }.sorted()
    return WatchStats(
        videos = facts.size,
        watchedMs = facts.sumOf { it.watchedMs },
        channels = channels.size,
        topChannels = channels.values.sortedWith(compareByDescending<ChannelTime> { it.watchedMs }.thenBy { it.name.lowercase() }),
        subscribed = share(fromSubscribed),
        notSubscribed = share(fromOthers),
        unsubscribedChannels = channels.values
            .filter { it.url != null && it.url !in subscribed && it.videos >= WatchStats.MIN_VIDEOS_TO_SUBSCRIBE }
            .sortedByDescending { it.watchedMs },
        byHour = byHour.toList(),
        hourly = hourly,
        completion = completion.toList(),
        byLength = lengthMs.indices.map { LengthTime(lengthMs[it], lengthVideos[it], lengthFinished[it]) },
        bySource = sources.map { (s, share) -> SourceTime(s, share.watchedMs, share.videos) }
            .sortedWith(compareByDescending<SourceTime> { it.watchedMs }.thenBy { it.source.ordinal }),
        withSource = facts.count { it.source != null },
        byAge = ageMs.indices.map { Share(ageMs[it], ageVideos[it]) },
        withAge = ages.size,
        medianAgeMs = ages.getOrNull(ages.size / 2),
        categories = rank(facts.mapNotNull { f -> f.category?.let { Triple(it, it, f.watchedMs) } }),
        withCategory = facts.count { it.category != null },
        skips = skips,
        skippedMs = skips.sumOf { it.skippedMs },
        skippedSegments = skips.sumOf { it.segments },
        videosWithSkips = facts.count { it.entry.skipped.isNotEmpty() },
    )
}

/** What SponsorBlock skipped in [facts], by kind, the most time first. */
private fun skipsOf(facts: List<Facts>): List<SkipTime> {
    class Total(var ms: Long = 0, var segments: Int = 0, var videos: Int = 0)
    val totals = HashMap<String, Total>()
    facts.forEach { f ->
        f.entry.skipped.groupBy { it.category }.forEach { (category, segments) ->
            val t = totals.getOrPut(category) { Total() }
            t.ms += segments.sumOf { it.skippedMs }
            t.segments += segments.size
            t.videos++
        }
    }
    return totals.map { (category, t) -> SkipTime(category, t.ms, t.segments, t.videos) }
        .sortedWith(compareByDescending<SkipTime> { it.skippedMs }.thenBy { it.category })
}

/**
 * Which channel a watched video is from: its link, or for videos saved without one, its
 * name. The Analytics tab groups, and filters, by it.
 */
fun WatchEntry.channelKey(): String = video.channelKey()

/** Which channel a video is from, the same way as [WatchEntry.channelKey]. */
fun VideoItem.channelKey(): String = channelUrl ?: "$NAME_KEY${uploader.ifBlank { "Unknown channel" }}"

/** The channel's link in a [channelKey], or null for a channel known only by its name. */
fun channelUrlOfKey(key: String): String? = key.takeUnless { it.startsWith(NAME_KEY) }

private const val NAME_KEY = "name:"

/** How far into it you got, as an index of [WatchStats.COMPLETION_LABELS], or -1 without a length (a live stream). */
internal fun WatchEntry.completion(): Int = when {
    durationMs <= 0 -> -1
    isWatched -> 0
    fraction >= 0.5f -> 1
    fraction >= 0.1f -> 2
    else -> 3
}

/** How far into it you got, never past the end: its watch time, but for what was watched live. */
private fun WatchEntry.reachedMs(): Long = positionMs.coerceIn(0, durationMs.takeIf { it > 0 } ?: positionMs.coerceAtLeast(0))

/**
 * Your watch time of each channel in [history], by its link, as the Analytics tab counts it:
 * how far into each of its videos you got, and how long you watched its live streams (from the
 * watch log's [spans]). Videos saved without a channel link are left out.
 */
fun watchTimeByChannel(history: Collection<WatchEntry>, spans: List<WatchSpan>): Map<String, Long> {
    val live = HashMap<String, Long>()
    spans.forEach { if (it.live) live.merge(it.videoId, it.playedMs, Long::plus) }
    val time = HashMap<String, Long>()
    history.forEach { e ->
        e.video.channelUrl?.let { time.merge(it, e.reachedMs() + (live[videoIdOf(e.video.url)] ?: 0L), Long::plus) }
    }
    return time
}

/**
 * Totals per key, most watched first. Each item is (key, how it's written, watch time); a key
 * is shown the way it's written most often.
 */
private fun rank(items: List<Triple<String, String, Long>>): List<CategoryTime> {
    class Total(var ms: Long = 0, var videos: Int = 0, val spellings: HashMap<String, Int> = HashMap())
    val totals = LinkedHashMap<String, Total>()
    items.forEach { (key, shown, ms) ->
        val t = totals.getOrPut(key) { Total() }
        t.ms += ms
        t.videos++
        t.spellings.merge(shown, 1, Int::plus)
    }
    return totals.map { (key, t) -> CategoryTime(key, t.spellings.maxBy { it.value }.key, t.ms, t.videos) }
        .sortedWith(compareByDescending<CategoryTime> { it.watchedMs }.thenByDescending { it.videos })
}

/** "45 min", "3 h 5 min", "12 h": watch time, rounded to minutes ("< 1 min" for a few seconds). */
fun formatWatchTime(ms: Long): String {
    val minutes = (ms + 30_000) / 60_000
    val h = minutes / 60
    val m = minutes % 60
    return when {
        minutes == 0L && ms > 0 -> "< 1 min"
        h == 0L -> "$m min"
        m == 0L || h >= 100 -> "$h h"
        else -> "$h h $m min"
    }
}
