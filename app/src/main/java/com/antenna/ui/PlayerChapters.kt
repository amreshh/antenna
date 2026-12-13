package com.antenna.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.antenna.data.formatDuration
import com.antenna.player.Chapter

/**
 * A video's chapters, from the time pill in the controls ([anchor], where it is in the window):
 * above it (or below, where there's more room), lined up with its left edge, on the ⚙ menu's
 * dark glass. Each has its picture, name and start; the one playing ([current]) stands out, and
 * the list opens at it. Tapping one plays from its start ([onPick]) and closes the list, as
 * does tapping outside it, or Back.
 */
@Composable
internal fun ChaptersMenu(anchor: IntRect, chapters: List<Chapter>, current: Int, onPick: (Chapter) -> Unit, onDismiss: () -> Unit) {
    val host = LocalView.current.rootView
    val density = LocalDensity.current
    val gap = with(density) { 8.dp.roundToPx() }
    val width = with(density) { ChaptersMenuWidth.roundToPx() }.coerceAtMost(host.width - gap * 2)
    val place = with(density) {
        val height = (ChapterRowHeight * chapters.size + ChaptersHeaderHeight + 8.dp).roundToPx()
        menuPlace(anchor, IntSize(host.width, host.height), height, width, gap, alignLeft = true, area = host.menuArea())
    }
    MenuWindow(place, PlayerMenuShape, PlayerMenuBlur, onDismiss) { blurred ->
        Surface(
            shape = PlayerMenuShape,
            color = if (blurred) PlayerMenuGlass else PlayerMenuSolid,
            contentColor = PlayerMenuText,
            border = PlayerMenuRim,
            modifier = Modifier.width(with(density) { width.toDp() }).heightIn(max = with(density) { place.room.toDp() }),
        ) {
            Column(if (blurred) Modifier.background(PlayerMenuFrost) else Modifier) {
                Text(
                    "Chapters",
                    style = MaterialTheme.typography.labelLarge,
                    color = PlayerMenuText,
                    modifier = Modifier
                        .heightIn(min = ChaptersHeaderHeight)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .semantics { heading() },
                )
                // Opens at the one playing, with the one before it above.
                val list = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
                LazyColumn(state = list, contentPadding = PaddingValues(bottom = 8.dp)) {
                    itemsIndexed(chapters, key = { _, chapter -> chapter.startMs }) { i, chapter ->
                        ChapterRow(chapter, playing = i == current, onClick = { onPick(chapter) })
                    }
                }
            }
        }
    }
}

/** A chapter in the list: its picture, name and where it starts, on a lighter band while it's the one playing. */
@Composable
private fun ChapterRow(chapter: Chapter, playing: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = ChapterRowHeight)
            .background(if (playing) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .selectable(selected = playing, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 80.dp, height = 45.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.1f)),
        ) {
            chapter.thumbnailUrl?.let { url ->
                AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                chapter.title.ifBlank { "Chapter" },
                style = MaterialTheme.typography.bodyMedium,
                color = PlayerMenuText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                formatDuration(chapter.startMs / 1000).ifEmpty { "0:00" },
                style = MaterialTheme.typography.bodySmall,
                color = PlayerMenuDetail,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

private val ChaptersMenuWidth = 320.dp
private val ChaptersHeaderHeight = 44.dp
private val ChapterRowHeight = 57.dp
