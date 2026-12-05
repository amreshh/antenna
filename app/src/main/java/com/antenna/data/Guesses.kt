package com.antenna.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/*
 * Guessing which videos you'll open next, so Prefetcher can fetch their details before you
 * tap them, and keeping score: every guess is checked against what you open, fetched or
 * not. The score decides what's guessed (which kinds of guess, and which channels, tend to
 * be opened) and how many guesses are fetched at each moment it guesses (none, while they
 * keep missing).
 */

/** Where a guess came from. */
enum class GuessReason {
    /** A video you started lately and didn't finish. */
    Unfinished,

    /** Among the newest in Watch later. */
    WatchLater,

    /** Near the top of For you. */
    ForYou,

    /** A new upload in Subscriptions. */
    NewUpload,

    /**
     * For a channel you're working through in order: the oldest of its uploads after the
     * newest one you've finished ([nextInLine]).
     */
    NextInLine,

    /** Near the top of the Up next list of the video you're watching. */
    UpNext,

    /** On screen near the top of a list you stopped scrolling ([GuessMoment.ListSettled]). */
    OnScreen,
}

/** When a guess was made: each moment keeps its own score, so one that keeps missing stops fetching by itself. */
enum class GuessMoment {
    /** The app came onto the screen. */
    AppOpen,

    /** The video playing is near its end: what you'll open from its Up next list. */
    VideoEnding,

    /**
     * You picked a channel in the Subscriptions list: the video of it you'll open. Older
     * records only: its list stopping ([ListSettled]) now guesses that, with [leftOffOrNext].
     */
    ChannelPicked,

    /** For you loaded afresh (pulled down, or back after a while): what's at its top. */
    ForYouLoaded,

    /**
     * A list stopped scrolling: the videos on screen in the places you usually tap there. Its
     * guesses are scored by list ([Guess.list]) and by round, not by rank ([listFetches]).
     */
    ListSettled,
}

/** A video that could be guessed: where it came from, and how far down that list it is (0 at the top). */
data class Candidate(val video: VideoItem, val reason: GuessReason, val position: Int)

/** One guess, and whether it was right. */
data class Guess(
    val videoId: String,
    val at: Long,
    val reason: GuessReason,
    /** Its video's channel ([channelKey]). */
    val channel: String,
    /** 1 for the likeliest of its round, then 2, 3. */
    val rank: Int,
    /** Its details were fetched. If not, it was only noted, to see whether it would have been right. */
    val fetched: Boolean,
    /** Opened within [GuessLog.WINDOW_MS] of being guessed. */
    val used: Boolean = false,
    val moment: GuessMoment = GuessMoment.AppOpen,
    /** The list it was on screen in ([GuessMoment.ListSettled]); null for the other moments. */
    val list: OpenSource? = null,
)

/**
 * A video you opened: whether a guess had it ready, how long its details took (-1 until it
 * started), where you opened it from (null in older records), and where it was in that
 * list (0 at the top; -1 when not known, or not from a list).
 */
data class Opened(
    val videoId: String,
    val at: Long,
    val ready: Boolean,
    val detailsMs: Long = -1,
    val source: OpenSource? = null,
    val position: Int = -1,
)

/** The guesses and opened videos of the last [KEEP_MS]. */
data class GuessLog(
    val guesses: List<Guess> = emptyList(),
    val opens: List<Opened> = emptyList(),
    /** Nothing is fetched before this time: YouTube was limiting requests. */
    val pausedUntil: Long = 0,
) {
    companion object {
        /**
         * How long a guess counts: as long as the app keeps a video's details
         * (YouTubeRepository). Opened later, it wouldn't have been ready: a miss.
         */
        const val WINDOW_MS = 30 * 60 * 1000L

        const val KEEP_DAYS = 30
        const val KEEP_MS = KEEP_DAYS * 24 * 60 * 60 * 1000L

        /**
         * The newest guesses kept, of any kind: the scoring goes by the latest ones. A list
         * stopping adds 4 to 7, so they reach back about 10 days.
         */
        const val MAX_RECORDS = 500

        /**
         * The fetched guesses kept besides, older than those, and the videos opened: the
         * Ready card counts them over all [KEEP_DAYS] days, also when the app is used a lot.
         */
        const val MAX_FETCHED = 2_000
        const val MAX_OPENS = 2_000

        /** Guesses made when the app opens, the likeliest first. At most these many are fetched. */
        const val GUESSES = 3

        /**
         * Guesses made at the other moments ([GuessMoment]), from one list, to begin with; for
         * Up next and For you, then as deep as your taps in them go ([TapPositions.depth]).
         */
        const val MOMENT_GUESSES = 2

        /** The most guesses made at once, and so the most ranks whose score decides what's fetched. */
        const val MAX_GUESSES = 5

        /** How many of a rank's latest settled guesses decide whether it's fetched. */
        const val RECENT = 20

        /** With fewer settled guesses at a rank than this it's too early to tell: only the first is fetched. */
        const val MIN_SETTLED = 8

        /** A rank's guesses are fetched while at least this share of its recent ones are opened. */
        const val FETCH_RATE = 0.2

        /**
         * How many from the top of a list are got ready when it stops scrolling, before your
         * taps there say how deep you usually go; and the most, however deep that is.
         */
        const val LIST_GUESSES = 4
        const val MAX_LIST_GUESSES = 6

        /**
         * A list's videos are fetched while at least this share of its recent rounds (the times
         * it stopped with videos to get ready) had one of them opened. Lower than [FETCH_RATE]:
         * a round gets several ready, and one opened is a hit.
         */
        const val LIST_FETCH_RATE = 0.1

        /** The usual wait for a video's details, before any has been measured (on the emulator: 1.2–1.4 s). */
        const val TYPICAL_DETAILS_MS = 1_300L
    }
}

/** Settled: opened, or too old to be (a miss). */
fun Guess.settled(now: Long): Boolean = used || now - at > GuessLog.WINDOW_MS

/** The videos guessed in the last [GuessLog.WINDOW_MS] that haven't been opened: not guessed again meanwhile. */
fun GuessLog.unsettledIds(now: Long): Set<String> = guesses.filter { !it.settled(now) }.mapTo(HashSet()) { it.videoId }

/**
 * Not to be guessed when a list stops: the videos fetched in the last [GuessLog.WINDOW_MS]
 * and not opened yet, while they're still ready ([kept]: the app keeps only the last few
 * videos' details), those a list stopping already guessed (its score counts each video once),
 * and those opened meanwhile (the one playing, say). One the other moments only noted can
 * still be fetched.
 */
fun GuessLog.readyOrOnScreenIds(now: Long, kept: (videoId: String) -> Boolean = { true }): Set<String> =
    guesses.filter { !it.settled(now) && ((it.fetched && kept(it.videoId)) || it.moment == GuessMoment.ListSettled) }.mapTo(HashSet()) { it.videoId } +
        opens.filter { now - it.at in 0..GuessLog.WINDOW_MS }.map { it.videoId }

// --- What to guess ---------------------------------------------------------------------

/** Per kind of candidate. */
private const val PER_SOURCE = 5

/** Started this recently, and between 5% and 90% of the way in: unfinished. */
private const val UNFINISHED_MS = 14 * 24 * 60 * 60 * 1000L

/**
 * What could be guessed, from what the app has at hand: videos you started lately and
 * didn't finish, the newest in Watch later, the top of For you, and the newest uploads in
 * Subscriptions (not Shorts).
 */
fun candidates(
    history: Collection<WatchEntry>,
    watchLater: List<VideoItem>,
    forYou: List<VideoItem>,
    feed: List<VideoItem>,
    now: Long,
): List<Candidate> {
    val unfinished = history
        .filter { isUnfinished(it, now) }
        .sortedByDescending { it.lastWatchedAt }
        .map { it.video }
    val newest = feed.filterNot { it.isShort }.sortedByDescending { it.uploadedAtMs }
    return listOf(
        GuessReason.Unfinished to unfinished,
        GuessReason.WatchLater to watchLater,
        GuessReason.ForYou to forYou,
        GuessReason.NewUpload to newest,
        GuessReason.NextInLine to nextInLine(history, feed),
    ).flatMap { (reason, videos) -> videos.take(PER_SOURCE).mapIndexed { i, video -> Candidate(video, reason, i) } }
}

/** The top of the Up next list of the video you're watching. */
fun upNextCandidates(upNext: List<VideoItem>): List<Candidate> =
    upNext.take(PER_SOURCE).mapIndexed { i, v -> Candidate(v, GuessReason.UpNext, i) }

/**
 * The videos on screen in a list that stopped scrolling ([shown]: each with its place in the
 * list, 0 at the top), in the first [depth] places, not finished: the places you tap most
 * often in [source]'s list first ([TapPositions]).
 */
fun onScreenCandidates(
    shown: List<Pair<VideoItem, Int>>,
    source: OpenSource,
    depth: Int,
    history: Collection<WatchEntry>,
    taps: TapPositions,
): List<Candidate> {
    val finished = history.filter { it.isWatched }.mapNotNullTo(HashSet()) { videoIdOf(it.video.url) }
    return shown
        .filter { (video, position) -> position in 0 until depth && videoIdOf(video.url).let { it != null && it !in finished } }
        .sortedByDescending { (_, position) -> taps.share(source, position) }
        .distinctBy { (video, _) -> videoIdOf(video.url) }
        .map { (video, position) -> Candidate(video, GuessReason.OnScreen, position) }
}

/** The top of For you, as it loaded. */
fun forYouCandidates(forYou: List<VideoItem>): List<Candidate> =
    forYou.take(PER_SOURCE).mapIndexed { i, v -> Candidate(v, GuessReason.ForYou, i) }

/**
 * The video of the channel at [channelUrl] you're likely to open, having picked it in the
 * Subscriptions list, likeliest first: one of its you started lately and didn't finish (where
 * you left off), then the one after the last you finished, when you watch it in order
 * ([nextInLine]), then its newest upload you haven't finished (not Shorts).
 */
fun channelCandidates(channelUrl: String, history: Collection<WatchEntry>, feed: List<VideoItem>, now: Long): List<Candidate> {
    val own = feed.filter { it.channelUrl == channelUrl }
    val finished = history.filter { it.isWatched }.mapNotNullTo(HashSet()) { videoIdOf(it.video.url) }
    val unfinished = history
        .filter { it.video.channelUrl == channelUrl && isUnfinished(it, now) }
        .sortedByDescending { it.lastWatchedAt }
        .map { Candidate(it.video, GuessReason.Unfinished, 0) }
    val next = nextInLine(history, own).map { Candidate(it, GuessReason.NextInLine, 0) }
    val newest = own.filterNot { it.isShort || videoIdOf(it.url) in finished }
        .sortedByDescending { it.uploadedAtMs }
        .take(1)
        .map { Candidate(it, GuessReason.NewUpload, 0) }
    return (unfinished + next + newest).distinctBy { videoIdOf(it.video.url) }
}

/**
 * With the channel at [channelUrl] picked in the Subscriptions list, whose videos are [list]:
 * where you left off in it (one you started lately and didn't finish), else the one after the
 * last you finished ([nextInLine]); null when there's neither. It can be anywhere in [list].
 */
fun leftOffOrNext(channelUrl: String, history: Collection<WatchEntry>, list: List<VideoItem>, now: Long): Candidate? =
    channelCandidates(channelUrl, history, list, now).firstOrNull { it.reason != GuessReason.NewUpload }

/** Started lately and between 5% and 90% of the way in. */
private fun isUnfinished(e: WatchEntry, now: Long) =
    !e.isWatched && e.fraction in 0.05f..0.9f && now - e.lastWatchedAt in 0..UNFINISHED_MS

/**
 * For each channel in [feed] you're behind on, the video after the last one you finished:
 * the oldest of its uploads (not Shorts) newer than the newest upload of it you've finished,
 * that you haven't finished. The channels you finished one of most recently come first.
 *
 * A channel is left out when you've watched none of its videos, when you're up to date, or
 * when you're further behind than [feed] goes back (its RSS has the last 15 or so uploads):
 * then the next one isn't in it, and the oldest that is would be a guess too far ahead.
 */
fun nextInLine(history: Collection<WatchEntry>, feed: List<VideoItem>): List<VideoItem> {
    val finished = history.filter { it.isWatched }
    val finishedIds = finished.mapNotNullTo(HashSet()) { videoIdOf(it.video.url) }
    return feed.filterNot { it.isShort || it.uploadedAtMs <= 0 }
        .groupBy { it.channelUrl ?: return@groupBy null }
        .mapNotNull { (channel, uploads) ->
            if (channel == null) return@mapNotNull null
            // The newest upload of the channel you've finished, and when you finished it.
            val last = finished.filter { it.video.channelUrl == channel && it.video.uploadedAtMs > 0 }
                .maxByOrNull { it.video.uploadedAtMs } ?: return@mapNotNull null
            val oldestInFeed = uploads.minOf { it.uploadedAtMs }
            if (last.video.uploadedAtMs < oldestInFeed) return@mapNotNull null // behind beyond the feed
            val next = uploads.filter { it.uploadedAtMs > last.video.uploadedAtMs && videoIdOf(it.url) !in finishedIds }
                .minByOrNull { it.uploadedAtMs } ?: return@mapNotNull null
            next to last.lastWatchedAt
        }
        .sortedByDescending { it.second }
        .map { it.first }
}

/**
 * The candidates, likeliest first, each video once and none you've finished: how likely
 * its channel is to be watched at this hour ([channelHabits]), times how often guesses of
 * its kind and of its channel have been opened, times how often you tap a video at its
 * place in its list ([TapPositions]: the top, at first).
 */
fun rankCandidates(
    candidates: List<Candidate>,
    history: Collection<WatchEntry>,
    log: GuessLog,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): List<Candidate> {
    val habits = channelHabits(history, now, zone)
    val settled = log.guesses.filter { it.settled(now) }
    val byReason = settled.groupBy { it.reason }
    val byChannel = settled.groupBy { it.channel }
    val finished = history.filter { it.isWatched }.mapNotNullTo(HashSet()) { videoIdOf(it.video.url) }
    val taps = tapPositions(log.opens)
    return candidates
        .mapNotNull { c -> videoIdOf(c.video.url)?.let { id -> Triple(c, id, c.video.channelKey()) } }
        .filter { (_, id, _) -> id !in finished }
        .map { (c, id, channel) ->
            val score = habits.of(channel) * openedRate(byReason[c.reason]) * openedRate(byChannel[channel]) *
                taps.share(c.reason.list, c.position)
            Triple(c, id, score)
        }
        .sortedByDescending { it.third }
        .distinctBy { it.second }
        .map { it.first }
}

/** The list a kind of guess comes from, as you'd open from it; null for kinds that aren't the order of a list you see. */
private val GuessReason.list: OpenSource?
    get() = when (this) {
        GuessReason.ForYou -> OpenSource.ForYou
        GuessReason.UpNext -> OpenSource.UpNext
        GuessReason.WatchLater -> OpenSource.WatchLater
        GuessReason.NewUpload -> OpenSource.Subscriptions
        GuessReason.Unfinished, GuessReason.NextInLine, GuessReason.OnScreen -> null
    }

// --- Where in a list you tap --------------------------------------------------------------

/** Positions counted in a list: the first ten (0 at the top); a tap further down counts as the tenth. */
private const val POSITIONS = 10

/** How many taps' worth "the higher up, the likelier" counts for, before your own taps outweigh it. */
private const val PRIOR_TAPS = 4.0

/** Taps in a list before how deep they go decides how many to guess there. */
private const val MIN_TAPS = 5

/** Guess deep enough to cover this share of your taps in a list. */
private const val COVER = 0.7

/** "The higher up, the likelier", before there are taps to go on: a video halves in likeliness by the third place. */
private val defaultShares: DoubleArray = DoubleArray(POSITIONS) { 1.0 / (1 + 0.5 * it) }.let { w -> DoubleArray(POSITIONS) { w[it] / w.sum() } }

/**
 * Where in each list you tap the video you open (by [OpenSource]), from the videos you opened
 * lately whose place in their list was noted: how likely a tap is at each place, and so how
 * many from the top to guess.
 */
class TapPositions internal constructor(private val counts: Map<OpenSource, IntArray>) {

    /**
     * How likely a tap at [position] in [source]'s list is (the shares of all places add up to
     * 1): yours, blended with "the higher up, the likelier" while there are few. Null [source]:
     * only the latter.
     */
    fun share(source: OpenSource?, position: Int): Double {
        val p = position.coerceIn(0, POSITIONS - 1)
        val c = source?.let { counts[it] } ?: return defaultShares[p]
        return (c[p] + PRIOR_TAPS * defaultShares[p]) / (c.sum() + PRIOR_TAPS)
    }

    /**
     * How many places from the top cover [COVER] of your taps in [source]'s list (1 when you
     * nearly always take the first), or null before there are [MIN_TAPS] of them.
     */
    fun usual(source: OpenSource): Int? {
        val c = counts[source] ?: return null
        val n = c.sum()
        if (n < MIN_TAPS) return null
        var covered = 0
        c.forEachIndexed { i, taps ->
            covered += taps
            if (covered >= COVER * n) return i + 1
        }
        return POSITIONS
    }

    /** How many to guess in [source]'s list: as deep as your taps there usually go, up to [max]; [default] before there are enough. */
    fun depth(source: OpenSource, default: Int, max: Int = GuessLog.MAX_GUESSES): Int = usual(source)?.coerceIn(1, max) ?: default
}

/** Where in their lists the videos in [opens] were tapped (those noted). */
fun tapPositions(opens: List<Opened>): TapPositions {
    val counts = HashMap<OpenSource, IntArray>()
    opens.forEach { o ->
        val source = o.source ?: return@forEach
        if (o.position < 0) return@forEach
        counts.getOrPut(source) { IntArray(POSITIONS) }[o.position.coerceAtMost(POSITIONS - 1)]++
    }
    return TapPositions(counts)
}

/**
 * How often guesses were opened, nudged towards half when there are few: no guesses count
 * as 1 in 2, and one miss doesn't rule anything out.
 */
private fun openedRate(guesses: List<Guess>?): Double =
    ((guesses?.count { it.used } ?: 0) + 1.0) / ((guesses?.size ?: 0) + 2.0)

/** How likely each channel is to be watched now; see [channelHabits]. */
class Habits internal constructor(
    private val nearNow: Map<String, Double>,
    private val nearTotal: Double,
    private val anytime: Map<String, Int>,
    private val anytimeTotal: Int,
) {
    fun of(channel: String): Double {
        val share = (anytime[channel] ?: 0).toDouble() / anytimeTotal.coerceAtLeast(1)
        return ((nearNow[channel] ?: 0.0) + BLEND * share) / (nearTotal + BLEND) + FLOOR
    }

    private companion object {
        /** How many videos' worth the share at any hour counts for, when there are few around this hour. */
        const val BLEND = 2.0

        /** A channel you haven't watched can still be guessed, just last. */
        const val FLOOR = 0.02
    }
}

/** History this recent says what you watch at this hour. */
private const val HABIT_DAYS = 60L

/**
 * How likely each channel is to be watched now, from the watch history (when you last watched
 * each video, in the last [HABIT_DAYS] days): its share of the videos watched around this
 * hour of the day, an hour either side counting half, blended with its share at any hour.
 */
fun channelHabits(history: Collection<WatchEntry>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Habits {
    val hourNow = Instant.ofEpochMilli(now).atZone(zone).hour
    val nearNow = HashMap<String, Double>()
    var nearTotal = 0.0
    val anytime = HashMap<String, Int>()
    var anytimeTotal = 0
    history.forEach { e ->
        if (now - e.lastWatchedAt !in 0..HABIT_DAYS * 24 * 60 * 60 * 1000) return@forEach
        val channel = e.channelKey()
        anytime.merge(channel, 1, Int::plus)
        anytimeTotal++
        val apart = abs(Instant.ofEpochMilli(e.lastWatchedAt).atZone(zone).hour - hourNow).let { minOf(it, 24 - it) }
        val weight = when (apart) {
            0 -> 1.0
            1 -> 0.5
            else -> 0.0
        }
        if (weight > 0) {
            nearNow.merge(channel, weight, Double::plus)
            nearTotal += weight
        }
    }
    return Habits(nearNow, nearTotal, anytime, anytimeTotal)
}

/**
 * How many of a round's guesses at [moment] to fetch: the leading ranks whose latest settled
 * guesses at that moment (fetched or only noted: both are checked) were opened at least
 * [GuessLog.FETCH_RATE] of the time. Before a rank has [GuessLog.MIN_SETTLED] of them, only
 * the first is fetched. None while paused. So guessing wrong stops the fetching, and guessing
 * right (guesses are still made, and checked) starts it again, at each moment on its own.
 */
fun fetchCount(log: GuessLog, now: Long, moment: GuessMoment = GuessMoment.AppOpen): Int {
    if (now < log.pausedUntil) return 0
    var count = 0
    val atMoment = log.guesses.filter { it.moment == moment }
    for (rank in 1..GuessLog.MAX_GUESSES) {
        val recent = atMoment.filter { it.rank == rank && it.settled(now) }.sortedByDescending { it.at }.take(GuessLog.RECENT)
        val fetch = if (recent.size < GuessLog.MIN_SETTLED) rank == 1
        else recent.count { it.used } >= GuessLog.FETCH_RATE * recent.size
        if (!fetch) break
        count = rank
    }
    return count
}

/**
 * The latest [GuessLog.RECENT] settled rounds of [list] stopping ([GuessMoment.ListSettled]:
 * its guesses made together, fetched or only noted), newest first: whether one of each was opened.
 */
fun listRounds(log: GuessLog, list: OpenSource, now: Long): List<Boolean> = log.guesses
    .filter { it.moment == GuessMoment.ListSettled && it.list == list }
    .groupBy { it.at }
    .filterValues { round -> round.all { it.settled(now) } }
    .toList()
    .sortedByDescending { (at, _) -> at }
    .take(GuessLog.RECENT)
    .map { (_, round) -> round.any { it.used } }

/**
 * Whether the videos on screen in [list] are fetched when it stops: while at least
 * [GuessLog.LIST_FETCH_RATE] of its recent rounds had one opened, and before there are
 * [GuessLog.MIN_SETTLED] of them. Not while paused. Like the other moments, it keeps guessing
 * when it stops fetching, and starts again once those guesses would have been opened.
 */
fun listFetches(log: GuessLog, list: OpenSource, now: Long): Boolean {
    if (now < log.pausedUntil) return false
    val rounds = listRounds(log, list, now)
    return rounds.size < GuessLog.MIN_SETTLED || rounds.count { it } >= GuessLog.LIST_FETCH_RATE * rounds.size
}

// --- Keeping score -----------------------------------------------------------------------

fun GuessLog.guessed(new: List<Guess>, now: Long): GuessLog = copy(guesses = guesses + new).trimmed(now)

/** [guess] turned out not to be fetched after all (the video's gone, or no connection). */
fun GuessLog.notFetched(guess: Guess): GuessLog =
    copy(guesses = guesses.map { if (it.videoId == guess.videoId && it.at == guess.at) it.copy(fetched = false) else it })

/**
 * [videoId] was opened (from [source], at [position] in its list): its guesses of the last
 * [GuessLog.WINDOW_MS] were right, and it was ready if one of them was fetched and its details
 * were still [kept] (the app keeps only the last few videos').
 */
fun GuessLog.opened(videoId: String, now: Long, source: OpenSource? = null, position: Int = -1, kept: Boolean = true): GuessLog {
    var ready = false
    val marked = guesses.map { g ->
        if (g.videoId != videoId || g.used || now - g.at !in 0..GuessLog.WINDOW_MS) return@map g
        if (g.fetched && kept) ready = true
        g.copy(used = true)
    }
    return copy(guesses = marked, opens = opens + Opened(videoId, now, ready, source = source, position = position)).trimmed(now)
}

/** How long [videoId]'s details took when it was opened (lately). */
fun GuessLog.started(videoId: String, detailsMs: Long, now: Long): GuessLog {
    val i = opens.indexOfLast { it.videoId == videoId && it.detailsMs < 0 && now - it.at in 0..10 * 60 * 1000L }
    if (i < 0) return this
    return copy(opens = opens.toMutableList().apply { set(i, get(i).copy(detailsMs = detailsMs)) })
}

private fun GuessLog.trimmed(now: Long): GuessLog {
    val recent = guesses.filter { now - it.at <= GuessLog.KEEP_MS }
    // The newest ones for the scoring; of those before them only the fetched ones, for the numbers.
    val olderFetched = recent.dropLast(GuessLog.MAX_RECORDS).filter { it.fetched }.takeLast(GuessLog.MAX_FETCHED)
    return copy(
        guesses = olderFetched + recent.takeLast(GuessLog.MAX_RECORDS),
        opens = opens.filter { now - it.at <= GuessLog.KEEP_MS }.takeLast(GuessLog.MAX_OPENS),
    )
}

// --- The numbers -------------------------------------------------------------------------

/**
 * For the Analytics tab: how the guessing went, over the last 30 days (all the log keeps), or
 * the part of them [guessStats] was asked for. What it does now ([moments], [lists]) is over
 * its latest guesses, whenever they were.
 */
data class GuessStats(
    /** Videos opened, and how many of them were ready. */
    val opened: Int,
    val ready: Int,
    /** About how much waiting the ready ones saved. */
    val savedMs: Long,
    /** Fetched guesses that are settled. */
    val fetched: Int,
    /** The same by where the guesses came from, the most fetched first, with how many of them were opened. */
    val byReason: List<ReasonScore>,
    val pausedUntil: Long,
    /** The same, for each moment it guesses at that it has guessed at. */
    val moments: List<MomentScore> = emptyList(),
    /** The videos opened, and how many were ready, by where they were opened from (those recorded), the most first. */
    val bySource: List<SourceReady> = emptyList(),
    /** For each list that has stopped with videos to get ready: whether it fetches now, and how its rounds went. */
    val lists: List<ListScore> = emptyList(),
)

/** One list stopping ([GuessMoment.ListSettled]): whether it fetches now, and its latest settled rounds and how many had one opened. */
data class ListScore(val list: OpenSource, val fetching: Boolean, val rounds: Int, val roundsUsed: Int)

data class ReasonScore(val reason: GuessReason, val fetched: Int, val used: Int)

/** At one [moment]: how many guesses it fetches now, and its latest settled first guesses and how many were opened. */
data class MomentScore(val moment: GuessMoment, val fetching: Int, val recent: Int, val recentUsed: Int)

/**
 * Videos opened from one place, how many of them were ready, and how many places from the
 * top of its list cover most of your taps there ([TapPositions.usual]; null before there are enough).
 */
data class SourceReady(val source: OpenSource, val opened: Int, val ready: Int, val usualDepth: Int? = null)

/**
 * How the guessing went: the videos opened and the guesses made from [from] to [until] (null:
 * as far as the log goes, and now), each by its own time (a guess made just before [from] and
 * opened after it counts as an open, not as a guess). How far down each list you usually tap,
 * and the usual wait a ready video saves, are over all of the log, as the guessing goes by
 * them (Prefetcher).
 */
fun guessStats(log: GuessLog, now: Long, from: Long? = null, until: Long? = null): GuessStats {
    fun inTime(at: Long) = (from == null || at >= from) && (until == null || at < until)
    val kept = log.opens.filter { now - it.at <= GuessLog.KEEP_MS }
    val opens = kept.filter { inTime(it.at) }
    // A ready video saved the usual wait: the median of the others' (the ones measured), over
    // all of the log, not only this time (a few, or none, would make it up).
    val waits = kept.filter { !it.ready && it.detailsMs >= 0 }.map { it.detailsMs }.sorted()
    val usual = if (waits.isEmpty()) GuessLog.TYPICAL_DETAILS_MS else waits[waits.size / 2]
    val saved = opens.filter { it.ready && it.detailsMs >= 0 }.sumOf { (usual - it.detailsMs).coerceAtLeast(0) }
    val settled = log.guesses.filter { it.fetched && it.settled(now) && inTime(it.at) }
    fun firstGuesses(moment: GuessMoment) = log.guesses
        .filter { it.moment == moment && it.rank == 1 && it.settled(now) }.sortedByDescending { it.at }.take(GuessLog.RECENT)
    val moments = GuessMoment.entries
        // A list stopping is scored by list (lists); a picked channel is one of those now.
        .filter { m -> m != GuessMoment.ListSettled && m != GuessMoment.ChannelPicked && (m == GuessMoment.AppOpen || log.guesses.any { it.moment == m }) }
        .map { m -> firstGuesses(m).let { r -> MomentScore(m, fetchCount(log, now, m), r.size, r.count { it.used }) } }
    return GuessStats(
        opened = opens.size,
        ready = opens.count { it.ready },
        savedMs = saved,
        fetched = settled.size,
        byReason = settled.groupBy { it.reason }
            .map { (reason, guesses) -> ReasonScore(reason, guesses.size, guesses.count { it.used }) }
            .sortedWith(compareByDescending<ReasonScore> { it.fetched }.thenBy { it.reason.ordinal }),
        pausedUntil = log.pausedUntil,
        moments = moments,
        bySource = tapPositions(log.opens).let { taps ->
            opens.filter { it.source != null }.groupBy { it.source!! }
                .map { (source, o) -> SourceReady(source, o.size, o.count { it.ready }, taps.usual(source)) }
        }
            .sortedWith(compareByDescending<SourceReady> { it.opened }.thenBy { it.source.ordinal }),
        lists = log.guesses.mapNotNullTo(LinkedHashSet()) { g -> g.list.takeIf { g.moment == GuessMoment.ListSettled } }
            .sortedBy { it.ordinal }
            .map { list -> listRounds(log, list, now).let { r -> ListScore(list, listFetches(log, list, now), r.size, r.count { it }) } },
    )
}

// --- The file ------------------------------------------------------------------------------

internal fun GuessLog.toJson(): String = JSONObject()
    .put(
        "guesses",
        JSONArray().apply {
            guesses.forEach { g ->
                put(
                    JSONObject().put("id", g.videoId).put("at", g.at).put("reason", g.reason.name).put("channel", g.channel)
                        .put("rank", g.rank).put("fetched", g.fetched).put("used", g.used).put("moment", g.moment.name)
                        .put("list", g.list?.name ?: JSONObject.NULL),
                )
            }
        },
    )
    .put(
        "opens",
        JSONArray().apply {
            opens.forEach { o ->
                put(
                    JSONObject().put("id", o.videoId).put("at", o.at).put("ready", o.ready).put("details", o.detailsMs)
                        .put("source", o.source?.name ?: JSONObject.NULL).put("pos", o.position),
                )
            }
        },
    )
    .put("pausedUntil", pausedUntil)
    .toString()

/** The log as saved; a record that can't be read is left out. */
internal fun guessLogFromJson(text: String): GuessLog {
    val o = JSONObject(text)
    val guesses = o.optJSONArray("guesses") ?: JSONArray()
    val opens = o.optJSONArray("opens") ?: JSONArray()
    return GuessLog(
        guesses = (0 until guesses.length()).mapNotNull { i ->
            runCatching {
                val g = guesses.getJSONObject(i)
                Guess(
                    videoId = g.getString("id"),
                    at = g.getLong("at"),
                    reason = GuessReason.valueOf(g.getString("reason")),
                    channel = g.optString("channel"),
                    rank = g.optInt("rank", 1),
                    fetched = g.optBoolean("fetched"),
                    used = g.optBoolean("used"),
                    // Older records were all made when the app opened.
                    moment = GuessMoment.entries.firstOrNull { it.name == g.optString("moment") } ?: GuessMoment.AppOpen,
                    list = if (g.isNull("list")) null else OpenSource.entries.firstOrNull { it.name == g.optString("list") },
                )
            }.getOrNull()
        },
        opens = (0 until opens.length()).mapNotNull { i ->
            runCatching {
                val p = opens.getJSONObject(i)
                Opened(
                    p.getString("id"), p.getLong("at"), p.optBoolean("ready"), p.optLong("details", -1),
                    source = if (p.isNull("source")) null else OpenSource.entries.firstOrNull { it.name == p.optString("source") },
                    position = p.optInt("pos", -1),
                )
            }.getOrNull()
        },
        pausedUntil = o.optLong("pausedUntil"),
    )
}
