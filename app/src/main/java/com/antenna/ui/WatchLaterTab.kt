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
import com.antenna.data.WatchLaterStore
import kotlinx.coroutines.flow.first

/** Watch later tab: the videos you saved, newest first; ✕ takes one off. */
@Composable
fun WatchLaterTab(onOpenVideo: OpenVideo, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember(context) { WatchLaterStore.get(context) }
    val videos by store.videos.collectAsStateWithLifecycle()

    if (videos.isEmpty()) {
        EmptyMessage(
            "Nothing saved yet",
            "Save videos to watch later from the ⋮ menu on any video, or with Watch later under the one you're watching.",
            modifier,
        )
        return
    }
    VideoGrid(modifier) { wide ->
        videoItems(
            videos,
            wide,
            onClick = onOpenVideo,
            trailing = { video ->
                IconButton(onClick = { store.remove(video.url) }) {
                    Icon(Icons.Default.Close, contentDescription = "Remove from Watch later")
                }
            },
        )
    }
}
