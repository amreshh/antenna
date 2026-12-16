package com.antenna.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.antenna.data.Channel
import com.antenna.data.ChannelItem
import com.antenna.data.PlaylistItem
import com.antenna.data.VideoItem
import com.antenna.data.YouTubeItem

/**
 * Search results: videos as everywhere (their channel's avatar opens the channel; the ⋮ menu),
 * and channels and playlists as cards the size of a video's, so the grid stays even, that say
 * what they are ([ChannelCard], [PlaylistCard]).
 */
internal fun LazyGridScope.resultItems(
    items: List<YouTubeItem>,
    onOpenVideo: OpenVideo,
    onOpenChannel: (Channel) -> Unit,
    onOpenPlaylist: (PlaylistItem) -> Unit,
) = items(
    items,
    key = { it.url },
    contentType = { item ->
        when (item) {
            is VideoItem -> 0
            is ChannelItem -> 1
            is PlaylistItem -> 2
        }
    },
) { item ->
    when (item) {
        is VideoItem -> {
            val channel = item.channelUrl?.let { url -> Channel(url, item.uploader, item.channelAvatarUrl) }
            VideoCard(
                item,
                onClick = { onOpenVideo(item) },
                trailing = { VideoMenu(item) },
                onChannelClick = channel?.let { c -> { onOpenChannel(c) } },
            )
        }
        is ChannelItem -> ChannelCard(item, onClick = { onOpenChannel(item.channel) })
        is PlaylistItem -> PlaylistCard(item, onClick = { onOpenPlaylist(item) })
    }
}

/** Playlists, as cards in a video grid; [withUploader] says who made each (not on its maker's own page). */
internal fun LazyGridScope.playlistItems(items: List<PlaylistItem>, onClick: (PlaylistItem) -> Unit, withUploader: Boolean = true) =
    items(items, key = { it.url }, contentType = { 2 }) { item ->
        PlaylistCard(item, onClick = { onClick(item) }, withUploader = withUploader)
    }

/**
 * A channel in search results: its picture, round as no video's thumbnail is, in the middle
 * of the thumbnail's place; then its name, "Channel" with a person icon and how many people
 * subscribe, and the start of its description.
 */
@Composable
internal fun ChannelCard(item: ChannelItem, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = "Open the channel", onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) {
            ChannelAvatar(item.channel.avatarUrl, Modifier.fillMaxHeight(0.7f).aspectRatio(1f))
        }
        Column(Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp)) {
            Text(item.channel.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Kind(Icons.Outlined.AccountCircle, listOf("Channel", formatCount(item.subscriberCount, "subscriber")).filter { it.isNotEmpty() }.joinToString(" · "))
            if (item.description.isNotBlank()) {
                Text(
                    oneLine(item.description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/**
 * A playlist: its thumbnail on a pile of two more (as YouTube draws playlists), with the
 * playlist icon and how many videos it has on its corner, where a video has its length; then
 * its name, and "Playlist" with that icon again and, with [withUploader], who made it.
 */
@Composable
internal fun PlaylistCard(item: PlaylistItem, onClick: () -> Unit, withUploader: Boolean = true) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = "Open the playlist", onClick = onClick),
    ) {
        PlaylistThumbnail(item, Modifier.fillMaxWidth())
        Column(Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp)) {
            Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Kind(PlaylistIcon, if (withUploader && item.uploader.isNotBlank()) "Playlist · ${item.uploader}" else "Playlist")
        }
    }
}

/**
 * A playlist's thumbnail on its pile, 16:9 in all, with its count of videos on the corner
 * ([badge]: not where the count is written beside it).
 */
@Composable
internal fun PlaylistThumbnail(item: PlaylistItem, modifier: Modifier = Modifier, badge: Boolean = true) {
    val pile = MaterialTheme.colorScheme.onSurface
    Box(modifier.aspectRatio(16f / 9f)) {
        // The two behind it, each a little narrower, showing along its top.
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(0.84f)
                .height(12.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(pile.copy(alpha = 0.18f)),
        )
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 3.dp)
                .fillMaxWidth(0.92f)
                .height(12.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(pile.copy(alpha = 0.34f)),
        )
        Box(Modifier.fillMaxSize().padding(top = 6.dp).clip(RoundedCornerShape(12.dp))) {
            AsyncImage(
                model = item.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
            )
            if (badge) {
                Row(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 6.dp, end = 4.dp)
                        .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                        .padding(start = 3.dp, end = 4.dp, top = 1.dp, bottom = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(PlaylistIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    playlistLength(item.videoCount)?.let {
                        Text(it, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.padding(start = 3.dp))
                    }
                }
            }
        }
    }
}

/** "24 videos", "1,250 videos", "100+ videos" (NewPipe's -2: more than 100); null when the list doesn't say. */
internal fun playlistLength(count: Long): String? = when {
    count == 1L -> "1 video"
    count >= 0 -> "%,d videos".format(count)
    count == MORE_THAN_100 -> "100+ videos"
    else -> null
}

/** NewPipe's count for a list of more than 100 (ListExtractor.MORE_THAN_100_ITEMS). */
private const val MORE_THAN_100 = -2L

/** What a result is ("Channel", "Playlist"), with its icon in front, under its name. */
@Composable
internal fun Kind(icon: ImageVector, text: String) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

/** Material's "playlist play": lines of a list, and a play triangle (the core icon set doesn't have it). */
internal val PlaylistIcon: ImageVector by lazy {
    materialIcon(name = "Filled.PlaylistPlay") {
        addPath(addPathNodes("M19 9H2v2h17V9zm0-4H2v2h17V5zM2 15h13v-2H2v2zm15-2v6l5-3-5-3z"), fill = SolidColor(Color.Black))
    }
}
