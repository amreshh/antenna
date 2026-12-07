package com.antenna.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.antenna.data.Channel

/**
 * A channel's page, opened from its avatar in the search results: who it is, a Subscribe
 * button, and its videos, newest first, loading more as you scroll. Its bars are the tabs':
 * [search] (the search box) in the middle of the top bar, with its [suggestions], and
 * [bottomBar] (the tabs, with the mini player's place above them) along the bottom.
 */
@Composable
internal fun ChannelScreen(
    vm: ChannelViewModel,
    channel: Channel,
    onBack: () -> Unit,
    onOpenVideo: OpenVideo,
    search: @Composable () -> Unit,
    suggestions: @Composable (backdrop: Backdrop, barBottom: Dp) -> Unit,
    bottomBar: @Composable (backdrop: Backdrop) -> Unit,
) {
    LaunchedEffect(channel.url) { vm.open(channel) }
    val state by vm.state.collectAsStateWithLifecycle()
    val subscriptions by vm.subscriptions.collectAsStateWithLifecycle()
    // Until open() has run, the state can still be the previously shown channel's.
    val current = state.channel?.url == channel.url
    val shown = state.channel?.takeIf { current } ?: channel
    val subscribed = subscriptions.any { it.url == shown.url }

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
        VideoGrid(Modifier.fillMaxSize()) { wide ->
            fullWidthItem(key = "header") {
                ChannelHeader(
                    shown,
                    subscribers = if (current) state.subscribers else "",
                    subscribed = subscribed,
                    onToggleSubscribe = vm::toggleSubscribe,
                    modifier = Modifier.padding(horizontal = if (wide) 0.dp else 16.dp, vertical = 8.dp),
                )
            }
            if (!current) return@VideoGrid

            val error = state.error
            if (error != null && state.items.isEmpty()) {
                fullWidthItem(key = "error") {
                    Column(Modifier.padding(16.dp)) {
                        Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag(TAG_CHANNEL_ERROR))
                        TextButton(onClick = { vm.open(channel) }) { Text("Try again") }
                    }
                }
            } else if (!state.loading && state.items.isEmpty()) {
                fullWidthItem(key = "empty") {
                    Text("This channel has no videos.", Modifier.padding(16.dp))
                }
            }

            videoItems(state.items, wide, onClick = onOpenVideo)

            if (state.items.isEmpty()) {
                if (state.loading) {
                    fullWidthItem(key = "more") {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
            } else if (state.loading || state.canLoadMore) {
                // At the bottom: the next page, or why it didn't load, with Try again.
                loadMoreItem(state.loading, state.moreError, loaded = state.items.size, onLoadMore = vm::loadMore, inset = if (wide) 0.dp else 16.dp)
            }
        }
    }
}

/** The channel page's name and error message, for the smoke test. */
internal const val TAG_CHANNEL_NAME = "channel_name"
internal const val TAG_CHANNEL_ERROR = "channel_error"

@Composable
private fun ChannelHeader(
    channel: Channel,
    subscribers: String,
    subscribed: Boolean,
    onToggleSubscribe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ChannelAvatar(channel.avatarUrl, Modifier.size(72.dp))
        Column(Modifier.weight(1f)) {
            Text(
                channel.name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(TAG_CHANNEL_NAME),
            )
            if (subscribers.isNotEmpty()) {
                Text(
                    subscribers,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        var confirm by remember { mutableStateOf(false) }
        if (subscribed) {
            OutlinedButton(onClick = { confirm = true }) { Text("Subscribed") }
        } else {
            Button(onClick = onToggleSubscribe) { Text("Subscribe") }
        }
        if (confirm && subscribed) ConfirmUnsubscribe(channel.name, onConfirm = onToggleSubscribe, onDismiss = { confirm = false })
    }
}
