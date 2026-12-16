package com.antenna.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

// The bars over every screen: along the top, glass that's clear until something scrolls under
// it, with the search box in the middle; along the bottom, the tabs in a glass dock floating
// over the screen. Both are smaller than the design's, as the app's always been compact.

/** How tall the bar at the top is, under the status bar. */
private val BarHeight = 56.dp

/**
 * The search box in the top bar: in the middle of the screen, at most [SearchMaxWidth] wide,
 * and between the bar's two sides instead when there isn't room for [SearchMinWidth] there.
 */
private val SearchMaxWidth = 440.dp
private val SearchMinWidth = 200.dp

/** Between the search box and the bar's two sides. */
private val SearchGap = 12.dp

/** How tall the search box is, at the default text size (it grows with larger text). */
private val SearchFieldHeight = 40.dp

/**
 * The bar along the top: [start] (the logo, or Back and a title) on the left, [actions] on the
 * right, and [search] in the middle. Clear while nothing is under it; frosted glass when a list
 * is scrolled under it ([covered]).
 */
@Composable
internal fun GlassTopBar(
    backdrop: Backdrop,
    covered: Boolean,
    start: @Composable RowScope.() -> Unit,
    search: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val glass = glassColors()
    val frost by animateFloatAsState(if (covered) 1f else 0f, label = "top bar glass")
    Box(Modifier.fillMaxWidth()) {
        if (frost > 0f) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = frost }
                    .frosted(backdrop, RectangleShape, glass.bar)
                    .drawWithContent {
                        drawContent()
                        val y = size.height - 0.5.dp.toPx()
                        drawLine(glass.rim, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    },
            )
        }
        Column {
            TopBarLayout(
                Modifier
                    .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .heightIn(min = BarHeight)
                    .padding(horizontal = 12.dp),
                start,
                search,
                actions,
            )
            // What the screen put under the bar (Analytics' parts and range), on the same glass.
            val row = LocalTopBarRow.current
            val under = row?.content
            if (under != null) {
                val density = LocalDensity.current
                Box(
                    Modifier
                        .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal))
                        .onSizeChanged { row.height = with(density) { it.height.toDp() } },
                ) { under() }
                DisposableEffect(row) { onDispose { row.height = 0.dp } }
            }
        }
    }
}

/**
 * The top bar's three parts, laid out with the search box in the middle of the bar (so it
 * stays in place from tab to tab, whatever is beside it), as wide as fits beside the wider of
 * the two sides. [start] gets the room the other two leave it, and cuts its title short.
 */
@Composable
private fun TopBarLayout(
    modifier: Modifier,
    start: @Composable RowScope.() -> Unit,
    search: (@Composable () -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
) {
    Layout(
        contents = listOf(
            { Row(verticalAlignment = Alignment.CenterVertically, content = start) },
            { search?.invoke() },
            { Row(verticalAlignment = Alignment.CenterVertically, content = actions) },
        ),
        modifier = modifier,
    ) { (startPart, searchPart, endPart), constraints ->
        val w = constraints.maxWidth
        val gap = SearchGap.roundToPx()
        val loose = Constraints(maxWidth = w, maxHeight = constraints.maxHeight)
        val end = endPart.firstOrNull()?.measure(loose)
        val endW = end?.width ?: 0
        val searchRoom = if (searchPart.isEmpty()) 0 else SearchMinWidth.roundToPx() + 2 * gap
        val begin = startPart.firstOrNull()?.measure(loose.copy(maxWidth = (w - endW - searchRoom).coerceAtLeast(0)))
        val startW = begin?.width ?: 0
        val widest = SearchMaxWidth.roundToPx()
        var searchW = minOf(widest, w - 2 * (maxOf(startW, endW) + gap))
        var searchX = (w - searchW) / 2
        if (searchW < SearchMinWidth.roundToPx()) {
            val room = w - startW - endW - 2 * gap
            searchW = minOf(widest, room).coerceAtLeast(0)
            searchX = startW + gap + (room - searchW) / 2
        }
        val box = searchPart.firstOrNull()?.measure(Constraints(minWidth = searchW, maxWidth = searchW, maxHeight = constraints.maxHeight))
        val h = maxOf(constraints.minHeight, begin?.height ?: 0, box?.height ?: 0, end?.height ?: 0)
        layout(w, h) {
            begin?.placeRelative(0, (h - begin.height) / 2)
            box?.placeRelative(searchX, (h - box.height) / 2)
            end?.placeRelative(w - endW, (h - end.height) / 2)
        }
    }
}

/**
 * Shown only when it fits whole, on one line; otherwise left out rather than cut short or broken
 * into a letter or two a line. For a title beside the search box: a phone has no room for one.
 */
internal fun Modifier.wholeOrNothing(): Modifier = layout { measurable, constraints ->
    val whole = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
    if (whole.width > constraints.maxWidth) layout(0, 0) {} else layout(whole.width, whole.height) { whole.placeRelative(0, 0) }
}

/** A round glass button on the top bar: [icon] in a faint circle with a rim, 40 dp across (48 to touch). */
@Composable
internal fun GlassIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val glass = glassColors()
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .size(40.dp)
            .glassSurface(CircleShape, glass)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(20.dp))
    }
}

/** A glass pill with words in it, for an action on the top bar (Import, in Manage subscriptions). */
@Composable
internal fun GlassTextButton(text: String, onClick: () -> Unit) {
    val glass = glassColors()
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .heightIn(min = 40.dp)
            .glassSurface(CircleShape, glass)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** Where the search box is, in the window: the suggestions line up under it. */
@Stable
internal class SearchAnchor {
    var bounds by mutableStateOf(Rect.Zero)

    /** A spot beside the search box that shows nothing, for the focus to go when it lets go ([leave]). */
    internal val parking = FocusRequester()

    /**
     * Takes the focus from the search box, and with it the keyboard and the suggestions. Not by
     * clearing the focus: after a key (Enter, say), Android hands a cleared focus straight to
     * the first thing on the screen that takes it, which is the search box again.
     */
    fun leave() {
        parking.requestFocus()
    }
}

/**
 * The search box, in the middle of the top bar: a glass pill with a magnifier, and ✕ inside it
 * to clear what's typed. Tapping it starts typing; Enter (or the keyboard's Search) searches,
 * and [onSearch] shows the results. While it has the focus, Back takes it away (after the
 * keyboard has gone), and the suggestions with it.
 */
@Composable
internal fun SearchField(vm: SearchViewModel, anchor: SearchAnchor, onSearch: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focusRequester = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme
    val glass = glassColors()
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)

    fun search() {
        if (vm.query.text.isBlank()) return
        vm.search()
        anchor.leave()
        onSearch()
    }
    BackHandler(enabled = state.editing) { anchor.leave() }
    // Gone (another screen) while it had the focus: no suggestions left behind.
    DisposableEffect(vm) { onDispose { vm.onEditingChange(false) } }

    // The focus goes beside the box when it lets go of it (SearchAnchor.leave).
    Box {
        Box(Modifier.focusRequester(anchor.parking).focusTarget())
        BasicTextField(
            state = vm.query,
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { anchor.bounds = Rect(it.positionInRoot(), it.size.toSize()) }
                .semantics { contentDescription = "Search" }
                .focusRequester(focusRequester)
                .onFocusChanged { vm.onEditingChange(it.isFocused) }
                // A hardware keyboard's Enter: search when it's let go. Searching when it's
                // pressed moved the focus on, to a button that then got the key's release as a
                // click.
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.Enter && event.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyUp) search()
                    true
                },
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = textStyle,
            cursorBrush = SolidColor(colors.primary),
            // No autocorrect: searches are often names, which it turns into other words ("rick
            // astley" into "rick Ashley"). YouTube's suggestions under the box help with typos.
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
            onKeyboardAction = { search() },
            decorator = { field ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = SearchFieldHeight)
                        .glassSurface(CircleShape, glass)
                        .padding(start = 14.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Search, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    Box(Modifier.weight(1f).padding(start = 10.dp, top = 8.dp, bottom = 8.dp)) {
                        if (vm.query.text.isEmpty()) {
                            Text("Search YouTube", style = textStyle, color = colors.onSurfaceVariant, maxLines = 1)
                        }
                        field()
                    }
                    if (vm.query.text.isNotEmpty()) {
                        // As tall as the box, so it doesn't make it grow when it appears.
                        IconButton(
                            onClick = {
                                vm.query.clearText()
                                focusRequester.requestFocus()
                            },
                            modifier = Modifier.size(SearchFieldHeight),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(20.dp))
                        }
                    } else {
                        Spacer(Modifier.width(12.dp))
                    }
                }
            },
        )
    }
}

/**
 * YouTube's suggestions for what's being typed, in a glass panel just under the top bar
 * ([barBottom]), lined up with the search box and as wide: tapping one searches for it
 * ([onPick]). What's under them is dimmed, and a tap there closes them, as Back does.
 */
@Composable
internal fun SearchSuggestions(vm: SearchViewModel, anchor: SearchAnchor, backdrop: Backdrop, barBottom: Dp, onPick: (String) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val glass = glassColors()
    val density = LocalDensity.current
    val box = anchor.bounds
    val show = state.editing && vm.query.text.isNotBlank() && state.suggestions.isNotEmpty() && box.width > 0f
    // The last ones shown, kept while they fade out.
    val last = remember { arrayOf(emptyList<String>()) }
    if (show) last[0] = state.suggestions
    val shown = last[0]
    AnimatedVisibility(show, enter = fadeIn(tween(120)), exit = fadeOut(tween(120))) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = barBottom)
                    .background(glass.scrim)
                    .pointerInput(anchor) { detectTapGestures { anchor.leave() } },
            )
            val shape = RoundedCornerShape(20.dp)
            BoxWithConstraints(Modifier.fillMaxSize().imePadding().padding(top = barBottom + 4.dp, bottom = 12.dp)) {
                Column(
                    Modifier
                        .offset { IntOffset(box.left.roundToInt(), 0) }
                        .width(with(density) { box.width.toDp() })
                        .heightIn(max = maxHeight)
                        .glassShadow(shape, glass.shadow, blur = 30.dp, offsetY = 12.dp)
                        .frosted(backdrop, shape, glass.bar)
                        .glassRim(shape, glass)
                        .clip(shape)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                ) {
                    shown.forEach { text -> Suggestion(text, onClick = { onPick(text) }) }
                }
            }
        }
    }
}

@Composable
private fun Suggestion(text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The dock's tabs: at most this wide (on a phone they share its width), and this tall. */
private val DockTabWidth = 84.dp
private val DockTabHeight = 52.dp
private val DockTabCorner = 18.dp

/** Between the dock's edge and its tabs. */
private val DockPadding = 5.dp

/** Under the dock, and on a phone beside it. */
private val DockMargin = 12.dp

/** How far the dock reaches up from Android's navigation bar: the toasts keep above it. */
internal val DockReach = DockMargin + DockTabHeight + DockPadding * 2

/**
 * The tabs along the bottom, as a glass dock floating in the middle (the screen scrolls on under
 * it and beside it), with the mini player's place above it, like YouTube's. [selected] is the
 * tab that's showing: none on search's results.
 */
@Composable
internal fun TabsDock(backdrop: Backdrop, selected: Tab?, onSelect: (Tab) -> Unit) {
    val glass = glassColors()
    Column(Modifier.fillMaxWidth()) {
        MiniPlayerSlot()
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(start = DockMargin, end = DockMargin, top = 8.dp, bottom = DockMargin),
            contentAlignment = Alignment.Center,
        ) {
            val tabWidth = minOf((maxWidth - DockPadding * 2) / Tab.entries.size, DockTabWidth)
            val shape = RoundedCornerShape(DockTabCorner + DockPadding)
            Row(
                Modifier
                    .glassShadow(shape, glass.shadow, blur = 34.dp, offsetY = 14.dp)
                    .frosted(backdrop, shape, glass.bar)
                    .glassRim(shape, glass)
                    .padding(DockPadding)
                    .selectableGroup(),
            ) {
                Tab.entries.forEach { t -> DockTab(t, selected = t == selected, onClick = { onSelect(t) }, modifier = Modifier.width(tabWidth)) }
            }
        }
    }
}

/** One tab: its icon over its name, on a pill of the theme's colour when it's picked, growing from the middle. */
@Composable
private fun DockTab(tab: Tab, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val fill by animateFloatAsState(if (selected) 1f else 0f, label = "tab indicator")
    val pill = colors.primary.copy(alpha = if (isSystemInDarkTheme()) 0.22f else 0.14f)
    Column(
        modifier
            .height(DockTabHeight)
            .clip(RoundedCornerShape(DockTabCorner))
            .drawBehind {
                val w = size.width * fill
                if (w > 0f) {
                    drawRoundRect(pill, Offset((size.width - w) / 2, 0f), Size(w, size.height), CornerRadius(DockTabCorner.toPx()))
                }
            }
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            tab.icon(),
            contentDescription = null,
            tint = if (selected) colors.primary else colors.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        // Five tabs on a phone: a long name ("Subscriptions") shrinks a little to fit rather
        // than being cut off.
        Text(
            tab.label,
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium.copy(
                lineHeight = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            maxLines = 1,
            softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = 0.5.sp),
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}
