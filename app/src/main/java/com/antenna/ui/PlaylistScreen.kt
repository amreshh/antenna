package com.antenna.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.antenna.data.Channel
import com.antenna.data.PlaylistItem

/**
 * A playlist's page, opened from search results or a channel's Playlists tab: what it is (its
 * name, who made it, how many videos, its description) and its videos, in its order, loading
 * more as you scroll. Its bars are the tabs', as on a channel's page: [search] in the middle of
 * the top bar, with its [suggestions], and [bottomBar] along the bottom.
 */
@Composable
internal fun PlaylistScreen(
    vm: PlaylistViewModel,
    playlist: PlaylistItem,
    onBack: () -> Unit,
    onOpenVideo: OpenVideo,
    onOpenChannel: (Channel) -> Unit,
    search: @Composable () -> Unit,
    suggestions: @Composable (backdrop: Backdrop, barBottom: Dp) -> Unit,
    bottomBar: @Composable (backdrop: Backdrop) -> Unit,
) {
    LaunchedEffect(playlist.url) { vm.open(playlist) }
    val state by vm.state.collectAsStateWithLifecycle()
    // Until open() has run, the state can still be the previously shown playlist's.
    val current = state.playlist?.url == playlist.url
    val shown = state.playlist?.takeIf { current } ?: playlist

    GlassScaffold(
        fields = Fields.ForYou,
        topBar = { backdrop, covered ->
            GlassTopBar(
                backdrop,
                covered,
                start = {
                    GlassIconButton(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", onClick = onBack)
                    Text(
                        shown.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                },
                search = search,
            )
        },
        bottomBar = bottomBar,
        overlay = suggestions,
    ) {
        VideoGrid(Modifier.fillMaxSize()) {
            fullWidthItem(key = "header") {
                PlaylistHeader(shown, description = state.description?.takeIf { current }, onOpenChannel, Modifier.padding(vertical = 8.dp))
            }
            if (!current) return@VideoGrid
            val error = state.error
            if (error != null) {
                fullWidthItem(key = "error") {
                    Column(Modifier.padding(16.dp)) {
                        Text(error, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { vm.open(playlist) }) { Text("Try again") }
                    }
                }
                return@VideoGrid
            }
            videoItems(state.items, onClick = onOpenVideo)
            if (state.items.isEmpty()) {
                fullWidthItem(key = "empty") {
                    if (state.loading) {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    } else {
                        Text("This playlist has no videos.", Modifier.padding(16.dp))
                    }
                }
            } else if (state.loading || state.canLoadMore) {
                // At the bottom: the next page, or why it didn't load, with Try again.
                loadMoreItem(state.loading, state.moreError, loaded = state.items.size, onLoadMore = vm::loadMore)
            }
        }
    }
}

/**
 * What the playlist is: its thumbnail on its pile, its name, who made it (their channel's page,
 * when it's known), "Playlist · 24 videos", and its description on a line under those
 * ([description], once the page has loaded), all of it a tap away.
 */
@Composable
private fun PlaylistHeader(playlist: PlaylistItem, description: String?, onOpenChannel: (Channel) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        // Its count is beside it ("Playlist · 5 videos"): not on the picture too.
        PlaylistThumbnail(playlist, Modifier.width(if (isWideWindow()) 240.dp else 136.dp), badge = false)
        Column(Modifier.weight(1f)) {
            Text(playlist.name, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val owner = playlist.uploaderUrl?.let { Channel(it, playlist.uploader) }
            if (playlist.uploader.isNotBlank()) {
                Text(
                    playlist.uploader,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (owner != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .then(
                            if (owner == null) Modifier
                            else Modifier.clip(RoundedCornerShape(4.dp)).clickable(onClickLabel = "Open the channel") { onOpenChannel(owner) },
                        ),
                )
            }
            Kind(PlaylistIcon, listOfNotNull("Playlist", playlistLength(playlist.videoCount)).joinToString(" · "))
            description?.let { ChannelDescription(playlist.name, it, Modifier.padding(top = 4.dp)) }
        }
    }
}
