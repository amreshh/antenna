package com.antenna.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.antenna.data.Channel
import com.antenna.data.SubscriptionStore
import com.antenna.data.WatchHistoryStore
import com.antenna.data.forgetWatched
import kotlinx.coroutines.flow.first

/** History tab: everything you've opened, newest first, each with its channel's avatar, which opens the channel. */
@Composable
fun HistoryTab(onOpenVideo: OpenVideo, onOpenChannel: (Channel) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember(context) { WatchHistoryStore.get(context) }
    val entries by store.entries.collectAsStateWithLifecycle()
    val loaded by store.loaded.collectAsStateWithLifecycle()
    val subscribed by remember(context) { SubscriptionStore.get(context) }.channels.collectAsStateWithLifecycle()
    val sorted = remember(entries) { entries.values.sortedByDescending { it.lastWatchedAt } }
    if (!loaded) return // not "No history yet" while it's still loading

    if (sorted.isEmpty()) {
        EmptyMessage("No history yet", "Videos you watch will show up here.", modifier)
        return
    }
    // Videos watched before the history kept avatars get theirs from elsewhere (withAvatars).
    val videos = remember(sorted, subscribed) { sorted.map { it.video }.withAvatars(entries, subscribed) }
    VideoGrid(modifier) { wide ->
        videoItems(
            videos,
            wide,
            onClick = onOpenVideo,
            onChannelClick = onOpenChannel,
            trailing = { video ->
                // With what else was recorded about it (the watch log).
                IconButton(onClick = { forgetWatched(context, video.url) }) {
                    Icon(Icons.Default.Close, contentDescription = "Remove from history")
                }
            },
        )
    }
}
