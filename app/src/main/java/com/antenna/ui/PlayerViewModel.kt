package com.antenna.ui

import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import android.net.ConnectivityManager
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import com.antenna.App
import com.antenna.data.Channel
import com.antenna.data.OpenSource
import com.antenna.data.Prefs
import com.antenna.data.SubscriptionStore
import com.antenna.data.WatchLogStore
import com.antenna.data.VideoItem
import com.antenna.data.WatchHistoryStore
import com.antenna.data.WatchLaterStore
import com.antenna.data.YouTubeRepository
import com.antenna.data.ageLabel
import com.antenna.data.formatDuration
import com.antenna.data.normalizeChannelUrl
import com.antenna.data.pick
import com.antenna.data.toVideoItem
import com.antenna.data.videoIdOf
import com.antenna.data.watchUrl
import com.antenna.data.youtubeVideoId
import com.antenna.player.RefreshLimit
import com.antenna.player.StreamPicker
import com.antenna.player.WatchTracker
import com.antenna.player.chaptersOf
import com.antenna.player.qualityOf
import com.antenna.sponsorblock.Segment
import com.antenna.sponsorblock.SponsorBlockClient
import com.antenna.sponsorblock.SponsorCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import com.antenna.net.Connectivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * The player, kept by MainActivity for as long as the app is open, so a video keeps playing
 * while you browse the tabs with it minimized (see PlayerSheet). It plays one video at a
 * time: opening another one replaces it.
 */
@OptIn(UnstableApi::class)
class PlayerViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {

    private companion object {
        /** Resume only if you got past this point and aren't basically finished. */
        const val RESUME_MIN_MS = 10_000L

        // Kept when Android ends the app in the background, so it comes back on the same video.
        const val STATE_URL = "player_url"
        const val STATE_BACK_STACK = "player_back_stack"
        const val STATE_EXPANDED = "player_expanded"
        const val STATE_FULLSCREEN = "player_fullscreen"
        const val STATE_SPEED = "player_speed"

        /** How far the controls' ⟲ and ⟳ (and double-tapping the video) go back and forward. */
        const val SEEK_INCREMENT_MS = 10_000L

        /** How far ahead the player buffers: it loads again below the first, and stops at the second. */
        const val MIN_BUFFER_MS = 15_000
        const val MAX_BUFFER_MS = 30_000

        /**
         * How much has to be buffered before a video starts: 1 s rather than Media3's 2.5 s, so
         * it starts sooner. After a stall it's still Media3's 5 s, so a slow connection doesn't
         * stall again straight away.
         */
        const val START_BUFFER_MS = 1_000

        const val TAG = "Player"
    }

    private val app get() = getApplication<Application>()
    private val prefs = Prefs(app)
    private val subscriptions = SubscriptionStore.get(app)
    private val history = WatchHistoryStore.get(app)
    private val watchLater = WatchLaterStore.get(app)
    private val sponsorBlock = SponsorBlockClient(App.http)
    private val watching = WatchTracker(history, WatchLogStore.get(app))
    private val connectivity = Connectivity.get(app)

    /**
     * The open video failed for want of a connection: its page didn't load, or it stopped and
     * couldn't get going again. How many times the device had come online
     * ([Connectivity.comebacks]) when the attempt that failed began, so it tries again the
     * next time ([retryWhenOnline]); null when nothing's waiting for that.
     */
    private val waitingForNetwork = MutableStateFlow<Int?>(null)

    /** Whether the open video plays once it's loaded: not when it came back paused, after Android ended the app. */
    private var playWhenLoaded = true

    val subscribedChannels: StateFlow<List<Channel>> get() = subscriptions.channels

    /** Ids of the videos saved to watch later (the player's Watch later button). */
    val watchLaterIds: StateFlow<Set<String>> get() = watchLater.ids

    /** The video that's open, or null when the player is closed. */
    var currentUrl by mutableStateOf<String?>(null)
        private set

    var uiState by mutableStateOf<PlayerUiState>(PlayerUiState.Loading)
        private set

    /** Covering the screen, or minimized to the bar above the tabs. */
    var expanded by mutableStateOf(saved[STATE_EXPANDED] ?: true)
        private set

    /** Fullscreen chosen with the player's button (a phone held sideways is fullscreen anyway). */
    var userFullscreen by mutableStateOf(saved[STATE_FULLSCREEN] ?: false)
        private set

    var isPlaying by mutableStateOf(false)
        private set

    /** Whether a play/pause button should show "play" (paused, ended, or failed). */
    var showPlayButton by mutableStateOf(true)
        private set

    /** The qualities the video can play in (e.g. 1080, 720), best first; empty while loading or live. */
    var qualities by mutableStateOf(emptyList<Int>())
        private set

    /** The quality picked in the player's menu, or null for Auto (the best up to the Settings max). */
    var chosenQuality by mutableStateOf<Int?>(null)
        private set

    /** The quality playing now ([qualityOf] its size), once it's known. */
    var playingQuality by mutableStateOf<Int?>(null)
        private set

    /**
     * How fast videos play, from the player's menu (1 is normal speed). It stays for the next
     * videos until it's changed, like YouTube's, and the sound keeps its pitch. Live streams play
     * at normal speed all the same ([load]).
     */
    var playbackSpeed by mutableFloatStateOf(saved[STATE_SPEED] ?: 1f)
        private set

    /**
     * Why the video stopped playing, when fetching fresh links didn't help (see
     * [onPlaybackError]); shown above its details, with Try again. Null while it plays.
     */
    var playbackError by mutableStateOf<String?>(null)
        private set

    private var exoPlayer: ExoPlayer? = null

    /** Made the first time a video opens, then reused for every video after it. */
    val player: ExoPlayer
        get() = exoPlayer ?: buildPlayer().also { exoPlayer = it }

    // current video
    private var currentVideo: VideoItem? = null
    private var currentInfo: StreamInfo? = null

    private var segments: List<Segment> = emptyList()
    private val allowed = mutableSetOf<String>()       // segments the user chose to watch
    private val reported = mutableSetOf<String>()      // skips already reported to SponsorBlock
    private var loadJob: Job? = null

    /** Looking the open video's segments up again, after Try again ([retrySegments]). */
    private var segmentsJob: Job? = null

    /** Fetching fresh stream links after a playback error ([refreshStreams]). */
    private var refreshJob: Job? = null

    /** How often this video's links are refreshed after an error, before giving up and showing it. */
    private val refreshLimit = RefreshLimit()

    // When the open video started loading, when its streams went to the player, and when its
    // first frame showed: for how long it took to start playing, logged then (logStart).
    private var openedAt = 0L
    private var preparedAt = 0L
    private var firstFrameAt = 0L

    /** The open video's start is still to be logged: it was opened to play straight away. */
    private var timingStart = false

    /**
     * Media3's renderers, with the emulator's own decoders (c2.goldfish) tried last: when an
     * app targets Android 17, they reject the input they're given (Codec2's "Invalid block data
     * in C2ConstLinearBlock"), and every video fails with ERROR_CODE_DECODING_FAILED. Android's
     * own decoders play the same videos. Phones and tablets don't have goldfish decoders, so
     * nothing changes on them.
     */
    private fun renderers() = DefaultRenderersFactory(app).setMediaCodecSelector { mimeType, secure, tunneling ->
        MediaCodecUtil.getDecoderInfos(mimeType, secure, tunneling).sortedBy { it.name.startsWith("c2.goldfish.") }
    }

    /** Videos you came from via "Up next", so Back goes to the previous one like YouTube. */
    private val backStack = ArrayDeque<String>()

    init {
        saved.get<String>(STATE_URL)?.let { url ->
            saved.get<ArrayList<String>>(STATE_BACK_STACK)?.let(backStack::addAll)
            // Paused, as it was when the app went to the background.
            show(url, addToBackStack = false, autoplay = false)
        }
    }

    private fun buildPlayer(): ExoPlayer = ExoPlayer.Builder(app, renderers())
        // 10 seconds back and forward, as on YouTube: the controls' buttons and double-tapping the video.
        .setSeekBackIncrementMs(SEEK_INCREMENT_MS)
        .setSeekForwardIncrementMs(SEEK_INCREMENT_MS)
        // Pause for calls and other apps' audio, and when headphones are unplugged
        // (instead of carrying on through the speaker).
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        // Buffer 15-30 s ahead instead of Media3's 50 s: what's buffered is downloaded for
        // nothing when you leave a video early (at 1080p, 50 s is some 15-30 MB).
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    MIN_BUFFER_MS,
                    MAX_BUFFER_MS,
                    START_BUFFER_MS,
                    DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
                )
                .build(),
        )
        // No wake lock: the screen stays on while a video plays (keepScreenOn) and leaving
        // the app pauses it, so the CPU never needs keeping awake. (Media3 now asks for one
        // by default; the manifest removes its WAKE_LOCK permission.)
        .setWakeMode(C.WAKE_MODE_NONE)
        .build()
        .apply {
            setPlaybackSpeed(playbackSpeed) // as it was before Android ended the app in the background
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) = onPlaybackError(error)

                override fun onRenderedFirstFrame() {
                    // Shown while it buffers, before it plays: of this video's streams only.
                    if (firstFrameAt == 0L && preparedAt >= openedAt) firstFrameAt = SystemClock.elapsedRealtime()
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        // It got going again, with another quality or the play button, say: there's
                        // nothing wrong anymore, and nothing to load again once back online.
                        playbackError = null
                        waitingForNetwork.value = null
                    }
                    if (state == Player.STATE_ENDED) saveProgress()
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    this@PlayerViewModel.isPlaying = playing
                    refreshLimit.onPlaying(playing, SystemClock.elapsedRealtime())
                    if (playing) {
                        logStart()
                        startSpan()
                    } else {
                        endSpan()
                        saveProgress()
                    }
                }

                // A seek (yours, or a SponsorBlock skip) ends the stretch where it was, and
                // starts the next where it lands: what was jumped over wasn't watched.
                override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                    if (reason != Player.DISCONTINUITY_REASON_SEEK && reason != Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) return
                    if (!watching.isWatching) return
                    endSpan(oldPosition.positionMs)
                    if (isPlaying) startSpan(newPosition.positionMs)
                }

                override fun onEvents(player: Player, events: Player.Events) {
                    showPlayButton = Util.shouldShowPlayButton(player)
                    playingQuality = player.videoSize.let { size ->
                        if (size.width > 0 && size.height > 0) qualityOf(size.width, size.height) else null
                    }
                }
            })
        }

    // --- Opening and closing ---------------------------------------------------------

    /**
     * A video tapped in a list ([source]): it replaces whatever is playing, and Back minimizes
     * it. If it can't be played, what the list said about it (its title, channel and
     * thumbnail) still shows.
     */
    fun open(video: VideoItem, source: OpenSource) = open(video.url, source, video)

    /**
     * Opens the video at [url]: a link from another app has only that, a list also its
     * [video]. At [startMs] when the link has a time (t=754), or else where you left off.
     */
    fun open(url: String, source: OpenSource, video: VideoItem? = null, startMs: Long? = null) {
        if (url.sameVideoAs(currentUrl)) {
            openedAgain(url, source)
            startMs?.let(::playFrom)
            expand()
            return
        }
        backStack.clear()
        watching.opened(url, source)
        show(url, addToBackStack = false, video = video, startMs = startMs)
        expand()
    }

    /**
     * A video in Up next ([video] as the list has it), a link from another app, or another
     * video linked in the description ([source]): the video that's playing goes on the back
     * stack, so Back returns to it.
     */
    fun openLink(url: String, source: OpenSource, video: VideoItem? = null, startMs: Long? = null) {
        if (!url.sameVideoAs(currentUrl)) {
            watching.opened(url, source)
            show(url, addToBackStack = true, video = video, startMs = startMs)
        } else {
            openedAgain(url, source)
            startMs?.let(::playFrom)
        }
        expand()
    }

    /** A link to the video that's open, with a time, or one of its chapters: plays it from there. */
    fun playFrom(ms: Long) {
        player.seekTo(ms)
        player.play()
    }

    /**
     * You opened [url], the video that's in the player already, from [source]. Taken out of the
     * history since it was opened, it goes back in, watched from here on. While it's still
     * loading there's nothing to do: that puts it in the history.
     */
    private fun openedAgain(url: String, source: OpenSource) {
        val video = currentVideo ?: return
        val info = currentInfo ?: return
        if (history.entryFor(video.url) != null) return
        watching.opened(url, source)
        history.record(video, positionMs = 0, durationMs = info.duration * 1000, related = upNextOf(info), category = info.category)
        saveProgress()
        if (isPlaying) startSpan() // without what played before
    }

    /** A stretch of watching starts, at [at] in the video. */
    private fun startSpan(at: Long = exoPlayer?.currentPosition ?: 0) {
        currentVideo?.let { watching.start(it, at, live = currentInfo?.let(StreamPicker::isLive) == true) }
    }

    /** The stretch of watching ends, at [at] in the video: into the watch log. */
    private fun endSpan(at: Long? = exoPlayer?.currentPosition) = watching.end(at)

    /** Stops the video and removes the player from the screen. */
    fun close() {
        endSpan()
        saveProgress()
        loadJob?.cancel()
        segmentsJob?.cancel()
        exoPlayer?.run {
            stop()
            clearMediaItems()
        }
        currentUrl = null
        currentVideo = null
        currentInfo = null
        qualities = emptyList()
        chosenQuality = null
        refreshJob?.cancel()
        refreshLimit.reset()
        playbackError = null
        waitingForNetwork.value = null
        segments = emptyList()
        allowed.clear()
        backStack.clear()
        uiState = PlayerUiState.Loading
        setFullscreen(false)
        expanded = true // the next video opens full size
        saved[STATE_URL] = null
        saved[STATE_BACK_STACK] = null
        saved[STATE_EXPANDED] = true
        history.flush()
    }

    fun expand() = updateExpanded(true)

    fun minimize() {
        setFullscreen(false)
        updateExpanded(false)
    }

    private fun updateExpanded(on: Boolean) {
        expanded = on
        saved[STATE_EXPANDED] = on
    }

    /** Back on the full-size player: leave fullscreen, then go back through Up next, then minimize. */
    fun back() {
        if (userFullscreen) {
            setFullscreen(false)
            return
        }
        val previous = backStack.removeLastOrNull()
        if (previous != null) show(previous, addToBackStack = false) else minimize()
    }

    /** Fullscreen chosen with the player's button, or left. */
    fun setFullscreen(on: Boolean) {
        userFullscreen = on
        saved[STATE_FULLSCREEN] = on
    }

    /**
     * Plays this video in [quality] (from [qualities]), or null for Auto. It carries on from
     * the same spot, playing or paused as it was.
     */
    fun setQuality(quality: Int?) {
        val info = currentInfo ?: return
        if (quality == chosenQuality) return
        chosenQuality = quality
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val (source, _) = pickStreams(info, quality)
            if (info !== currentInfo) return@launch // another video opened meanwhile
            val player = player
            val play = player.playWhenReady
            player.setMediaSource(source, player.currentPosition)
            player.prepare()
            player.playWhenReady = play
        }
    }

    /** Plays at [value] times normal speed, this video and the next ones (the player's menu). */
    fun setSpeed(value: Float) {
        playbackSpeed = value
        saved[STATE_SPEED] = value
        exoPlayer?.setPlaybackSpeed(value)
    }

    /**
     * The media source for [info] in [chosen] quality (null: Auto, up to the Settings max),
     * and the qualities it has. Off the main thread: it asks the device's decoders what they
     * can play, which can take a while the first time.
     */
    private suspend fun pickStreams(info: StreamInfo, chosen: Int?): Pair<MediaSource, List<Int>> {
        val maxHeight = chosen ?: autoMaxHeight()
        capQuality(maxHeight)
        return withContext(Dispatchers.Default) {
            StreamPicker.build(app, info, maxHeight = maxHeight, http = App.http, preferred = chosen) to
                StreamPicker.qualities(app, info)
        }
    }

    /**
     * A live stream's quality adapts by itself (StreamPicker picks the others' streams): the
     * player keeps it to [maxHeight] too, the 480p mobile data one, say. As the long side of a
     * 16:9 picture, so a portrait one gets the same quality as a landscape one.
     */
    private fun capQuality(maxHeight: Int) {
        val longSide = ((maxHeight.toLong() * 16 + 8) / 9).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setMaxVideoSize(longSide, longSide).build()
    }

    /**
     * The best quality Auto picks: the Settings max, or on mobile data (or another metered
     * network) the lower mobile-data one, as the network is when the video opens.
     */
    private fun autoMaxHeight(): Int {
        val metered = app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true
        val cap = prefs.maxHeightMetered
        return if (metered && cap != Prefs.SAME_AS_WIFI) minOf(prefs.maxHeight, cap) else prefs.maxHeight
    }

    /**
     * The video stopped with an error. A network or HTTP problem (a refused or expired link,
     * a server that stayed unavailable through PatientRetryPolicy's retries) gets fresh links
     * from YouTube, often from another server, and carries on from the same spot, as often as
     * [RefreshLimit] allows. YouTube's links also expire after some hours, which this covers
     * when a long-paused video is played again. Anything else is shown, with Try again; a lost
     * connection also tries again by itself once the device is back online ([retryWhenOnline]).
     */
    private fun onPlaybackError(error: PlaybackException) {
        // A live stream paused for longer than it can go back: on from where it is now.
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        // Media3's ERROR_CODE_IO_* codes, 2000-2999: network and HTTP problems.
        val network = error.errorCode in 2000..2999
        if (network && currentInfo != null && refreshLimit.take(SystemClock.elapsedRealtime())) {
            refreshStreams()
        } else {
            playbackError = "Playback failed (${error.errorCodeName}): ${error.cause?.message ?: error.message}"
            // The connection, rather than the links: it carries on once the device is back online.
            if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            ) {
                waitingForNetwork.value = connectivity.comebacks.value
            }
        }
    }

    /** Try again, after an error: the page if it didn't load, otherwise the video with fresh links. */
    fun retry() {
        val url = currentUrl ?: return
        if (currentInfo == null) {
            show(url, addToBackStack = false, video = (uiState as? PlayerUiState.Error)?.video)
            return
        }
        refreshLimit.reset()
        playbackError = null
        refreshStreams(play = true)
    }

    /** Fetches the video's stream links again and continues where it stopped. */
    private fun refreshStreams(play: Boolean? = null) {
        val url = currentUrl ?: return
        val player = player
        val position = player.currentPosition
        val playWhenReady = play ?: player.playWhenReady
        refreshJob?.cancel()
        waitingForNetwork.value = null
        val since = connectivity.comebacks.value
        refreshJob = viewModelScope.launch {
            try {
                val info = YouTubeRepository.details(url, fresh = true).info
                if (url != currentUrl) return@launch
                val (source, available) = pickStreams(info, chosenQuality)
                if (url != currentUrl) return@launch
                currentInfo = info
                qualities = available
                // A live stream goes on from where it is now: the old spot may be gone.
                if (StreamPicker.isLive(info)) player.setMediaSource(source) else player.setMediaSource(source, position)
                player.prepare()
                player.playWhenReady = playWhenReady
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (player.playbackState == Player.STATE_READY) return@launch // it got going again without them
                playbackError = e.readable()
                if (e.isConnectionProblem()) waitingForNetwork.value = since
            }
        }
    }

    /**
     * After the open video failed for want of a connection, tries again by itself as soon as
     * the device comes (back) online ([Connectivity.comebacks]). Only while the app's on the
     * screen ([runWhileStarted]): back on it, it tries then, if the device came online meanwhile.
     */
    private suspend fun retryWhenOnline() {
        combine(waitingForNetwork, connectivity.comebacks) { since, now -> since != null && now != since }
            .distinctUntilChanged()
            .collect { online -> if (online) retryByItself() }
    }

    /** The device came (back) online: the page loads again, or the video carries on where it stopped, playing or paused as it was. */
    private fun retryByItself() {
        if (waitingForNetwork.value == null) return
        waitingForNetwork.value = null
        val url = currentUrl ?: return
        if (currentInfo == null) {
            show(url, addToBackStack = false, autoplay = playWhenLoaded, video = (uiState as? PlayerUiState.Error)?.video)
            return
        }
        refreshLimit.reset()
        playbackError = null
        refreshStreams()
    }

    fun playPause() {
        Util.handlePlayPauseButtonAction(player)
    }

    /** The app went to the background: no playing on behind the user's back. */
    fun onStop(changingConfigurations: Boolean) {
        val player = exoPlayer ?: return
        saveProgress()
        if (!changingConfigurations) player.pause()
        history.flush() // the app may be closed from here without another chance to save
    }

    override fun onCleared() {
        endSpan()
        saveProgress()
        history.flush()
        exoPlayer?.release()
        exoPlayer = null
    }

    // --- Loading ---------------------------------------------------------------------

    /** Opens [url]: [video] is what the list it was tapped in says about it, if it was. */
    private fun show(url: String, addToBackStack: Boolean, autoplay: Boolean = true, video: VideoItem? = null, startMs: Long? = null) {
        endSpan() // before the video's gone
        saveProgress()
        if (addToBackStack) currentUrl?.let { backStack.addLast(it) }
        currentUrl = url
        currentVideo = null
        currentInfo = null
        qualities = emptyList()
        chosenQuality = null // each video starts on Auto
        refreshJob?.cancel()
        refreshLimit.reset()
        playbackError = null
        waitingForNetwork.value = null
        playWhenLoaded = autoplay
        segments = emptyList()
        allowed.clear()
        saved[STATE_URL] = url
        saved[STATE_BACK_STACK] = ArrayList(backStack)
        openedAt = SystemClock.elapsedRealtime()
        firstFrameAt = 0L
        timingStart = autoplay

        loadJob?.cancel()
        segmentsJob?.cancel()
        player.stop()
        player.clearMediaItems()
        uiState = PlayerUiState.Loading
        val listed = video?.takeIf { url.sameVideoAs(it.url) }
        loadJob = viewModelScope.launch { load(url, autoplay, listed, startMs) }
    }

    /**
     * Loads [url]'s details and streams; [listed] is what's shown if it can't be played. From
     * [startMs] (a link's time), or else where you left off.
     */
    private suspend fun load(url: String, autoplay: Boolean, listed: VideoItem?, startMs: Long? = null) {
        val since = connectivity.comebacks.value
        try {
            coroutineScope<Unit> {
                // Look up sponsor segments in parallel with stream extraction.
                val segmentsLookup = async { lookUpSegments(url) }

                val details = YouTubeRepository.details(url)
                val info = details.info
                // Its page doesn't say it was a live stream; the list it was opened from might, or did before.
                val wasStream = listed?.isStream == true || history.entryFor(url)?.video?.isStream == true
                val video = info.toVideoItem().copy(isStream = wasStream || StreamPicker.isLive(info))
                val related = upNextOf(info)
                currentVideo = video

                // Resume where you left off, unless you'd basically finished it.
                history.awaitLoaded()
                val previous = history.entryFor(url)
                val startAt = startMs ?: previous
                    ?.takeIf { !it.isWatched && it.positionMs > RESUME_MIN_MS }
                    ?.positionMs ?: 0L

                val (source, available) = pickStreams(info, chosen = null)
                currentInfo = info
                qualities = available
                // A live stream has no speed to pick: any faster, it would only catch up with
                // the broadcast and wait for more, over and over.
                player.setPlaybackSpeed(if (StreamPicker.isLive(info)) 1f else playbackSpeed)
                player.setMediaSource(source, startAt)
                player.prepare()
                preparedAt = SystemClock.elapsedRealtime()
                player.playWhenReady = autoplay
                if (startMs == null && startAt > 0 && autoplay) toast("Resuming from ${formatDuration(startAt / 1000)}")

                // Add to history right away (like YouTube) and store the up-next list
                // so the For you tab can use it.
                history.record(
                    video,
                    positionMs = previous?.positionMs ?: 0L, // keep the old red bar until you move on
                    durationMs = previous?.durationMs?.takeIf { it > 0 } ?: (info.duration * 1000),
                    related = related,
                    category = info.category,
                )

                val ready = PlayerUiState.Ready(
                    title = info.name,
                    uploader = info.uploaderName.orEmpty(),
                    channel = channelOf(info),
                    subscribers = formatCount(info.uploaderSubscriberCount, "subscriber"),
                    segments = null,
                    durationMs = info.duration * 1000,
                    chapters = chaptersOf(info.streamSegments.orEmpty(), info.duration * 1000),
                    related = related,
                    stats = listOf(formatCount(info.viewCount, "view"), video.ageLabel())
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    description = info.description,
                    aiLabel = details.aiLabel,
                )
                uiState = ready

                showSegments(segmentsLookup.await())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            uiState = PlayerUiState.Error(e.readable(), video = listed, membersOnly = e.isMembersOnly(), canRetry = e.canRetry())
            if (e.isConnectionProblem()) waitingForNetwork.value = since // it loads once the device is back online
        }
    }

    /**
     * The sponsor segments of the video at [url], or null when SponsorBlock couldn't be
     * reached, even after trying again for a couple of minutes (SponsorBlockClient).
     */
    private suspend fun lookUpSegments(url: String): List<Segment>? {
        val id = videoIdOf(url) ?: return emptyList()
        return try {
            sponsorBlock.getSegments(id, prefs.skipCategories)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "SponsorBlock lookup failed", e)
            null
        }
    }

    /** Skips [found] segments from now on, and lists them; null: the lookup failed, so nothing is skipped. */
    private fun showSegments(found: List<Segment>?) {
        segments = found.orEmpty()
        val ready = uiState as? PlayerUiState.Ready ?: return
        uiState = ready.copy(segments = found.orEmpty(), segmentsFailed = found == null)
    }

    /**
     * Logs how long the open video took to start playing: fetching its details and links,
     * then buffering (its first frame shows before it plays). Once per video, and only when
     * it was opened to play straight away. The smoke test reports it.
     */
    private fun logStart() {
        if (!timingStart || preparedAt < openedAt) return // not yet this video's streams
        timingStart = false
        val now = SystemClock.elapsedRealtime()
        val firstFrame = if (firstFrameAt > 0) "${firstFrameAt - openedAt} ms" else "none"
        val format = exoPlayer?.videoFormat
        Log.i(
            TAG,
            "Playing after ${now - openedAt} ms (details ${preparedAt - openedAt} ms, buffering " +
                "${now - preparedAt} ms; first frame at $firstFrame): " +
                "${format?.height}p ${format?.codecs ?: format?.sampleMimeType}",
        )
    }

    private fun saveProgress() {
        val player = exoPlayer ?: return
        val video = currentVideo ?: return
        val duration = player.duration
        // Not loaded yet; or a live stream, whose "duration" is only the stretch it can go back
        // in: near its end is now, not nearly watched.
        if (duration == C.TIME_UNSET || duration <= 0 || player.isCurrentMediaItemLive) return
        val position = if (player.playbackState == Player.STATE_ENDED) duration else player.currentPosition
        history.saveProgress(video, position, duration)
    }

    private fun upNextOf(info: StreamInfo): List<VideoItem> =
        info.relatedItems.filterIsInstance<StreamInfoItem>().map { it.toVideoItem() }

    private fun channelOf(info: StreamInfo): Channel? =
        normalizeChannelUrl(info.uploaderUrl.orEmpty())?.let { url ->
            Channel(
                url = url,
                name = info.uploaderName.orEmpty(),
                avatarUrl = info.uploaderAvatars.pick(minHeight = 120), // 40dp at up to 3x
            )
        }

    // --- While the app is on screen ---------------------------------------------------

    /**
     * Skips sponsor segments, saves progress every few seconds, and tries again once the device
     * is back online after a dropped connection. MainActivity runs it while it's started,
     * whether the player is full size or minimized.
     */
    suspend fun runWhileStarted(): Unit = coroutineScope {
        launch { skipLoop() }
        launch { retryWhenOnline() }
        launch {
            while (true) {
                delay(5_000)
                if (isPlaying) saveProgress()
                exoPlayer?.let { watching.checkpoint(it.currentPosition) }
            }
        }
    }

    /** Checks the playhead a few times a second and jumps over sponsor segments. */
    private suspend fun skipLoop() {
        while (true) {
            val player = exoPlayer
            if (player != null && segments.isNotEmpty() && player.playbackState == Player.STATE_READY) {
                val pos = player.currentPosition
                val seg = segments.firstOrNull {
                    it.uuid !in allowed && pos >= it.startMs && pos < it.endMs - 250
                }
                if (seg != null) {
                    val duration = player.duration
                    val to = if (duration != C.TIME_UNSET) minOf(seg.endMs, duration) else seg.endMs
                    player.seekTo(to)
                    toast("Skipped: ${SponsorCategory.labelFor(seg.category)}")
                    // For the Analytics tab: what was skipped, and how much.
                    currentVideo?.let { history.recordSkip(it, seg.category, seg.startMs, skippedMs = to - pos) }
                    if (prefs.reportSkips && reported.add(seg.uuid)) sponsorBlock.reportSkip(seg.uuid)
                }
            }
            delay(200)
        }
    }

    // --- Actions on the full-size player -------------------------------------------------

    fun toggleSubscribe() {
        val channel = (uiState as? PlayerUiState.Ready)?.channel ?: return
        if (subscriptions.isSubscribed(channel.url)) {
            subscriptions.unsubscribe(channel.url)
        } else {
            subscriptions.subscribe(channel)
            toast("Subscribed to ${channel.name}")
        }
    }

    /** Saves the video that's open to watch later, or takes it off. */
    fun toggleWatchLater() {
        val video = currentVideo ?: return
        toast(if (watchLater.toggle(video)) "Saved to Watch later" else "Removed from Watch later")
    }

    /** Try again under SponsorBlock, after its lookup failed: looks the open video's segments up again. */
    fun retrySegments() {
        val url = currentUrl ?: return
        val ready = uiState as? PlayerUiState.Ready ?: return
        uiState = ready.copy(segments = null, segmentsFailed = false) // "Looking up segments…"
        segmentsJob?.cancel()
        segmentsJob = viewModelScope.launch { showSegments(lookUpSegments(url)) }
    }

    /** Tapping a segment in the list plays it instead of skipping it. */
    fun watchSegment(seg: Segment) {
        allowed += seg.uuid
        player.seekTo(seg.startMs)
        player.play()
    }

    /**
     * A link tapped in the description: a timestamp in this video seeks to it, another
     * YouTube video opens here (Back returns), and other web links go to [openElsewhere]
     * (the browser). Links that aren't http(s) are ignored.
     */
    fun openDescriptionLink(link: String, openElsewhere: (Uri) -> Unit) {
        val uri = link.toUri()
        if (uri.scheme != "https" && uri.scheme != "http") return
        val id = youtubeVideoId(link)
        when {
            id == null -> openElsewhere(uri)
            id != currentUrl?.let(::videoIdOf) -> openLink(watchUrl(id), OpenSource.Link, startMs = startSeconds(uri)?.times(1000))
            else -> startSeconds(uri)?.let { seconds ->
                player.seekTo(seconds * 1000)
                player.play()
            }
        }
    }

    private fun toast(message: String) = GlassToast.show(message)
}

private fun String.sameVideoAs(other: String?): Boolean =
    other != null && videoIdOf(this)?.let { it == videoIdOf(other) } == true

/** Where a link's `t=` asks to start, in seconds: "90", "90s" or "1h2m3s". */
internal fun startSeconds(uri: Uri): Long? {
    if (!uri.isHierarchical) return null // "vnd.youtube:…" has no query to ask
    val t = uri.getQueryParameter("t") ?: uri.getQueryParameter("start") ?: return null
    t.toLongOrNull()?.let { return it }
    val (h, m, s) = Regex("""(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?""").matchEntire(t)?.destructured
        ?: return null
    if (h.isEmpty() && m.isEmpty() && s.isEmpty()) return null
    return (h.toLongOrNull() ?: 0) * 3600 + (m.toLongOrNull() ?: 0) * 60 + (s.toLongOrNull() ?: 0)
}

/** "1 view", "532 views", "1.2M subscribers": [noun] is the singular. Empty if unknown (negative). */
internal fun formatCount(count: Long, noun: String): String = when {
    count < 0 -> ""
    count == 1L -> "1 $noun"
    else -> "${compactCount(count)} ${noun}s"
}

/** "532", "1.2K", "25M": a count shortened like YouTube's, without what it counts. */
internal fun compactCount(count: Long): String = when {
    count < 1_000 -> "$count"
    count < 1_000_000 -> "${compact(count / 1_000.0)}K"
    count < 1_000_000_000 -> "${compact(count / 1_000_000.0)}M"
    else -> "${compact(count / 1_000_000_000.0)}B"
}

/** 1.2 for small numbers, 12 / 120 once there are two or more digits, like YouTube. */
private fun compact(value: Double): String =
    if (value < 10) String.format(java.util.Locale.US, "%.1f", value).removeSuffix(".0")
    else value.toLong().toString()
