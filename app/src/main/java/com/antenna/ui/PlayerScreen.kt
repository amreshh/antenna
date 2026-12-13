package com.antenna.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import android.view.Gravity
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import android.annotation.SuppressLint
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.materialIcon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import com.antenna.data.videoIdOf
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Icon
import android.os.SystemClock
import android.view.View
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.antenna.data.AiLabel
import com.antenna.data.Channel
import com.antenna.data.OpenSource
import com.antenna.data.VideoItem
import com.antenna.data.formatDuration
import com.antenna.player.Chapter
import com.antenna.player.ControlsChapters
import com.antenna.player.DoubleTapSeek
import com.antenna.player.SeekBarSegments
import com.antenna.player.chapterAt
import com.antenna.sponsorblock.Segment
import com.antenna.sponsorblock.SponsorCategory
import org.schabi.newpipe.extractor.stream.Description
import kotlin.math.roundToInt

/**
 * Test tags for the player's state, visible to UI Automator as resource ids: the smoke test
 * (.github/scripts/smoke-test.sh) reads them to tell a loaded video from an error, and to
 * find the minimized player.
 */
internal const val TAG_TITLE = "player_title"
internal const val TAG_ERROR = "player_error"
internal const val TAG_MINI = "mini_player"

/** Width of the Up next column next to the video on big screens. */
private val SideWidth = 400.dp

/** On big screens the full-size video is this far from the window's edge (left) and top. */
private val FullVideoInset = 16.dp

sealed interface PlayerUiState {
    data object Loading : PlayerUiState

    /** The video can't be played: why ([message]), shown over its thumbnail ([Unplayable]). */
    data class Error(
        val message: String,
        /** The video as the list it was tapped in has it (title, channel, thumbnail); null for a link. */
        val video: VideoItem? = null,
        /** Only the channel's paying members can watch it. */
        val membersOnly: Boolean = false,
        /** Whether Try again might help: not for a members-only or private video, say. */
        val canRetry: Boolean = true,
    ) : PlayerUiState

    data class Ready(
        val title: String,
        val uploader: String,
        /** null if the uploader's channel couldn't be identified */
        val channel: Channel?,
        /** "1.2M subscribers", empty if the channel hides it */
        val subscribers: String = "",
        /** null while the SponsorBlock lookup is still running */
        val segments: List<Segment>?,
        /** SponsorBlock couldn't be reached, even after trying again: nothing is skipped ([segments] is empty). */
        val segmentsFailed: Boolean = false,
        /** How long the video is, as YouTube says; 0 for live streams. */
        val durationMs: Long = 0,
        /** Its chapters, in order, as its creator marked them; none for most videos. */
        val chapters: List<Chapter> = emptyList(),
        /** YouTube's "up next" recommendations for this video */
        val related: List<VideoItem>,
        /** "1.2M views · 3 days ago" */
        val stats: String = "",
        /** As YouTube sends it (HTML with links); shown by [DescriptionBox]. */
        val description: Description? = null,
        /** YouTube's "Made with AI" label, when the video has it; shown under the title. */
        val aiLabel: AiLabel? = null,
    ) : PlayerUiState
}

/**
 * The player, drawn over the tabs. Full size it covers the screen; swiped down (or with
 * Back) it shrinks into the mini player above the tabs' navigation bar, where the video
 * keeps playing while you browse. Tap it to bring it back. On phones the mini player is a bar
 * across the screen, which also swipes up; on big screens ([isWideWindow]) a floating video
 * card over the tabs, which you can drag anywhere and resize ([FloatingMini]).
 *
 * Everything in between is one layout driven by [SheetState.progress] (0 = full size,
 * 1 = minimized): the video shrinks from the full width to the mini player's video, the
 * details fade out and the mini player's title and buttons fade in. The progress is
 * read while measuring and drawing, so following a finger doesn't recompose anything.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalComposeUiApi::class) // testTagsAsResourceId
@Composable
internal fun PlayerSheet(
    vm: PlayerViewModel,
    /** The uploader's avatar or name was tapped. */
    onOpenChannel: (Channel) -> Unit,
    fullscreen: Boolean,
    /** Whether the fullscreen button can do anything: go into fullscreen, or out of it. */
    showFullscreenButton: Boolean,
    /** The fullscreen button was tapped, or Back pressed in fullscreen: in ([Boolean] true) or out. */
    onFullscreenChange: (Boolean) -> Unit,
) {
    val player = vm.player
    val state = vm.uiState
    val context = LocalContext.current
    val dock = LocalMiniPlayerDock.current
    val subscribed by vm.subscribedChannels.collectAsStateWithLifecycle()
    val isSubscribed = (state as? PlayerUiState.Ready)?.channel?.url
        ?.let { u -> subscribed.any { it.url == u } } == true
    val watchLaterIds by vm.watchLaterIds.collectAsStateWithLifecycle()
    val savedForLater = vm.currentUrl?.let(::videoIdOf)?.let { it in watchLaterIds } == true

    val sheet = rememberSheetState()
    sheet.draggable = !fullscreen
    sheet.onSettle = { expanded -> if (expanded) vm.expand() else vm.minimize() }
    // Also opens the sheet (it starts out minimized) when a video is first opened.
    LaunchedEffect(vm.expanded) { sheet.animateTo(if (vm.expanded) 0f else 1f) }
    // Full size, Back is the player's. Android gives Back to the handler added last, so it's
    // added each time the player expands: a screen opened since (search, a channel's page)
    // would otherwise take it, out of sight under the player.
    if (vm.expanded) BackHandler { if (fullscreen && showFullscreenButton) onFullscreenChange(false) else vm.back() }

    // Keep the screen on while a video plays, not while it's paused.
    val view = LocalView.current
    DisposableEffect(view, vm.isPlaying) {
        view.keepScreenOn = vm.isPlaying
        onDispose { view.keepScreenOn = false }
    }

    val atTop by remember { derivedStateOf { sheet.progress == 0f } }
    // Whether the player's controls show: the thin progress line runs along the bottom of the
    // video while they don't.
    var controlsVisible by remember { mutableStateOf(false) }
    /** Where ⚙ in the controls is (window coordinates) while its menu is open; null when it's closed. */
    var settingsMenu by remember { mutableStateOf<IntRect?>(null) }
    /** Where the time pill is (window coordinates) while the chapters' list is open from it; null when it's closed. */
    var chaptersMenu by remember { mutableStateOf<IntRect?>(null) }
    /** What double-tapping the video did, while it shows over it. */
    var seekTaps by remember { mutableStateOf<SeekTaps?>(null) }
    val showMini by remember { derivedStateOf { sheet.progress > 0f } }
    val showDetails by remember { derivedStateOf { sheet.progress < 1f } }

    val onLink: (String) -> Unit = { link ->
        vm.openDescriptionLink(link) { uri ->
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
            } catch (_: ActivityNotFoundException) {
                GlassToast.show("No app can open this link")
            }
        }
    }

    val wide = isExpandedWindow()
    val floating = isWideWindow()
    // Minimized on a big screen, it's a card you move and resize, and tap to bring back.
    val mini = rememberFloatingMini()
    sheet.expandsByDrag = !floating
    val ready = state as? PlayerUiState.Ready
    val unplayable = state as? PlayerUiState.Error
    val related = ready?.related.orEmpty()
    // The sponsor segments, drawn on the seek bar and the progress lines.
    val barSegments = ready?.segments.orEmpty()
    val barDuration = ready?.durationMs ?: 0L
    // Live streams play at their own pace: no speed for them.
    val canChangeSpeed = barDuration > 0
    val hasSettings = vm.qualities.isNotEmpty() || canChangeSpeed
    // ⚙ and the time pill move, or go, with the video: their menus close (and a double tap's
    // seconds are done with).
    LaunchedEffect(atTop, fullscreen, vm.currentUrl) {
        settingsMenu = null
        chaptersMenu = null
        seekTaps = null
    }
    val chapters = ready?.chapters.orEmpty()
    val details = @Composable {
        Column(Modifier.padding(16.dp)) {
            when (state) {
                PlayerUiState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                // Why it can't play is on the video (Unplayable); here, what it is, if that's known.
                is PlayerUiState.Error -> state.video?.let { UnplayableDetails(it, onOpenChannel) }
                is PlayerUiState.Ready -> {
                    // A playback error keeps the details: the video may play after Try again.
                    vm.playbackError?.let { ErrorMessage(it, onRetry = vm::retry, Modifier.padding(bottom = 12.dp)) }
                    VideoDetails(
                        state, isSubscribed, vm::toggleSubscribe, vm::watchSegment, onLink, onOpenChannel,
                        savedForLater = savedForLater, onToggleWatchLater = vm::toggleWatchLater,
                        onRetrySegments = vm::retrySegments,
                    )
                }
            }
        }
    }
    val upNext = @Composable {
        if (related.isNotEmpty()) {
            Text(
                "Up next",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
            )
            related.forEach { item ->
                VideoRow(item, onClick = { vm.openLink(item.url, OpenSource.UpNext, video = item) }, trailing = { VideoMenu(item) })
            }
        }
    }

    val mainScroll = rememberScrollState()
    val sideScroll = rememberScrollState()
    // jump back to the top when a new video opens
    LaunchedEffect(state is PlayerUiState.Loading) {
        if (state is PlayerUiState.Loading) {
            mainScroll.scrollTo(0)
            sideScroll.scrollTo(0)
        }
    }

    val glass = glassColors()
    val miniBackground = MaterialTheme.colorScheme.surfaceContainerHigh
    val insets = WindowInsets.safeDrawing
    val navigationBars = WindowInsets.navigationBars
    val fadeOut = { (1f - sheet.progress * 2.5f).coerceIn(0f, 1f) } // gone by 40% of the way down
    val fadeIn = { ((sheet.progress - 0.6f) * 2.5f).coerceIn(0f, 1f) } // there for the last 40%
    // The floating mini player gets its rounded corners and shadow as it shrinks.
    val floatingCard: GraphicsLayerScope.() -> Unit = {
        if (floating && !fullscreen) {
            shape = RoundedCornerShape(FloatingMiniCorner.toPx() * sheet.progress)
            clip = true
        }
    }
    // On big screens the video has the card's rounded corners full size too (not in fullscreen).
    val videoCard: GraphicsLayerScope.() -> Unit = {
        if (floating && !fullscreen) {
            shape = RoundedCornerShape(FloatingMiniCorner.toPx())
            clip = true
        }
    }

    Layout(
        contents = listOf(
            // The sheet's background: full size, the app's page with its colour fields, like
            // the tabs', which fade as it shrinks. It also takes the touches the rest doesn't,
            // so they don't reach the tabs underneath.
            {
                Box(
                    Modifier
                        .graphicsLayer {
                            floatingCard()
                            if (floating && !fullscreen) shadowElevation = FloatingMiniElevation.toPx() * sheet.progress
                        }
                        .drawBehind {
                            val mini = if (floating) Color.Black else miniBackground
                            drawRect(if (fullscreen) Color.Black else lerp(glass.page, mini, sheet.progress))
                        }
                        .sheetDrag(sheet),
                ) {
                    if (showDetails && !fullscreen) {
                        ColourFields(Fields.Player, Modifier.graphicsLayer { alpha = fadeOut() })
                    }
                }
            },
            // The video: drag it down to minimize, or (minimized) tap it to bring it back.
            {
                Box(Modifier.graphicsLayer(videoCard).sheetDrag(sheet, onTap = { (!atTop).also { if (it) vm.expand() } })) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                this.player = player
                                setBackgroundColor(android.graphics.Color.BLACK)
                                // A spinner while it waits for more of the video (after a seek, a
                                // skipped segment, a slow connection) instead of a frozen picture.
                                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                                setControllerVisibilityListener(
                                    PlayerView.ControllerVisibilityListener { controlsVisible = it == View.VISIBLE },
                                )
                                tag = PlayerViewExtras(
                                    SeekBarSegments(this),
                                    ControlsChapters(this).apply { onOpen = { pill -> chaptersMenu = pill.boundsInWindow() } },
                                )
                                // Double-tap the picture to seek, as on YouTube; a single tap still shows the controls.
                                setOnTouchListener(DoubleTapSeek(this) { forward, ms -> seekTaps = SeekTaps(forward, ms, SystemClock.uptimeMillis()) })
                                // ⚙ opens the app's menu (quality and speed), not Media3's (speed),
                                // above the pill it's in and lined up with its end.
                                settingsButton()?.setOnClickListener { button ->
                                    settingsMenu = ((button.parent as? View) ?: button).boundsInWindow()
                                }
                            }
                        },
                        update = { view ->
                            (view.tag as? PlayerViewExtras)?.let { extras ->
                                extras.segments.show(barSegments, barDuration)
                                extras.chapters.show(chapters)
                            }
                            // Only the full-size player has controls; minimized, a tap opens it.
                            // None for a video that can't play: there's nothing to control.
                            val controls = atTop && unplayable == null
                            view.useController = controls
                            if (!controls) view.hideController()
                            // Setting the button's state tells its listener, as a tap on it does: not
                            // with the app's listening, as only a tap is the user's choice.
                            view.setFullscreenButtonClickListener(null)
                            view.setFullscreenButtonState(fullscreen)
                            view.setFullscreenButtonClickListener(PlayerView.FullscreenButtonClickListener(onFullscreenChange))
                            // Media3 shows the button with or without a listener.
                            view.fullscreenButtons().forEach { it.visibility = if (showFullscreenButton) View.VISIBLE else View.GONE }
                            // ⚙ only when there's something in its menu.
                            view.settingsButton()?.visibility = if (hasSettings) View.VISIBLE else View.GONE
                        },
                        // if the view is ever rebuilt, let go of the player so the new one gets the picture
                        onRelease = { it.player = null },
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Instead of a black box: the video's thumbnail and why it can't play.
                    unplayable?.let { error ->
                        Unplayable(
                            error,
                            thumbnail = error.video?.thumbnailUrl ?: vm.currentUrl?.let(::thumbnailOf),
                            showText = atTop,
                            onRetry = vm::retry,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    if (atTop) SeekFeedback(seekTaps, onDone = { seekTaps = null })
                    chaptersMenu?.let { anchor ->
                        ChaptersMenu(
                            anchor = anchor,
                            chapters = chapters,
                            current = remember(anchor) { chapterAt(chapters, player.currentPosition) },
                            onPick = { chapter ->
                                vm.playFrom(chapter.startMs)
                                chaptersMenu = null
                            },
                            onDismiss = { chaptersMenu = null },
                        )
                    }
                    settingsMenu?.let { anchor ->
                        SettingsMenu(
                            anchor = anchor,
                            qualities = vm.qualities,
                            chosenQuality = vm.chosenQuality,
                            playingQuality = vm.playingQuality,
                            onPickQuality = vm::setQuality,
                            speed = vm.playbackSpeed.takeIf { canChangeSpeed },
                            onPickSpeed = vm::setSpeed,
                            onDismiss = { settingsMenu = null },
                        )
                    }
                    // How far into the video you are, while the controls (and their seek bar)
                    // are hidden: a thin line along its bottom, like YouTube's. Not in
                    // fullscreen, where nothing covers the picture.
                    if (atTop && !fullscreen && !controlsVisible && settingsMenu == null && chaptersMenu == null && ready != null) {
                        ProgressLine(
                            player,
                            segments = barSegments,
                            showBuffered = true,
                            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(ProgressLineHeight),
                        )
                    }
                }
            },
            // Below the video: the details, and on phones Up next under them.
            {
                if (showDetails && !fullscreen) {
                    Column(Modifier.graphicsLayer { alpha = fadeOut() }.verticalScroll(mainScroll)) {
                        details()
                        if (!wide) upNext()
                    }
                }
            },
            // Big screens: Up next in a column of its own, next to the video.
            {
                if (showDetails && !fullscreen && wide) {
                    Column(Modifier.graphicsLayer { alpha = fadeOut() }.verticalScroll(sideScroll)) {
                        upNext()
                    }
                }
            },
            // The mini player's buttons: over the floating video on big screens, and on
            // phones next to the small video, with the title.
            {
                if (showMini && !fullscreen && floating) {
                    MiniOverlay(
                        showPlayButton = vm.showPlayButton,
                        onExpand = vm::expand,
                        onPlayPause = vm::playPause,
                        onClose = vm::close,
                        modifier = Modifier.graphicsLayer { alpha = fadeIn() }.sheetDrag(sheet).moveAndResize(mini, sheet),
                    )
                } else if (showMini && !fullscreen) {
                    val (title, subtitle) = when (state) {
                        PlayerUiState.Loading -> "Loading…" to ""
                        is PlayerUiState.Error ->
                            (state.video?.title ?: "Can't play this video") to (if (state.membersOnly) "Members only" else state.message)
                        is PlayerUiState.Ready -> state.title to state.uploader
                    }
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                        MiniControls(
                            title = title,
                            subtitle = subtitle,
                            showPlayButton = vm.showPlayButton,
                            onExpand = vm::expand,
                            onPlayPause = vm::playPause,
                            onClose = vm::close,
                            modifier = Modifier.graphicsLayer { alpha = fadeIn() }.sheetDrag(sheet),
                        )
                    }
                }
            },
            // How far into the video you are, along the bottom of the mini player. The floating
            // one gets it over the whole video, clipped to the card's rounded corners.
            {
                if (showMini && !fullscreen && floating) {
                    Box(Modifier.graphicsLayer(videoCard)) {
                        ProgressLine(
                            player,
                            segments = barSegments,
                            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).graphicsLayer { alpha = fadeIn() },
                        )
                    }
                } else if (showMini && !fullscreen) {
                    ProgressLine(player, segments = barSegments, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fadeIn() })
                }
            },
        ),
        modifier = Modifier.fillMaxSize().semantics { testTagsAsResourceId = true },
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val (backgrounds, videos) = measurables

        if (fullscreen) {
            val full = Constraints.fixed(w, h)
            val placeables = (backgrounds + videos).map { it.measure(full) }
            return@Layout layout(w, h) { placeables.forEach { it.place(0, 0) } }
        }

        val p = sheet.progress
        val miniH = MiniPlayerHeight.roundToPx()
        val left = insets.getLeft(this, layoutDirection)
        val right = insets.getRight(this, layoutDirection)
        val top = insets.getTop(this)
        val bottom = insets.getBottom(this)
        val innerW = (w - left - right).coerceAtLeast(0)
        val sideW = if (wide) SideWidth.roundToPx().coerceAtMost(innerW / 2) else 0
        // The details keep the full-size width all the way down (they're fading out), so
        // their text isn't laid out again on every frame.
        val colW = innerW - sideW
        val lineH = 2.dp.roundToPx()

        if (floating) {
            // The video card where it was left (FloatingMini): anywhere in the safe area above
            // the tabs' navigation bar (the screen's MiniPlayerSlot marks its top) or the
            // system bar. Until it's moved, in the bottom corner, about a third as wide as that.
            val margin = FloatingMiniMargin.toPx()
            val navTop = dock.top ?: (h - navigationBars.getBottom(this))
            val room = Rect(left + margin, top + margin, w - right - margin, navTop - margin)
            val usualWidth = (innerW * 0.3f).coerceIn(FloatingMiniMinWidth.toPx(), FloatingMiniMaxWidth.toPx())
            val card = mini.place(room, usualWidth, density)
            val cardW = card.width.roundToInt().coerceAtLeast(1)
            val cardH = card.height.roundToInt().coerceAtLeast(1)
            val cardLeft = card.left.roundToInt()
            val cardTop = card.top.roundToInt()
            // How far dragging the full-size player down goes to minimize it: at least a third
            // of the window, even with the card near the top.
            sheet.range = cardTop.coerceAtLeast(h / 3).coerceAtLeast(1).toFloat()

            // Full size, the video has room around it, and rounded corners (videoCard), like
            // YouTube's on big screens: its left edge lines up with the text under it.
            val inset = FullVideoInset.roundToPx()
            val fullW = (colW - inset).coerceAtLeast(1)
            val fullH = fullW * 9 / 16

            // Everything moves from its full-size spot to the card's.
            val videoX = lerp(left + inset, cardLeft, p)
            val videoY = lerp(top + inset, cardTop, p)
            val videoW = lerp(fullW, cardW, p)
            val videoH = lerp(fullH, cardH, p)
            val bodyH = (h - top - bottom).coerceAtLeast(0)

            val sheetBackground = backgrounds.map { it.measure(Constraints.fixed(lerp(w, cardW, p), lerp(h, cardH, p))) }
            val video = videos.map { it.measure(Constraints.fixed(videoW, videoH)) }
            val detail = measurables[2].map { it.measure(Constraints.fixed(colW, (bodyH - inset - fullH).coerceAtLeast(0))) }
            val side = measurables[3].map { it.measure(Constraints.fixed(sideW, bodyH)) }
            val mini = measurables[4].map { it.measure(Constraints.fixed(videoW, videoH)) }
            val line = measurables[5].map { it.measure(Constraints.fixed(videoW, videoH)) }

            return@Layout layout(w, h) {
                sheetBackground.forEach { it.place(lerp(0, cardLeft, p), lerp(0, cardTop, p)) }
                video.forEach { it.place(videoX, videoY) }
                detail.forEach { it.place(lerp(left, cardLeft, p), videoY + videoH) }
                side.forEach { it.place(left + colW + (sideW * p).roundToInt(), lerp(top, cardTop, p)) } // slides out to the side
                mini.forEach { it.place(videoX, videoY) }
                line.forEach { it.place(videoX, videoY) }
            }
        }

        // Where the mini player docks: the screen showing marks the spot with a
        // MiniPlayerSlot (above the tabs' navigation bar); otherwise above the system bar.
        val dockTop = (dock.top ?: (h - navigationBars.getBottom(this) - miniH)).coerceIn(0, (h - miniH).coerceAtLeast(0))
        sheet.range = dockTop.coerceAtLeast(1).toFloat()

        val sheetTop = lerp(0, dockTop, p)
        val sheetH = lerp(h, miniH, p)
        val bodyTop = sheetTop + lerp(top, 0, p)
        val bodyH = (sheetH - lerp(top, 0, p) - lerp(bottom, 0, p)).coerceAtLeast(0)
        val videoW = lerp(colW, miniH * 16 / 9, p)
        val videoH = lerp(colW * 9 / 16, miniH, p)

        val sheetBackground = backgrounds.map { it.measure(Constraints.fixed(w, sheetH)) }
        val video = videos.map { it.measure(Constraints.fixed(videoW, videoH)) }
        val detail = measurables[2].map { it.measure(Constraints.fixed(colW, (bodyH - videoH).coerceAtLeast(0))) }
        val side = measurables[3].map { it.measure(Constraints.fixed(sideW, bodyH)) }
        val mini = measurables[4].map { it.measure(Constraints.fixed((innerW - videoW).coerceAtLeast(0), miniH)) }
        val line = measurables[5].map { it.measure(Constraints.fixed(innerW, lineH)) }

        layout(w, h) {
            sheetBackground.forEach { it.place(0, sheetTop) }
            video.forEach { it.place(left, bodyTop) }
            detail.forEach { it.place(left, bodyTop + videoH) }
            side.forEach { it.place(left + colW + (sideW * p).roundToInt(), bodyTop) } // slides out to the side
            mini.forEach { it.place(left + videoW, bodyTop) }
            line.forEach { it.place(left, sheetTop + sheetH - lineH) }
        }
    }
}

/**
 * ⚙ in the controls: Media3's own button, in the pill at the bottom right
 * (layout/exo_player_control_view.xml). It opens the app's menu ([SettingsMenu]) instead of
 * Media3's, and Media3 never shows or hides it (only enables or dims it), so the app can.
 */
@SuppressLint("PrivateResource") // the id is part of the controls' layout, which apps may replace
@OptIn(UnstableApi::class)
private fun PlayerView.settingsButton(): View? = findViewById(androidx.media3.ui.R.id.exo_settings)

/**
 * The fullscreen button in the controls, and the one in their smaller layout, for a small
 * player (layout/exo_player_control_view.xml): Media3 shows them whether or not there's a
 * listener for them (as of 1.11), so the app shows or hides them itself.
 */
@SuppressLint("PrivateResource") // the ids are part of the controls' layout, which apps may replace
@OptIn(UnstableApi::class)
private fun PlayerView.fullscreenButtons(): List<View> =
    listOf(androidx.media3.ui.R.id.exo_fullscreen, androidx.media3.ui.R.id.exo_minimal_fullscreen).mapNotNull { findViewById(it) }

/**
 * Where the player's menus may go in this (root) view's window: inside Android's bars and the
 * screen's cutout, while they show (in fullscreen they don't, and the whole window is theirs).
 */
internal fun View.menuArea(): IntRect {
    val bars = rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
    return if (bars == null) IntRect(0, 0, width, height) else IntRect(bars.left, bars.top, width - bars.right, height - bars.bottom)
}

/** What the app adds to the player's view, kept in its tag: SponsorBlock's segments and the chapters, on its seek bar. */
private class PlayerViewExtras(val segments: SeekBarSegments, val chapters: ControlsChapters)

/** Where a view is in its window, for a popup next to it. */
private fun View.boundsInWindow(): IntRect {
    val at = IntArray(2).also(::getLocationInWindow)
    return IntRect(at[0], at[1], at[0] + width, at[1] + height)
}

/**
 * The player's menu: over the video, so always dark, like YouTube's, and frosted glass, like
 * the app's bars: the video behind it, blurred, under a dark frost (darker than the bars', so
 * white text reads over a bright picture), inside a light rim. Where there's no blur (battery
 * saver, a device that can't), nearly solid.
 */
internal val PlayerMenuShape = RoundedCornerShape(16.dp)
internal val PlayerMenuGlass = Color.Black.copy(alpha = 0.5f)
internal val PlayerMenuSolid = Color.Black.copy(alpha = 0.88f)
internal val PlayerMenuFrost = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.02f)))
internal val PlayerMenuRim = BorderStroke(
    1.dp,
    Brush.verticalGradient(0f to Color.White.copy(alpha = 0.3f), 0.4f to Color.White.copy(alpha = 0.12f), 1f to Color.White.copy(alpha = 0.12f)),
)

/** Less than the dialogs' 30 dp: the menu is small, and what's behind it moves. */
internal val PlayerMenuBlur = 24.dp
private val PlayerMenuWidth = 240.dp
internal val PlayerMenuText = Color.White
internal val PlayerMenuDetail = Color.White.copy(alpha = 0.7f)

/** Its rows: smaller than Material's menu items (which are at least 48 dp tall), so it covers less of the video. */
private val PlayerMenuRowHeight = 40.dp
private val PlayerMenuIconSize = 20.dp

/** What the ⚙ menu shows: the two settings, or the choices for one of them. */
private enum class SettingsPage { Main, Quality, Speed }

/** The speeds to choose from, like YouTube's. */
private val Speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** "Normal", or "1.5×". */
internal fun speedLabel(speed: Float): String = when {
    speed == 1f -> "Normal"
    speed % 1f == 0f -> "${speed.toInt()}×"
    else -> "$speed×"
}

/**
 * The ⚙ menu, like YouTube's: above ⚙ ([anchor], where it is in the window), ending where it
 * ends. It has the quality (Auto, the best up to the Settings max, showing what's playing; or
 * one of the video's qualities, for this video) and, unless [speed] is null (a live stream),
 * the playback speed (for this video and the next). Each opens its choices; picking one closes
 * the menu, as does tapping outside it, or Back.
 */
@Composable
private fun SettingsMenu(
    anchor: IntRect,
    qualities: List<Int>,
    chosenQuality: Int?,
    playingQuality: Int?,
    onPickQuality: (Int?) -> Unit,
    speed: Float?,
    onPickSpeed: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var page by remember { mutableStateOf(SettingsPage.Main) }
    val qualityLabel = when {
        chosenQuality != null -> "${chosenQuality}p"
        playingQuality != null -> "Auto (${playingQuality}p)"
        else -> "Auto"
    }
    // About how tall it is, to choose between above ⚙ and below it: its rows and padding.
    val rows = when (page) {
        SettingsPage.Main -> listOf(qualities.isNotEmpty(), speed != null).count { it }
        SettingsPage.Quality -> 2 + qualities.size
        SettingsPage.Speed -> 1 + Speeds.size
    }
    // Above ⚙ with its right edge at ⚙'s, or below it when it's too tall for the room above.
    val host = LocalView.current.rootView
    val density = LocalDensity.current
    val place = with(density) {
        val height = (PlayerMenuRowHeight * rows + 17.dp).roundToPx()
        menuPlace(anchor, IntSize(host.width, host.height), height, PlayerMenuWidth.roundToPx(), 8.dp.roundToPx(), area = host.menuArea())
    }
    MenuWindow(place, PlayerMenuShape, PlayerMenuBlur, onDismiss) { blurred ->
        Surface(
            shape = PlayerMenuShape,
            color = if (blurred) PlayerMenuGlass else PlayerMenuSolid,
            contentColor = PlayerMenuText,
            border = PlayerMenuRim,
            modifier = Modifier.width(PlayerMenuWidth).heightIn(max = with(density) { place.room.toDp() }),
        ) {
            // Scrolls when it's taller than its room (the speeds, on a phone held sideways).
            Column(
                Modifier
                    .then(if (blurred) Modifier.background(PlayerMenuFrost) else Modifier)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
            ) {
                when (page) {
                    SettingsPage.Main -> {
                        if (qualities.isNotEmpty()) {
                            SettingRow(TuneIcon, "Quality", qualityLabel) { page = SettingsPage.Quality }
                        }
                        if (speed != null) {
                            SettingRow(SpeedIcon, "Playback speed", speedLabel(speed)) { page = SettingsPage.Speed }
                        }
                    }
                    SettingsPage.Quality -> {
                        ChoicesHeader("Quality") { page = SettingsPage.Main }
                        (listOf<Int?>(null) + qualities).forEach { q ->
                            Choice(
                                label = when {
                                    q != null -> "${q}p"
                                    chosenQuality == null && playingQuality != null -> "Auto (${playingQuality}p)"
                                    else -> "Auto"
                                },
                                selected = q == chosenQuality,
                            ) {
                                onPickQuality(q)
                                onDismiss()
                            }
                        }
                    }
                    SettingsPage.Speed -> {
                        ChoicesHeader("Playback speed") { page = SettingsPage.Main }
                        Speeds.forEach { s ->
                            Choice(speedLabel(s), selected = s == speed) {
                                onPickSpeed(s)
                                onDismiss()
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Where the ⚙ menu goes in a [window] this big: [gap] above [anchor], growing upwards, with
 * its right edge at the anchor's ([width] wide), or its left edge ([alignLeft], the chapters,
 * from the time pill at the left). Below the anchor instead when it's [height] tall and that
 * doesn't fit above, unless there's even less room below. Either way it may be as tall as the
 * room on its side, and scrolls when it's taller. It stays [gap] inside [area]: the window
 * inside Android's bars ([menuArea]).
 *
 * LEFT, not START: [x] is from the window's left edge (where the anchor's bounds are
 * measured from) in either direction of text; START would measure it from the right.
 */
@SuppressLint("RtlHardcoded")
internal fun menuPlace(
    anchor: IntRect,
    window: IntSize,
    height: Int,
    width: Int,
    gap: Int,
    alignLeft: Boolean = false,
    area: IntRect = IntRect(IntOffset.Zero, window),
): MenuPlace {
    val x = (if (alignLeft) anchor.left else anchor.right - width).coerceAtMost(area.right - width - gap).coerceAtLeast(area.left + gap)
    val above = (anchor.top - area.top - gap * 2).coerceAtLeast(0)
    val below = (area.bottom - anchor.bottom - gap * 2).coerceAtLeast(0)
    return if (height <= above || above >= below) {
        MenuPlace(Gravity.BOTTOM or Gravity.LEFT, x, window.height - anchor.top + gap, above)
    } else {
        MenuPlace(Gravity.TOP or Gravity.LEFT, x, anchor.bottom + gap, below)
    }
}

/**
 * A row of the ⚙ menu: an icon (or the room for one), [label], then [trailing]. [modifier]
 * says what tapping it does, with its semantics (a button, or a choice that's selected or not).
 */
@Composable
private fun MenuRow(
    icon: ImageVector?,
    label: String,
    modifier: Modifier = Modifier,
    labelStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    iconDescription: String? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = PlayerMenuRowHeight)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(PlayerMenuIconSize)) {
            if (icon != null) Icon(icon, iconDescription, tint = PlayerMenuText, modifier = Modifier.matchParentSize())
        }
        Text(
            label,
            style = labelStyle,
            color = PlayerMenuText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        trailing()
    }
}

/** A setting in the ⚙ menu: its icon and name, then what it's set to and ›, which opens its choices. */
@Composable
private fun SettingRow(icon: ImageVector, name: String, value: String, onClick: () -> Unit) {
    MenuRow(icon, name, Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = PlayerMenuDetail,
            maxLines = 1,
            modifier = Modifier.padding(start = 8.dp),
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = PlayerMenuDetail,
            modifier = Modifier.size(18.dp),
        )
    }
}

/** Above a setting's choices: its name, with ‹ to go back to the settings. */
@Composable
private fun ChoicesHeader(name: String, onBack: () -> Unit) {
    MenuRow(
        Icons.AutoMirrored.Filled.KeyboardArrowLeft,
        name,
        Modifier.clickable(onClickLabel = "Back to the settings", role = Role.Button, onClick = onBack),
        labelStyle = MaterialTheme.typography.labelLarge,
    )
    HorizontalDivider(color = Color.White.copy(alpha = 0.2f))
}

/** One of a setting's choices, ✓ when it's the one in use. */
@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    MenuRow(
        if (selected) Icons.Default.Check else null,
        label,
        Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
    )
}

/** Material's "tune" icon (sliders), for the quality (the core icon set doesn't have it). */
private val TuneIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Tune") {
        addPath(
            addPathNodes(
                "M3 17v2h6v-2H3zM3 5v2h10V5H3zm10 16v-2h8v-2h-8v-2h-2v6h2zM7 9v2H3v2h4v2h2V9H7zm14 4v-2H11v2h10zm-6-4h2V7h4V5h-4V3h-2v6z",
            ),
            fill = SolidColor(Color.Black),
        )
    }
}

/** Material's "speed" icon (a gauge), for the playback speed (the core icon set doesn't have it). */
private val SpeedIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Speed") {
        addPath(
            addPathNodes(
                "M20.38 8.57l-1.23 1.85a8 8 0 0 1-.22 7.58H5.07A8 8 0 0 1 15.58 6.85l1.85-1.23A10 10 0 0 0 3.35 19" +
                    "a2 2 0 0 0 1.72 1h13.85a2 2 0 0 0 1.74-1 10 10 0 0 0-.27-10.44zm-9.79 6.84a2 2 0 0 0 2.83 0" +
                    "l5.66-8.49-8.49 5.66a2 2 0 0 0 0 2.83z",
            ),
            fill = SolidColor(Color.Black),
        )
    }
}

/** An error, tagged for the smoke test, with a way to try again. */
@Composable
private fun ErrorMessage(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(TAG_ERROR))
        TextButton(onClick = onRetry, contentPadding = PaddingValues(0.dp)) { Text("Try again") }
    }
}

/**
 * Over a video that can't be played, where it would play: its thumbnail, dimmed, and why
 * (tagged for the smoke test), with Try again when that might help. A members-only video
 * says so under a lock. Minimized, just the thumbnail ([showText] false).
 */
@Composable
private fun Unplayable(
    error: PlayerUiState.Error,
    thumbnail: String?,
    showText: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        AsyncImage(
            model = thumbnail,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.3f,
            modifier = Modifier.fillMaxSize(),
        )
        if (!showText) return@Box
        Column(
            Modifier.widthIn(max = 480.dp).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (error.membersOnly) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                Text(
                    "Members only",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                )
            }
            Text(
                error.message,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f),
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag(TAG_ERROR),
            )
            if (error.canRetry) {
                OutlinedButton(
                    onClick = onRetry,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                    modifier = Modifier.padding(top = 12.dp),
                ) { Text("Try again") }
            }
        }
    }
}

/** YouTube's thumbnail for the video at [url] (its 16:9 picture is the middle of it), when no list gave one. */
private fun thumbnailOf(url: String): String? = videoIdOf(url)?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }

/** Under a video that can't be played: what it is, as the list it was tapped in has it. */
@Composable
private fun UnplayableDetails(video: VideoItem, onOpenChannel: (Channel) -> Unit) {
    Text(video.title, style = MaterialTheme.typography.titleMedium)
    if (video.uploader.isNotBlank()) {
        val channel = video.channelUrl?.let { Channel(it, video.uploader, video.channelAvatarUrl) }
        ChannelLine(channel, video.uploader, subscribers = "", onOpenChannel, Modifier.padding(top = 12.dp))
    }
}

/** The uploader's avatar and name (and subscribers), which open the channel's page when it's known. */
@Composable
private fun ChannelLine(
    channel: Channel?,
    name: String,
    subscribers: String,
    onOpenChannel: (Channel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .then(
                if (channel == null) Modifier
                else Modifier.clickable(onClickLabel = "Open the channel") { onOpenChannel(channel) },
            )
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ChannelAvatar(channel?.avatarUrl, Modifier.size(40.dp))
        Column {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subscribers.isNotEmpty()) {
                Text(
                    subscribers,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * YouTube's "Made with AI" label, under the title: the label in a pill, then what it means
 * ("Sounds or visuals were altered or fully generated."), in YouTube's words.
 */
@Composable
private fun AiLabelLine(label: AiLabel, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .glassSurface(CircleShape, glassColors())
                .padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(SparklesIcon, contentDescription = null, modifier = Modifier.size(14.dp))
            Text(label.header, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
        }
        if (label.text.isNotBlank()) {
            Text(
                label.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

/** Material's "auto awesome" icon (sparkles), the usual sign for AI (the core icon set doesn't have it). */
private val SparklesIcon: ImageVector by lazy {
    materialIcon(name = "Filled.AutoAwesome") {
        addPath(
            addPathNodes(
                "M19 9l1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5" +
                    "L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z",
            ),
            fill = SolidColor(Color.Black),
        )
    }
}

private fun lerp(start: Int, stop: Int, fraction: Float): Int = (start + (stop - start) * fraction).roundToInt()

@Composable
private fun VideoDetails(
    state: PlayerUiState.Ready,
    isSubscribed: Boolean,
    onToggleSubscribe: () -> Unit,
    onSegmentClick: (Segment) -> Unit,
    onLink: (String) -> Unit,
    onOpenChannel: (Channel) -> Unit,
    savedForLater: Boolean,
    onToggleWatchLater: () -> Unit,
    onRetrySegments: () -> Unit,
) {
    Text(state.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag(TAG_TITLE))
    state.aiLabel?.let { AiLabelLine(it, Modifier.padding(top = 8.dp)) }
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The avatar and name open the channel's page.
        ChannelLine(state.channel, state.uploader, state.subscribers, onOpenChannel, Modifier.weight(1f))
        // Subscribe, then Watch later next to it: icons, in the theme's colour once they're on.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.channel != null) {
                var confirm by remember { mutableStateOf(false) }
                ToggleIcon(isSubscribed, { if (isSubscribed) confirm = true else onToggleSubscribe() }, if (isSubscribed) SubscribedIcon else SubscribeIcon, "Subscribe")
                if (confirm && isSubscribed) ConfirmUnsubscribe(state.channel.name, onConfirm = onToggleSubscribe, onDismiss = { confirm = false })
            }
            ToggleIcon(savedForLater, onToggleWatchLater, if (savedForLater) BookmarkIcon else BookmarkBorderIcon, "Watch later")
        }
    }

    DescriptionBox(state.stats, state.description, onLink)

    // What SponsorBlock skips, in a glass box like the description's.
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .glassSurface(DetailsBoxShape, glassColors())
            .padding(12.dp),
    ) {
        Text(
            "SponsorBlock",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        val segments = state.segments
        when {
            state.segmentsFailed -> Column {
                Text("Couldn't reach SponsorBlock, so nothing is skipped in this video.")
                TextButton(onClick = onRetrySegments, contentPadding = PaddingValues(0.dp)) { Text("Try again") }
            }
            segments == null -> Text("Looking up segments…")
            segments.isEmpty() -> Text("No segments to skip in this video.")
            else -> {
                segments.forEach { seg ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSegmentClick(seg) }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(
                            "${SponsorCategory.labelFor(seg.category)}  " +
                                "${formatDuration(seg.startMs / 1000).ifEmpty { "0:00" }} → " +
                                formatDuration(seg.endMs / 1000),
                        )
                    }
                }
                Text(
                    "Tap a segment to watch it instead of skipping.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** The description's box, and SponsorBlock's under it. */
private val DetailsBoxShape = RoundedCornerShape(16.dp)

/**
 * Subscribe or Watch later, next to the channel: just its icon, in a round glass button like
 * the top bar's, filled in with the theme's colour while it's [on] (subscribed, or the video's
 * saved). [label] is what it is, for TalkBack, which also says whether it's on.
 */
@Composable
internal fun ToggleIcon(on: Boolean, onToggle: () -> Unit, icon: ImageVector, label: String) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .size(40.dp)
            .then(
                if (on) Modifier.clip(CircleShape).background(colors.primary)
                else Modifier.glassSurface(CircleShape, glassColors()),
            )
            .toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle() }),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (on) colors.onPrimary else LocalContentColor.current)
    }
}

/** Material's "person add" and "how to reg" (a person with a tick): Subscribe, and subscribed (the core icon set has neither). */
private val SubscribeIcon: ImageVector by lazy {
    materialIcon(name = "Filled.PersonAdd") {
        addPath(
            addPathNodes(
                "M15 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm-9-2V7H4v3H1v2h3v3h2v-3h3v-2H6z" +
                    "m9 4c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z",
            ),
            fill = SolidColor(Color.Black),
        )
    }
}

internal val SubscribedIcon: ImageVector by lazy {
    materialIcon(name = "Filled.HowToReg") {
        addPath(
            addPathNodes(
                "M9 17l3-2.94c-.39-.04-.68-.06-1-.06-2.67 0-8 1.34-8 4v2h9l-3-3zm2-5c2.21 0 4-1.79 4-4s-1.79-4-4-4" +
                    "-4 1.79-4 4 1.79 4 4 4zm4.47 8.5L12 17l1.4-1.41 2.07 2.08 5.13-5.17 1.4 1.41-6.53 6.59z",
            ),
            fill = SolidColor(Color.Black),
        )
    }
}

/** YouTube-style description: a glass box with views and date, a few lines, tap for the rest. */
@Composable
private fun DescriptionBox(stats: String, description: Description?, onLink: (String) -> Unit) {
    val linkColor = MaterialTheme.colorScheme.primary
    val text = remember(description, linkColor) { descriptionText(description, linkColor) }
    if (stats.isBlank() && text.isBlank()) return
    var expanded by rememberSaveable(text.text) { mutableStateOf(false) }
    // Links in the description go to the player (timestamps, other videos) instead of
    // straight to another app.
    val links = remember(onLink) {
        object : UriHandler {
            override fun openUri(uri: String) = onLink(uri)
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .glassSurface(DetailsBoxShape, glassColors())
            .clickable { expanded = !expanded }
            .padding(12.dp),
    ) {
        if (stats.isNotBlank()) Text(stats, style = MaterialTheme.typography.labelLarge)
        if (text.isNotBlank()) {
            CompositionLocalProvider(LocalUriHandler provides links) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Text(
            if (expanded) "Show less" else "…more",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private fun descriptionText(description: Description?, linkColor: Color): AnnotatedString {
    val content = description?.content.orEmpty().trim()
    if (content.isEmpty()) return AnnotatedString("")
    // YouTube sends HTML (links, line breaks); fromHtml keeps the links tappable, and the
    // color shows which parts are links.
    return if (description?.type == Description.Type.HTML) {
        AnnotatedString.fromHtml(content, linkStyles = TextLinkStyles(SpanStyle(color = linkColor)))
    } else {
        AnnotatedString(content)
    }
}
