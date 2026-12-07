package com.antenna.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.antenna.R
import coil3.compose.AsyncImage
import com.antenna.data.formatWatchTime

// The Analytics tab's look, from the design handoff of December 2026: cards with a hairline
// edge on the page, a chart type for each kind of number, one blue for the data, and Space
// Grotesk, with figures all one width, for the numbers. The handoff gives the dark colours;
// the light ones are made to match them.

/** The Analytics tab's colours: [DarkAnalytics] is the handoff's, [LightAnalytics] its light-mode match. */
@Immutable
internal class AnalyticsColors(
    /**
     * Cards, see-through glass over the page's colour fields, and the tiles inside them
     * ([raised]). The cards' rim is lighter along the top ([cardRimTop]), and a soft
     * [cardShadow] lifts them off the page.
     */
    val surface: Color,
    val raised: Color,
    val cardRimTop: Color,
    val cardShadow: Color,
    /** Empty rings and the tracks of bars; card edges and gridlines; lines between rows; a chart's baseline. */
    val track: Color,
    val border: Color,
    val divider: Color,
    val axis: Color,
    /** Values and titles; row labels; sub-values and units; captions and axis labels. */
    val text: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val textFaint: Color,
    /** Text on [text]: a tooltip's. */
    val onText: Color,
    /** The data's colour, and text on it. */
    val accent: Color,
    val onAccent: Color,
    /** Videos barely started, and the finish rings. */
    val warn: Color,
    val link: Color,
    /** Five colours for categories, always in this order; a sixth and more fold into [other]. */
    val categorical: List<Color>,
    val other: Color,
    /** How new: from the newest (lightest) to the oldest. */
    val ordinal: List<Color>,
    /** The heatmap: none, then less to more. */
    val heat: List<Color>,
    /** Videos watched over half, and under half. */
    val overHalf: Color,
    val underHalf: Color,
    /** Top channels' tiles after the first, the tile of all the others, and the text on them. */
    val tiles: List<Color>,
    val tileOther: Color,
    val onTile: Color,
    val onTileMuted: Color,
    /** Watch time from channels you don't subscribe to. */
    val notSubscribed: Color,
    /** The Subscribe button, and its text. */
    val button: Color,
    val onButton: Color,
    /** A round button over the cards (a row's arrows): solid, unlike the glass under it. */
    val control: Color,
)

private fun colors(vararg argb: Long) = argb.map { Color(it) }

internal val DarkAnalytics = AnalyticsColors(
    surface = Color.White.copy(alpha = 0.06f),
    raised = Color.White.copy(alpha = 0.07f),
    cardRimTop = Color.White.copy(alpha = 0.25f),
    cardShadow = Color.Black.copy(alpha = 0.28f),
    track = Color.White.copy(alpha = 0.14f),
    border = Color.White.copy(alpha = 0.13f),
    divider = Color.White.copy(alpha = 0.08f),
    axis = Color.White.copy(alpha = 0.22f),
    text = Color(0xFFEEF0F4),
    textSecondary = Color(0xFFC9CED8),
    // Lighter than on a solid card: the colour fields under the glass are brighter than it was.
    textMuted = Color(0xFFC0C6D0),
    textFaint = Color(0xFFAAB1BE),
    onText = Color(0xFF17191F),
    accent = Color(0xFF5AA2F5),
    onAccent = Color(0xFF0B1220),
    warn = Color(0xFFF08A4B),
    link = Color(0xFF8AB8F5),
    categorical = colors(0xFF338CED, 0xFFE76624, 0xFF00A888, 0xFFD28E05, 0xFFE24D8B),
    other = Color(0xFF5B6170),
    ordinal = colors(0xFF84B9F3, 0xFF519CED, 0xFF257DE0, 0xFF1B64BE, 0xFF1757AC),
    heat = listOf(Color.White.copy(alpha = 0.06f)) + colors(0xFF1B3A66, 0xFF1F5FAE, 0xFF3B8AE8, 0xFF9CC6F6),
    overHalf = Color(0xFF2F5F9E),
    underHalf = Color(0xFF5B6170),
    tiles = colors(0xFF2F5F9E, 0xFF2A5186, 0xFF26476F, 0xFF233F60),
    tileOther = Color.White.copy(alpha = 0.08f),
    onTile = Color(0xFFEEF0F4),
    onTileMuted = Color(0xFFDBE6F5),
    notSubscribed = Color(0xFF4A505E),
    button = Color(0xFFEEF0F4),
    onButton = Color(0xFF0E0F13),
    control = Color(0xFF2A2E38),
)

/**
 * The same in light mode: white glass with a hairline edge over the pale colour fields, a
 * deeper blue (white text on it reads at 5:1), and the heatmap darkening towards more.
 */
internal val LightAnalytics = AnalyticsColors(
    surface = Color.White.copy(alpha = 0.6f),
    raised = Color(0xFF1D2433).copy(alpha = 0.05f),
    cardRimTop = Color.White.copy(alpha = 0.9f),
    cardShadow = Color.Black.copy(alpha = 0.08f),
    track = Color.Black.copy(alpha = 0.08f),
    border = Color.Black.copy(alpha = 0.07f),
    divider = Color.Black.copy(alpha = 0.06f),
    axis = Color.Black.copy(alpha = 0.18f),
    text = Color(0xFF14161B),
    textSecondary = Color(0xFF353A44),
    textMuted = Color(0xFF555B67),
    textFaint = Color(0xFF626875),
    onText = Color(0xFFF5F6F8),
    accent = Color(0xFF1F6BD6),
    onAccent = Color(0xFFFFFFFF),
    warn = Color(0xFFD9652A),
    link = Color(0xFF1F6BD6),
    categorical = colors(0xFF338CED, 0xFFE76624, 0xFF00A888, 0xFFD28E05, 0xFFE24D8B),
    other = Color(0xFF9AA0AB),
    ordinal = colors(0xFF84B9F3, 0xFF519CED, 0xFF257DE0, 0xFF1B64BE, 0xFF1757AC),
    heat = listOf(Color.Black.copy(alpha = 0.05f)) + colors(0xFFCFE0F7, 0xFF8DB8EE, 0xFF4A8DE0, 0xFF1F5FAE),
    overHalf = Color(0xFF9DC0EE),
    underHalf = Color(0xFFB4BAC4),
    tiles = colors(0xFFCFE0F7, 0xFFD9E6F8, 0xFFE2ECF9, 0xFFEAF1FA),
    tileOther = Color.Black.copy(alpha = 0.05f),
    onTile = Color(0xFF14161B),
    onTileMuted = Color(0xFF3D4656),
    notSubscribed = Color(0xFFB8BDC7),
    button = Color(0xFF14161B),
    onButton = Color(0xFFFFFFFF),
    control = Color(0xFFFFFFFF),
)

internal val LocalAnalytics = staticCompositionLocalOf { DarkAnalytics }

@Composable
internal fun analyticsColors(): AnalyticsColors = if (isSystemInDarkTheme()) DarkAnalytics else LightAnalytics

/**
 * Space Grotesk, one variable font. Each weight sets the font's weight axis itself: without
 * that, Android draws the font's default, its lightest.
 */
internal val SpaceGrotesk = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.space_grotesk, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
)

/** A number: Space Grotesk, its figures all one width, so numbers line up and don't jiggle as they change. */
internal fun numberStyle(size: TextUnit, weight: FontWeight = FontWeight.SemiBold, tracking: TextUnit = 0.em) = TextStyle(
    fontFamily = SpaceGrotesk,
    fontWeight = weight,
    fontSize = size,
    fontFeatureSettings = "tnum",
    letterSpacing = tracking,
    lineHeight = size * 1.15f,
)

/** The tab's text in the app's own font: card titles, rows, captions, and a chart's labels. */
internal object AnalyticsText {
    val title = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
    val body = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val small = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
    val axis = TextStyle(fontSize = 11.sp, lineHeight = 14.sp)

    /** "Analytics", beside the logo in the bar at the top. */
    val pageTitle = TextStyle(fontFamily = SpaceGrotesk, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, letterSpacing = (-0.01).em)
}

/** A card: [hero]es (the first of a part) are rounder and roomier. Less room around it on a phone. */
@Composable
internal fun AnalyticsCard(
    modifier: Modifier = Modifier,
    hero: Boolean = false,
    padding: PaddingValues? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalAnalytics.current
    val shape = RoundedCornerShape(if (hero) 28.dp else 24.dp)
    val room = when {
        !isWideWindow() -> 20.dp
        hero -> 28.dp
        else -> 24.dp
    }
    Column(
        modifier
            .glassShadow(shape, c.cardShadow, blur = 28.dp, offsetY = 12.dp)
            .clip(shape)
            .background(c.surface)
            .cardRim(shape, c)
            .padding(padding ?: PaddingValues(room)),
        content = content,
    )
}

/** Glass's rim on a card, or on the controls at the top: a hairline, lighter along the top. */
internal fun Modifier.cardRim(shape: Shape, c: AnalyticsColors): Modifier =
    border(1.dp, Brush.verticalGradient(0f to c.cardRimTop, 0.35f to c.border, 1f to c.border), shape)

/**
 * A few [options] in a glass pill, the one [selected] filled with the data's blue: the
 * Analytics tab's Habits · Content · Discovery, and the Subscriptions tab's Videos · Shorts.
 * Each is as wide as its name ([label]), or with [fill] they share the pill's width (a phone's).
 */
@Composable
internal fun <T> PillTabs(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
) {
    val c = LocalAnalytics.current
    Row(
        modifier
            .clip(CircleShape)
            .background(c.surface)
            .cardRim(CircleShape, c)
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            val on = option == selected
            Box(
                (if (fill) Modifier.weight(1f) else Modifier)
                    .clip(CircleShape)
                    .background(if (on) c.accent else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(option) })
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = AnalyticsText.body.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium),
                    color = if (on) c.onAccent else c.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A card's title, a line under it saying what it shows, and [trailing] on the right (a link, say). */
@Composable
internal fun CardHeader(title: String, caption: String?, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    val c = LocalAnalytics.current
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(title, style = AnalyticsText.title, color = c.text, modifier = Modifier.semantics { heading() })
            if (caption != null) Text(caption, style = AnalyticsText.small, color = c.textFaint, modifier = Modifier.padding(top = 4.dp))
        }
        trailing?.invoke()
    }
}

/** A tile inside a card, a step lighter (in dark mode) than the card. */
@Composable
internal fun InnerTile(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(LocalAnalytics.current.raised).padding(padding), content = content)
}

/** A series' colour, in a legend. */
@Composable
internal fun Swatch(color: Color, modifier: Modifier = Modifier, size: Dp = 10.dp) =
    Box(modifier.size(size).clip(RoundedCornerShape(3.dp)).background(color))

/** "See all 86", "Manage": a link in a card, with room enough to tap. */
@Composable
internal fun CardLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = AnalyticsText.body.copy(fontWeight = FontWeight.Medium), color = LocalAnalytics.current.link)
    }
}

/** What a card says instead of a chart when there's nothing to show. */
@Composable
internal fun EmptyLine(text: String, modifier: Modifier = Modifier) =
    Text(text, style = AnalyticsText.body, color = LocalAnalytics.current.textMuted, modifier = modifier)

/** The › at the end of a row that narrows the tab to its videos. */
@Composable
internal fun Chevron() = Icon(
    Icons.AutoMirrored.Filled.KeyboardArrowRight,
    contentDescription = null,
    tint = LocalAnalytics.current.textFaint,
    modifier = Modifier.padding(start = 4.dp).size(18.dp),
)

/**
 * A row of a list in a card: a [swatch] maybe, its name, a [meta] detail, its [value] (figures
 * all one width, so they line up down the card; [metaWidth] and [valueWidth] make columns of
 * them), and a › when tapping it narrows the tab ([onClick]). A hairline above it, but for the
 * first or when not [divided]. Faded when [dimmed] (beside what's picked).
 */
@Composable
internal fun ListRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    swatch: Color? = null,
    meta: String? = null,
    first: Boolean = false,
    divided: Boolean = true,
    metaWidth: Dp? = null,
    valueWidth: Dp? = null,
    dimmed: Boolean = false,
    clickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = LocalAnalytics.current
    val alpha = if (dimmed) 0.4f else 1f
    Column(modifier.fillMaxWidth()) {
        if (divided && !first) Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .then(if (onClick != null) Modifier.clickable(onClickLabel = clickLabel, onClick = onClick) else Modifier)
                .heightIn(min = if (onClick != null) 44.dp else 36.dp)
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (swatch != null) Swatch(swatch.copy(alpha = swatch.alpha * alpha))
            Text(
                label,
                style = AnalyticsText.body,
                color = c.textSecondary.copy(alpha = alpha),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (meta != null) {
                Text(
                    meta,
                    style = numberStyle(13.sp, FontWeight.Medium),
                    color = c.textMuted.copy(alpha = alpha),
                    maxLines = 1,
                    textAlign = TextAlign.End,
                    modifier = if (metaWidth != null) Modifier.width(metaWidth) else Modifier,
                )
            }
            Text(
                value,
                style = numberStyle(14.sp),
                color = c.text.copy(alpha = alpha),
                maxLines = 1,
                textAlign = TextAlign.End,
                modifier = if (valueWidth != null) Modifier.width(valueWidth) else Modifier,
            )
            if (onClick != null) Chevron()
        }
    }
}

/** A button the width of its tile: Subscribe (filled), or Unsubscribe (outlined). */
@Composable
internal fun PillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, outlined: Boolean = false) {
    val c = LocalAnalytics.current
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .then(if (outlined) Modifier.border(1.dp, c.axis, CircleShape) else Modifier.background(c.button))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = AnalyticsText.small.copy(fontWeight = FontWeight.SemiBold),
            color = if (outlined) c.text else c.onButton,
        )
    }
}

/** An amount as its numbers and units: "52 h 6 min" → ("52", "h"), ("6", "min"); "3 min 40 s" too. */
internal fun unitParts(text: String): List<Pair<String, String>> {
    val parts = ArrayList<Pair<String, String>>()
    var number = ""
    text.split(' ').forEach { t ->
        if (t in UNITS) {
            parts += number to t
            number = ""
        } else {
            number = if (number.isEmpty()) t else "$number $t"
        }
    }
    if (number.isNotEmpty()) parts += number to ""
    return parts
}

private val UNITS = setOf("h", "min", "s")

/** Watch time as its numbers and units, as [formatWatchTime] writes it. */
internal fun durationParts(ms: Long): List<Pair<String, String>> = unitParts(formatWatchTime(ms))

/**
 * An amount big ([text], as [formatWatchTime] writes it): the numbers at [size], their units at
 * [unitSize] in a quieter grey after a thin space, and [suffix] ("saved") after it, like a unit.
 */
@Composable
internal fun UnitText(
    text: String,
    size: TextUnit,
    unitSize: TextUnit,
    modifier: Modifier = Modifier,
    tracking: TextUnit = 0.em,
    suffix: String? = null,
) {
    val c = LocalAnalytics.current
    val unit = SpanStyle(fontSize = unitSize, color = c.textMuted, letterSpacing = 0.em)
    val styled = buildAnnotatedString {
        unitParts(text).forEachIndexed { i, (number, name) ->
            if (i > 0) withStyle(unit) { append("  ") }
            append(number)
            if (name.isNotEmpty()) withStyle(unit) { append("\u2009$name") }
        }
        if (suffix != null) withStyle(unit) { append(" $suffix") }
    }
    Text(styled, style = numberStyle(size, tracking = tracking), color = c.text, modifier = modifier)
}

/** Watch time big: see [UnitText]. */
@Composable
internal fun DurationText(ms: Long, size: TextUnit, unitSize: TextUnit, modifier: Modifier = Modifier, tracking: TextUnit = 0.em) =
    UnitText(formatWatchTime(ms), size, unitSize, modifier, tracking)

/** "6 h 26", "45 min", "2 h": watch time where there's little room (a chart's labels, a tile). */
internal fun compactTime(ms: Long): String {
    val full = formatWatchTime(ms)
    return if (" h " in full) full.removeSuffix(" min") else full
}

internal fun videoCount(n: Int) = "$n video${if (n == 1) "" else "s"}"

internal fun dayCount(n: Int) = "$n day${if (n == 1) "" else "s"}"

/** "42%": [part] of [whole], rounded; "0%" of nothing. */
internal fun percent(part: Long, whole: Long): String = if (whole <= 0) "0%" else "${(part * 100 + whole / 2) / whole}%"

/**
 * Two cards side by side on a wide screen, as tall as the taller, [weights] of the width each;
 * one over the other on a phone. Each gets the modifier to size it with.
 */
@Composable
internal fun CardPair(
    wide: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
    weights: Pair<Float, Float> = 1f to 1f,
) {
    if (wide) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(CardGap)) {
            first(Modifier.weight(weights.first).fillMaxHeight())
            second(Modifier.weight(weights.second).fillMaxHeight())
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    }
}

/** Between cards. */
internal val CardGap = 16.dp

/** A card with only a line in it: why there's nothing to show. */
@Composable
internal fun NoteCard(text: String, modifier: Modifier = Modifier) = AnalyticsCard(modifier.fillMaxWidth()) { EmptyLine(text) }

/** The colours of a channel's initials, while (or when) it has no picture: one for each channel, always the same. */
private val InitialsColors = colors(0xFF6AABF1, 0xFFF0A070, 0xFF4FD1B0, 0xFFE9B949, 0xFFF08BB5)
private val OnInitials = Color(0xFF0B1220)

/** "ST" for Secular Talk, "K" for Kai: what stands for a channel without its picture. */
internal fun initialsOf(name: String): String =
    name.split(' ', '-', '_').filter { w -> w.firstOrNull()?.isLetterOrDigit() == true }.take(2)
        .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }

/** A channel's round picture, over its initials in a colour of its own (shown until it loads, or if there's none). */
@Composable
internal fun ChannelBadge(name: String, key: String, avatarUrl: String?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(InitialsColors[Math.floorMod(key.hashCode(), InitialsColors.size)]),
        contentAlignment = Alignment.Center,
    ) {
        Text(initialsOf(name), style = numberStyle((size.value / 3).sp), color = OnInitials)
        if (avatarUrl != null) {
            AsyncImage(model = avatarUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
    }
}
