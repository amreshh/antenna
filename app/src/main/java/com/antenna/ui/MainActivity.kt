package com.antenna.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.view.OrientationEventListener
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.antenna.R
import com.antenna.data.Channel
import com.antenna.data.OpenSource
import com.antenna.data.PlaylistItem
import com.antenna.data.Prefs
import com.antenna.data.VideoItem
import com.antenna.data.WatchHistoryStore
import com.antenna.data.WatchLaterStore
import com.antenna.data.clearWatched
import com.antenna.data.videoIdOf
import com.antenna.data.watchUrl
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/**
 * The app's only screen: the tabs, with the player drawn over them (PlayerSheet). Minimizing
 * the player keeps it playing in a bar above the tabs while you browse.
 *
 * Also opens YouTube video links shared from or opened in other apps (singleTask, so they
 * play here rather than in a second copy of the app). Rotation, resizing and dark mode are
 * handled by the screen itself (see the manifest), so they don't interrupt the video.
 */
class MainActivity : ComponentActivity() {

    private companion object {
        val YOUTUBE_URL = Regex("""https?://(www\.|m\.)?(youtube\.com|youtu\.be)/\S+""")
    }

    private val player: PlayerViewModel by viewModels()

    @kotlin.OptIn(ExperimentalComposeUiApi::class) // testTagsAsResourceId
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Not again when the screen is recreated, or reopened from Recents with the link
        // that first opened it: the player remembers what was playing.
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromRecents) openLink(intent, fromAnotherVideo = false)

        setContent {
            AntennaTheme {
                val dock = remember { MiniPlayerDock { player.currentUrl != null } }
                val config = LocalConfiguration.current
                // A phone on its side has no room for anything but the video. A tablet held
                // sideways does, so only go fullscreen there when asked to.
                val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
                val autoFullscreen = landscape && isShortWindow()
                val open = player.currentUrl != null
                val fullscreen = open && player.expanded && (player.userFullscreen || autoFullscreen)
                LaunchedEffect(fullscreen) { applyImmersive(fullscreen) }
                // Phones turn sideways for fullscreen video; tablets already have the room, so leave them be.
                val phone = config.smallestScreenWidthDp < 600
                // Out of fullscreen, a phone held sideways turns upright, as YouTube's does, and
                // stays so until it's held upright: sideways, it would be fullscreen again at once.
                var holdUpright by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(player.userFullscreen, phone, holdUpright) {
                    requestedOrientation = when {
                        phone && player.userFullscreen -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        phone && holdUpright -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                }
                if (holdUpright) WhenUpright { holdUpright = false }
                // There's room for the normal layout out of fullscreen: on a phone held
                // sideways too, which then turns upright; not in a window too short for it
                // (beside another app, where it can't turn).
                val canLeaveFullscreen = player.userFullscreen || (phone && !isInMultiWindowMode)
                val onFullscreenChange = { on: Boolean ->
                    if (!on && phone && landscape) holdUpright = true
                    player.setFullscreen(on)
                }

                CompositionLocalProvider(LocalMiniPlayerDock provides dock) {
                    // Test tags are resource ids for UI Automator (the smoke test).
                    Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                        // The channel's and playlists' pages shown in place of a tab, with the tabs
                        // still along the bottom (opened from search, the feed, a channel's page or
                        // the player), the last opened on top; here so the player can open one too.
                        var places by rememberSaveable(stateSaver = PlacesSaver) { mutableStateOf(emptyList<Place>()) }
                        // Under the full-size player, a keyboard's Tab and arrows don't go to the
                        // tabs and lists it covers (Enter would act on them unseen), and what had
                        // the focus there lets go of it.
                        val covered = open && player.expanded
                        var focusUnder by remember { mutableStateOf(false) }
                        val focusManager = LocalFocusManager.current
                        LaunchedEffect(covered) { if (covered && focusUnder) focusManager.clearFocus() }
                        Box(
                            Modifier
                                .focusProperties { onEnter = { if (covered) cancelFocusChange() } }
                                .onFocusChanged { focusUnder = it.hasFocus }
                                .focusGroup(),
                        ) {
                            MainScreen(onOpenVideo = player::open, places = places, onPlacesChange = { places = it })
                        }
                        if (open) {
                            PlayerSheet(
                                vm = player,
                                onOpenChannel = {
                                    player.minimize()
                                    places = places.open(Place.OfChannel(it))
                                },
                                fullscreen = fullscreen,
                                showFullscreenButton = !fullscreen || canLeaveFullscreen,
                                onFullscreenChange = onFullscreenChange,
                            )
                        }
                        // Over everything: the app's look stops at Android's navigation bar.
                        NavigationBarBackground()
                        // Over the dock, or lower where the player covers it.
                        GlassToastHost(lift = if (open && player.expanded) ToastLow else ToastOverDock)
                    }
                }
            }
        }

        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { player.runWhileStarted() } }
    }

    /** A link shared to the app, or opened with it, while it's already open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openLink(intent, fromAnotherVideo = true)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge() // the status bar icons follow dark mode
    }

    override fun onStop() {
        super.onStop()
        player.onStop(changingConfigurations = isChangingConfigurations)
    }

    /**
     * Plays the video in a link from another app, from where the link says (t=754,
     * t=1h2m3s) if it does. Other apps can send anything, so only the video id and the time
     * are taken from it, and the link is rebuilt from the id. With [fromAnotherVideo], Back
     * returns to the video that was playing.
     */
    private fun openLink(intent: Intent, fromAnotherVideo: Boolean) {
        val link = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            // Text shared from another app, styled text too: the first YouTube link in it.
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.let { YOUTUBE_URL.find(it)?.value }
            else -> return // opened from the launcher
        }
        val url = link?.let(::videoIdOf)?.let(::watchUrl)
        val startMs = link?.let { startSeconds(it.toUri()) }?.times(1000)
        when {
            url == null -> GlassToast.show("Not a YouTube video link")
            fromAnotherVideo -> player.openLink(url, OpenSource.Link, startMs = startMs)
            else -> player.open(url, OpenSource.Link, startMs = startMs)
        }
    }

    private fun applyImmersive(on: Boolean) {
        val controller = window.insetsController ?: return
        if (on) {
            controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsets.Type.systemBars())
        } else {
            controller.show(WindowInsets.Type.systemBars())
        }
    }
}

internal enum class Tab(val label: String) {
    ForYou("For you"), Subscriptions("Subscriptions"), WatchLater("Watch later"), History("History"), Analytics("Analytics")
}
private enum class Overlay { Settings, Channels }

/**
 * The tabs, in frosted glass: each scrolls under the bar at the top, with the search box in
 * its middle, and under the dock of tabs floating at the bottom (GlassScaffold). A search's
 * results, and channels' and playlists' pages ([places], the last opened on top), show in
 * place of the tab.
 */
@Composable
internal fun MainScreen(onOpenVideo: (VideoItem, OpenSource) -> Unit, places: List<Place>, onPlacesChange: (List<Place>) -> Unit) {
    /** Opens a video, noting where from (the watch log's "Where you open videos"). */
    fun openFrom(source: OpenSource): OpenVideo = { video -> onOpenVideo(video, source) }
    var tab by rememberSaveable { mutableStateOf(Tab.ForYou) }
    var overlay by rememberSaveable { mutableStateOf<Overlay?>(null) }
    /** A search's results: shown in place of the current tab. */
    var searching by rememberSaveable { mutableStateOf(false) }
    /** The pages the search was made on, to go back to when its results close. */
    var searchedFrom by rememberSaveable(stateSaver = PlacesSaver) { mutableStateOf(emptyList<Place>()) }
    val search = viewModel<SearchViewModel>()
    /** Where the search box is, for the suggestions under it. */
    val searchBox = remember { SearchAnchor() }
    // Keeps each tab's saved state (how far down its list is scrolled) while another tab or
    // screen replaces it, so Back from a channel returns to the same spot in the results; and
    // each page's in the pile, so Back from a playlist returns to the same spot on its channel's.
    val tabsState = rememberSaveableStateHolder()
    /** What a page in the pile keeps, by where it is in the pile and what it is. */
    fun placeKey(at: Int, place: Place) = "place:$at:${place.key}"

    /** Opens a channel's page or a playlist's, over what's shown. */
    fun open(place: Place) = onPlacesChange(places.open(place))
    val openChannel = { channel: Channel -> open(Place.OfChannel(channel)) }
    val openPlaylist = { playlist: PlaylistItem -> open(Place.OfPlaylist(playlist)) }

    /** Closes the pages shown, for a tab: they start from the top when they're opened again. */
    fun closePlaces() {
        places.forEachIndexed { at, place -> tabsState.removeState(placeKey(at, place)) }
        onPlacesChange(emptyList())
    }

    /**
     * Leaves the results: back to the page the search was made on, if it was, or else the tab,
     * with the search box empty again.
     */
    fun closeSearch() {
        searching = false
        search.clear()
        if (searchedFrom.isNotEmpty()) onPlacesChange(searchedFrom)
        searchedFrom = emptyList()
    }

    /** A search was made: its results show, over the page it was made on (closing them goes back there). */
    fun showResults() {
        if (places.isNotEmpty()) {
            searchedFrom = places
            onPlacesChange(emptyList())
        }
        searching = true
    }
    var confirmClearHistory by remember { mutableStateOf(false) }
    /** How many watched videos Remove watched would take off Watch later, while it asks; 0 otherwise. */
    var confirmRemoveWatched by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val prefs = remember(context) { Prefs(context) }
    /** Taps on the tab that's showing ([LocalScrollToTop]). */
    val scrollToTop = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }

    when (overlay) {
        Overlay.Settings -> {
            BackHandler { overlay = null }
            SettingsScreen(onBack = { overlay = null })
            return
        }
        Overlay.Channels -> {
            BackHandler { overlay = null }
            ChannelsScreen(vm = viewModel<FeedViewModel>(), onBack = { overlay = null })
            return
        }
        null -> Unit
    }
    // The search box, and its suggestions under it, on the tabs and on a channel's page alike.
    val searchField = @Composable { SearchField(search, searchBox, onSearch = ::showResults) }
    val suggestions = @Composable { backdrop: Backdrop, barBottom: Dp ->
        SearchSuggestions(search, searchBox, backdrop, barBottom) { text ->
            search.searchFor(text)
            searchBox.leave()
            showResults()
        }
    }
    /**
     * The tabs along the bottom, with the mini player's place above them: under the tab that's
     * showing and under a channel's page, like YouTube's. On a channel's page a tab closes it.
     */
    val bottomBar = @Composable { backdrop: Backdrop ->
        TabsDock(
            backdrop,
            selected = tab.takeUnless { searching },
            onSelect = { t ->
                // The tab that's showing, tapped again: its list back to the top.
                if (t == tab && !searching && places.isEmpty()) scrollToTop.tryEmit(Unit)
                closePlaces()
                tab = t
                if (searching) {
                    searching = false
                    search.clear()
                }
                searchedFrom = emptyList()
            },
        )
    }
    // A channel's page or a playlist's, shown in place of the tab (or the search results, or
    // the page) it was opened from; Back goes back there.
    places.lastOrNull()?.let { place ->
        val key = placeKey(places.lastIndex, place)
        val back = {
            tabsState.removeState(key) // opened again, it starts from the top
            onPlacesChange(places.dropLast(1))
        }
        BackHandler(onBack = back)
        tabsState.SaveableStateProvider(key) {
            when (place) {
                is Place.OfChannel -> ChannelScreen(
                    viewModel<ChannelViewModel>(), place.channel,
                    onBack = back,
                    onOpenVideo = openFrom(OpenSource.Channel),
                    onOpenPlaylist = openPlaylist,
                    search = searchField,
                    suggestions = suggestions,
                    bottomBar = bottomBar,
                )
                is Place.OfPlaylist -> PlaylistScreen(
                    viewModel<PlaylistViewModel>(), place.playlist,
                    onBack = back,
                    onOpenVideo = openFrom(OpenSource.Playlist),
                    onOpenChannel = openChannel,
                    search = searchField,
                    suggestions = suggestions,
                    bottomBar = bottomBar,
                )
            }
        }
        return
    }
    BackHandler(enabled = searching) { closeSearch() }

    if (confirmRemoveWatched > 0) {
        val n = confirmRemoveWatched
        FrostedDialog(
            onDismissRequest = { confirmRemoveWatched = 0 },
            title = { Text("Remove watched videos?") },
            text = { Text(if (n == 1) "This takes the video you've watched off Watch later." else "This takes the $n videos you've watched off Watch later.") },
            confirmButton = {
                TextButton(onClick = {
                    val history = WatchHistoryStore.get(context)
                    val removed = WatchLaterStore.get(context).removeWatched { history.entryFor(it.url)?.isWatched == true }
                    confirmRemoveWatched = 0
                    GlassToast.show("Removed $removed watched video${if (removed == 1) "" else "s"}")
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveWatched = 0 }) { Text("Cancel") }
            },
        )
    }

    if (confirmClearHistory) {
        FrostedDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("Clear watch history?") },
            text = { Text("This also resets your For you recommendations.") },
            confirmButton = {
                TextButton(onClick = {
                    clearWatched(context) // and what else was recorded about it (the watch log)
                    confirmClearHistory = false
                }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) { Text("Cancel") }
            },
        )
    }

    GlassScaffold(
        fields = if (searching) Fields.ForYou else tab.fields(prefs),
        topBar = { backdrop, covered ->
            GlassTopBar(
                backdrop,
                covered,
                start = {
                    if (searching) {
                        GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", onClick = ::closeSearch)
                    } else {
                        AntennaLogo(onClick = { tab = Tab.ForYou })
                        // The other tabs say what they are with their lists; Analytics is a page of its own.
                        // Not on a phone: beside the search box, there's no room for it.
                        if (tab == Tab.Analytics) {
                            Text("Analytics", style = AnalyticsText.pageTitle, maxLines = 1, softWrap = false, modifier = Modifier.wholeOrNothing().padding(start = 12.dp))
                        }
                    }
                },
                search = searchField,
                actions = {
                    if (!searching) {
                        when (tab) {
                            Tab.Subscriptions -> GlassIconButton(Icons.Default.Edit, contentDescription = "Manage subscriptions", onClick = { overlay = Overlay.Channels })
                            Tab.History -> GlassIconButton(Icons.Default.Delete, contentDescription = "Clear history", onClick = { confirmClearHistory = true })
                            // A trash can, as on History; it asks first, as the icon doesn't say which go.
                            Tab.WatchLater -> GlassIconButton(Icons.Default.Delete, contentDescription = "Remove watched videos", onClick = {
                                val history = WatchHistoryStore.get(context)
                                val watched = WatchLaterStore.get(context).videos.value.count { history.entryFor(it.url)?.isWatched == true }
                                if (watched == 0) GlassToast.show("No watched videos to remove") else confirmRemoveWatched = watched
                            })
                            Tab.ForYou, Tab.Analytics -> Unit
                        }
                    }
                    GlassIconButton(Icons.Default.Settings, contentDescription = "Settings", onClick = { overlay = Overlay.Settings })
                },
            )
        },
        bottomBar = bottomBar,
        overlay = suggestions,
    ) {
        val modifier = Modifier.fillMaxSize()
        CompositionLocalProvider(LocalScrollToTop provides scrollToTop) {
            tabsState.SaveableStateProvider(if (searching) "search" else tab.name) {
                if (searching) {
                    SearchResults(search, openFrom(OpenSource.Search), onOpenChannel = openChannel, onOpenPlaylist = openPlaylist, modifier)
                    return@SaveableStateProvider
                }
                when (tab) {
                    Tab.ForYou -> ForYouTab(viewModel<ForYouViewModel>(), openFrom(OpenSource.ForYou), openChannel, modifier)
                    Tab.Subscriptions -> FeedTab(
                        vm = viewModel<FeedViewModel>(),
                        onOpenVideo = openFrom(OpenSource.Subscriptions),
                        onOpenChannel = openChannel,
                        onManage = { overlay = Overlay.Channels },
                        modifier = modifier,
                    )
                    Tab.WatchLater -> WatchLaterTab(openFrom(OpenSource.WatchLater), modifier)
                    Tab.History -> HistoryTab(openFrom(OpenSource.History), openChannel, modifier)
                    Tab.Analytics -> AnalyticsTab(onOpenChannel = openChannel, modifier = modifier)
                }
            }
        }
    }
}

internal fun Tab.icon(): ImageVector = when (this) {
    Tab.ForYou -> Icons.Default.Home
    Tab.Subscriptions -> Icons.AutoMirrored.Filled.List
    Tab.WatchLater -> BookmarkIcon
    Tab.History -> Icons.Default.DateRange
    Tab.Analytics -> AnalyticsIcon
}

/**
 * The colour fields behind a tab. Analytics starts with those of the part it was left on, and
 * sets each part's own as it's picked (ScreenFields).
 */
private fun Tab.fields(prefs: Prefs): List<ColourField> = when (this) {
    Tab.ForYou -> Fields.ForYou
    Tab.Subscriptions -> Fields.Subscriptions
    Tab.WatchLater, Tab.History -> Fields.History
    Tab.Analytics -> (AnalyticsSection.entries.firstOrNull { it.name == prefs.analyticsSection } ?: AnalyticsSection.Habits).fields
}

/** The logo, in the top bar like YouTube's. Tapping it goes home: the For you tab. */
@Composable
private fun AntennaLogo(onClick: () -> Unit) {
    // No background behind the TV; its white lines turn navy on the white bar.
    val logo = if (isSystemInDarkTheme()) R.drawable.ic_logo_dark else R.drawable.ic_logo_light
    // A button's 48 dp to tap, with the logo where it was: the box starts 8 dp further left.
    Box(
        Modifier
            .offset(x = (-8).dp)
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = "Go to For you", role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(logo), contentDescription = "Antenna", modifier = Modifier.size(32.dp))
    }
}

/** The search's error message, for the smoke test (it tells YouTube's limits from bugs). */
internal const val TAG_SEARCH_ERROR = "search_error"

/**
 * The search's results, for the smoke test: For you's videos, under the search box until it
 * searches, have channel avatars too.
 */
internal const val TAG_SEARCH_RESULTS = "search_results"

/**
 * A search's results: videos (newest first), channels and playlists, loading more as they're
 * scrolled to the end; or why there are none.
 */
@Composable
private fun SearchResults(
    vm: SearchViewModel,
    onOpenVideo: OpenVideo,
    onOpenChannel: (Channel) -> Unit,
    onOpenPlaylist: (PlaylistItem) -> Unit,
    modifier: Modifier,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    VideoGrid(modifier.testTag(TAG_SEARCH_RESULTS)) {
        val error = state.error
        if (error != null && state.items.isEmpty()) {
            fullWidthItem(key = "error") {
                Text(
                    error,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(vertical = 16.dp).testTag(TAG_SEARCH_ERROR),
                )
            }
        }
        resultItems(state.items, onOpenVideo, onOpenChannel, onOpenPlaylist)
        if (state.items.isEmpty()) {
            if (state.loading) {
                fullWidthItem {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        } else if (state.loading || state.canLoadMore) {
            // At the bottom: the next page, or why it didn't load, with Try again.
            loadMoreItem(state.loading, state.moreError, loaded = state.items.size, onLoadMore = vm::loadMore)
        }
    }
}

@Composable
internal fun VideoRow(
    item: VideoItem,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    onChannelClick: (() -> Unit)? = null,
) {
    // Watch progress comes straight from the history store, so every list
    // (search, feed, For you, up next) shows the red bar like YouTube does.
    val entry = rememberHistoryEntry(item)

    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = if (trailing == null) 16.dp else 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        VideoThumbnail(item, entry, Modifier.width(160.dp))
        VideoText(item, entry, Modifier.weight(1f), onChannelClick = onChannelClick)
        trailing?.invoke()
    }
}

/**
 * Calls [onUpright] once the device is held upright, as its sensors tell, or at once if they
 * can't tell. It may be held any way while the screen is turned some other way.
 */
@Composable
private fun WhenUpright(onUpright: () -> Unit) {
    val context = LocalContext.current
    val upright by rememberUpdatedState(onUpright)
    DisposableEffect(context) {
        val sensors = object : OrientationEventListener(context) {
            // 0° is upright; ORIENTATION_UNKNOWN (-1) is lying flat
            override fun onOrientationChanged(degrees: Int) {
                if (degrees in 0..30 || degrees >= 330) upright()
            }
        }
        if (sensors.canDetectOrientation()) sensors.enable() else upright()
        onDispose { sensors.disable() }
    }
}
