package com.antenna.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Gets the videos you're likely to open ready before you tap them. Most of the wait when a
 * video starts is fetching its details and links (1–3 s; buffering is a fraction of that),
 * so at the moments you're about to pick one it guesses a few (Guesses.kt) and fetches their
 * details: only those, a few small requests each, never any video. The moments: the app
 * opening, the video playing nearing its end (its Up next list), For you loading afresh, and
 * any list of videos stopping scrolling: what's on screen in the places you usually tap there,
 * and with a channel picked in the Subscriptions list, where you left off in it. Each keeps
 * its own score, and a list stopping keeps one for each list.
 *
 * Every guess is checked against what you open, fetched or not, and kept with the score in
 * a file in the app's files (nothing leaves the phone). That decides what's guessed, and
 * how many guesses are fetched: none, once they keep missing, until the ones it still makes
 * would have been right. A YouTube limit pauses it for a day. Settings can turn it off; the
 * Analytics tab shows how it's doing.
 */
class Prefetcher private constructor(context: Context) {

    private val file = AtomicFile(File(context.filesDir, "guesses.json"))
    private val prefs = Prefs(context)
    private val history = WatchHistoryStore.get(context)
    private val subscriptions = SubscriptionStore.get(context)
    private val watchLater = WatchLaterStore.get(context)
    private val feedCache = FeedCache(context)

    /** One change at a time, in the order they come; the file is read first. */
    private val oneAtATime = Dispatchers.IO.limitedParallelism(1)
    private val serial = CoroutineScope(SupervisorJob() + oneAtATime)
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _log = MutableStateFlow(GuessLog())
    val log: StateFlow<GuessLog> = _log.asStateFlow()

    /** The lists the screens show, as candidates (For you's, Subscriptions'). */
    private val shown = ConcurrentHashMap<GuessReason, List<VideoItem>>()
    private var lastRound = 0L
    private var round: Job? = null

    init {
        serial.launch { _log.value = read() }
    }

    /** What a screen shows: candidates for the next guesses. */
    fun shows(reason: GuessReason, videos: List<VideoItem>) {
        shown[reason] = videos.take(MAX_SHOWN)
    }

    /**
     * The app came onto the screen: guess, and fetch what's worth it, once its screens have
     * had a moment to show their lists. Not again within [MIN_GAP_MS].
     */
    @Synchronized
    fun onAppOpened() {
        val now = System.currentTimeMillis()
        if (!prefs.prefetch || round?.isActive == true || now - lastRound < MIN_GAP_MS) return
        lastRound = now
        round = work.launch {
            delay(SETTLE_MS)
            guess()
        }
    }

    private suspend fun guess() {
        history.awaitLoaded()
        val now = System.currentTimeMillis()
        val entries = history.entries.value.values
        val subscribed = subscriptions.channels.value.mapTo(HashSet()) { it.url }
        // Subscriptions' list as the tab last showed it, or as it was saved if the tab hasn't been opened yet.
        val feed = shown[GuessReason.NewUpload] ?: feedCache.read()?.items.orEmpty().filter { it.channelUrl in subscribed }
        val candidates = candidates(entries, watchLater.videos.value, shown[GuessReason.ForYou].orEmpty(), feed, now)
        val log = withContext(oneAtATime) { _log.value } // after the file is read, and changes so far
        val picks = rankCandidates(candidates, entries, log, now).filter { it.video.notIn(log.unsettledIds(now)) }.take(GuessLog.GUESSES)
        fetchGuesses(GuessMoment.AppOpen, picks, log, now)
    }

    /** The video playing is near its end: you're likely to open one at the top of its [upNext] list. */
    fun onVideoEnding(upNext: List<VideoItem>) = roundAt(GuessMoment.VideoEnding, OpenSource.UpNext) { entries, log, now ->
        rankCandidates(upNextCandidates(upNext), entries, log, now)
    }

    /** For you loaded afresh, as [list]: you're likely to open one at its top. */
    fun onForYouLoaded(list: List<VideoItem>) = roundAt(GuessMoment.ForYouLoaded, OpenSource.ForYou) { entries, log, now ->
        rankCandidates(forYouCandidates(list), entries, log, now)
    }

    /**
     * A list of videos from [source] stopped scrolling, with [shown] on screen (each with its
     * place in the list): the ones in the places you usually tap there get ready, as many as
     * your taps there usually go deep (TapPositions.depth), while that list's rounds keep
     * having one opened ([listFetches]). With [channel] picked in the Subscriptions list,
     * whose videos are [list], first where you left off in it, or the next in line
     * ([leftOffOrNext]), wherever it is in the list.
     */
    fun onListSettled(source: OpenSource, shown: List<Pair<VideoItem, Int>>, channel: String? = null, list: List<VideoItem> = emptyList()) {
        if (!prefs.prefetch || shown.isEmpty()) return
        work.launch {
            history.awaitLoaded()
            val now = System.currentTimeMillis()
            val log = withContext(oneAtATime) { _log.value }
            val taps = tapPositions(log.opens)
            val depth = taps.depth(source, GuessLog.LIST_GUESSES, GuessLog.MAX_LIST_GUESSES)
            val skip = log.readyOrOnScreenIds(now, kept = YouTubeRepository::hasDetails)
            val entries = history.entries.value.values
            val first = channel?.let { leftOffOrNext(it, entries, list, now) }
            val picks = (listOfNotNull(first) + onScreenCandidates(shown, source, depth, entries, taps))
                .distinctBy { videoIdOf(it.video.url) }
                .filter { it.video.notIn(skip) }
            val fetch = if (listFetches(log, source, now)) picks.size else 0
            fetchGuesses(GuessMoment.ListSettled, picks, log, now, fetch, list = source)
        }
    }

    /**
     * Guesses at [moment], from what [pick] says is likeliest, and fetches what's worth it.
     * From a [list] you tap videos in (Up next, For you): as many as your taps there usually
     * go deep (TapPositions.depth).
     */
    private fun roundAt(moment: GuessMoment, list: OpenSource?, pick: (Collection<WatchEntry>, GuessLog, Long) -> List<Candidate>) {
        if (!prefs.prefetch) return
        work.launch {
            history.awaitLoaded()
            val now = System.currentTimeMillis()
            val log = withContext(oneAtATime) { _log.value }
            val entries = history.entries.value.values
            val howMany = list?.let { tapPositions(log.opens).depth(it, GuessLog.MOMENT_GUESSES) } ?: GuessLog.MOMENT_GUESSES
            val picks = pick(entries, log, now).filter { it.video.notIn(log.unsettledIds(now)) }.take(howMany)
            fetchGuesses(moment, picks, log, now)
        }
    }

    /** Not a video already guessed, and still waiting to be opened. */
    private fun VideoItem.notIn(guessed: Set<String>): Boolean = videoIdOf(url)?.let { it !in guessed } == true

    /**
     * Notes [picks] as guesses at [moment] (from [list], for a list stopping), and fetches the
     * first [fetch]: by default as many as the moment's score says ([fetchCount]).
     */
    private suspend fun fetchGuesses(
        moment: GuessMoment,
        picks: List<Candidate>,
        log: GuessLog,
        now: Long,
        fetch: Int = fetchCount(log, now, moment),
        list: OpenSource? = null,
    ) {
        if (picks.isEmpty()) return
        val guesses = picks.mapIndexed { i, c ->
            Guess(videoIdOf(c.video.url)!!, now, c.reason, c.video.channelKey(), rank = i + 1, fetched = i < fetch, moment = moment, list = list)
        }
        change { it.guessed(guesses, now) }
        // Debug builds only (proguard-rules.pro): it names the videos.
        Log.d(TAG, "$moment${list?.let { " ($it)" }.orEmpty()}: guessed ${guesses.joinToString { "${it.videoId} (${it.reason})" }}; fetching $fetch")
        guesses.filter { it.fetched }.forEachIndexed { i, g ->
            try {
                YouTubeRepository.prefetch(watchUrl(g.videoId))
            } catch (e: CancellationException) {
                throw e
            } catch (_: ReCaptchaException) {
                // YouTube is limiting requests: no more guesses for a day, so it isn't the
                // guessing that keeps the limit going.
                Log.w(TAG, "YouTube is limiting requests: no fetching for a day")
                val rest = guesses.filter { it.fetched }.drop(i)
                change { log -> rest.fold(log.copy(pausedUntil = now + PAUSE_MS)) { l, r -> l.notFetched(r) } }
                return
            } catch (e: Exception) {
                Log.d(TAG, "Couldn't fetch ${g.videoId}: ${e.message}") // gone, or no connection
                change { it.notFetched(g) }
            }
        }
    }

    /**
     * You opened [url] from [source], at [position] in its list (-1: not from a list, or not
     * known): tapped it, or a link to it (not Back to it, or the player reopening it).
     */
    fun onVideoOpened(url: String, source: OpenSource? = null, position: Int = -1) {
        val id = videoIdOf(url) ?: return
        val now = System.currentTimeMillis()
        val kept = YouTubeRepository.hasDetails(id) // now, before the player asks for them
        change { it.opened(id, now, source, position, kept) }
    }

    /** The video at [url] started playing; fetching its details took [detailsMs]. */
    fun onVideoStarted(url: String, detailsMs: Long) {
        val id = videoIdOf(url) ?: return
        val now = System.currentTimeMillis()
        change { it.started(id, detailsMs, now) }
    }

    /** [videoId] was taken out of the history: its guesses, and its opening, go too. */
    fun forget(videoId: String) = change { log ->
        log.copy(guesses = log.guesses.filterNot { it.videoId == videoId }, opens = log.opens.filterNot { it.videoId == videoId })
    }

    /** The history was cleared: the score goes with it. */
    fun clear() = change { GuessLog() }

    private fun change(update: (GuessLog) -> GuessLog) {
        serial.launch {
            _log.value = update(_log.value)
            write(_log.value)
        }
    }

    private fun read(): GuessLog = try {
        guessLogFromJson(String(file.readFully()))
    } catch (_: FileNotFoundException) {
        GuessLog() // nothing guessed yet
    } catch (e: Exception) {
        Log.w(TAG, "Unreadable, starting afresh", e) // only the score: nothing to keep a copy of
        GuessLog()
    }

    private fun write(log: GuessLog) {
        var out: FileOutputStream? = null
        try {
            out = file.startWrite()
            out.write(log.toJson().toByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            out?.let(file::failWrite)
            Log.w(TAG, "Save failed", e)
        }
    }

    companion object {
        private const val TAG = "Prefetch"

        /** How long the screens get to show their lists after the app opens, before guessing. */
        private const val SETTLE_MS = 1_500L

        /** Coming back to the app within this doesn't guess again. */
        private const val MIN_GAP_MS = 10 * 60 * 1000L

        private const val PAUSE_MS = 24 * 60 * 60 * 1000L
        private const val MAX_SHOWN = 10

        @Volatile
        private var instance: Prefetcher? = null

        fun get(context: Context): Prefetcher =
            instance ?: synchronized(this) {
                instance ?: Prefetcher(context.applicationContext).also { instance = it }
            }
    }
}
