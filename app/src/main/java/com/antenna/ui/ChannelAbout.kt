package com.antenna.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.materialIcon
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * How many people subscribe to a channel, the way YouTube's channel pages show it: a people
 * icon and the number ("👥 285K"), which TalkBack reads as "285K subscribers". Nothing when
 * the channel hides it ([count] below 0).
 */
@Composable
internal fun SubscriberCount(count: Long, modifier: Modifier = Modifier) {
    if (count < 0) return
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val label = formatCount(count, "subscriber")
    Row(
        modifier.clearAndSetSemantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(PeopleIcon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(compactCount(count), style = MaterialTheme.typography.bodyMedium, color = color, maxLines = 1)
    }
}

/**
 * A channel's [description] (or a playlist's) on one line, the way YouTube's channel pages show
 * it: its line breaks as spaces, and when it doesn't all fit, as much as does, cut after a word,
 * then "…more", which shows all of it under the channel's name ([title]; [DescriptionDialog]).
 * Nothing when the channel has none.
 */
@Composable
internal fun ChannelDescription(title: String, description: String, modifier: Modifier = Modifier) {
    val line = remember(description) { oneLine(description) }
    if (line.isEmpty()) return
    var open by rememberSaveable(description) { mutableStateOf(false) }
    val style = MaterialTheme.typography.bodyMedium
    val more = SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val cut = remember(line, width, style, more) {
            if (width == Constraints.Infinity) null else cutToFit(line, width, style, more, measurer)
        }
        Text(
            cut ?: AnnotatedString(line),
            style = style,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            // Cut to fit already: never wrapped, so "…more" can't go onto a line that isn't shown.
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = if (cut == null) Modifier
            else Modifier.clip(RoundedCornerShape(4.dp)).clickable(onClickLabel = "Show the whole description") { open = true },
        )
    }
    if (open) DescriptionDialog(title, description, onDismiss = { open = false })
}

/** The "…more" at the end of a description cut to one line. */
private const val MORE = "…more"

/**
 * [line] as it fits on one line [width] px wide in [style], with " …more" ([more]'s style) at
 * its end: cut after the last word that fits beside that. Null when all of [line] fits.
 */
private fun cutToFit(line: String, width: Int, style: TextStyle, more: SpanStyle, measurer: TextMeasurer): AnnotatedString? {
    val whole = measurer.measure(line, style, maxLines = 1, constraints = Constraints(maxWidth = width))
    if (!whole.hasVisualOverflow) return null
    val suffix = buildAnnotatedString {
        append(" ")
        withStyle(more) { append(MORE) }
    }
    val room = width - measurer.measure(suffix, style, softWrap = false, maxLines = 1).size.width
    // One line of the text that wide breaks after a word, as text wraps.
    val fits = measurer.measure(line, style, maxLines = 1, constraints = Constraints(maxWidth = room.coerceAtLeast(0)))
    val end = fits.getLineEnd(0, visibleEnd = true)
    return buildAnnotatedString {
        append(line.substring(0, end).trimEnd())
        append(suffix)
    }
}

/**
 * All of a channel's description, under its name ([title]): with its line breaks, as text to
 * select and copy (an email address for business enquiries, say). Its web addresses are text
 * too, not links. It scrolls when it's long.
 */
@Composable
private fun DescriptionDialog(title: String, description: String, onDismiss: () -> Unit) {
    FrostedDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            SelectionContainer(Modifier.verticalScroll(rememberScrollState())) {
                Text(description.trim(), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** [description] on one line: each line break, or run of spaces, as one space. */
internal fun oneLine(description: String): String = description.trim().replace(SPACES, " ")

private val SPACES = Regex("""\s+""")

/** Material's "people outline" (two people): subscribers, as on YouTube's channel pages (the core icon set doesn't have it). */
private val PeopleIcon: ImageVector by lazy {
    materialIcon(name = "Outlined.PeopleOutline") {
        addPath(
            addPathNodes(
                "M16.5 13c-1.2 0-3.07.34-4.5 1-1.43-.67-3.3-1-4.5-1C5.33 13 1 14.08 1 16.25V19h22v-2.75c0-2.17-4.33-3.25-6.5-3.25z" +
                    "m-4 4.5h-10v-1.25c0-.54 2.56-1.75 5-1.75s5 1.21 5 1.75v1.25zm9 0H14v-1.25c0-.46-.2-.86-.52-1.22" +
                    ".88-.3 1.96-.53 3.02-.53 2.44 0 5 1.21 5 1.75v1.25zM7.5 12c1.93 0 3.5-1.57 3.5-3.5S9.43 5 7.5 5" +
                    " 4 6.57 4 8.5 5.57 12 7.5 12zm0-5.5c1.1 0 2 .9 2 2s-.9 2-2 2-2-.9-2-2 .9-2 2-2zm9 5.5c1.93 0" +
                    " 3.5-1.57 3.5-3.5S18.43 5 16.5 5 13 6.57 13 8.5s1.57 3.5 3.5 3.5zm0-5.5c1.1 0 2 .9 2 2s-.9 2-2 2" +
                    "-2-.9-2-2 .9-2 2-2z",
            ),
            fill = SolidColor(Color.Black),
        )
    }
}
