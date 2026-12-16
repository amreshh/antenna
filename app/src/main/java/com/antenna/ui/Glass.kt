package com.antenna.ui

import android.graphics.BlurMaskFilter
import android.graphics.ColorMatrixColorFilter
import android.graphics.Shader
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsEndWidth
import androidx.compose.foundation.layout.windowInsetsStartWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.exp
import kotlin.math.roundToInt

// The app's frosted glass, from the design handoff of December 2026: soft fields of colour
// behind each screen, which scrolls under a glass bar at the top and a glass dock floating at
// the bottom. The bars blur what's under them. Cards on the page (Analytics) are see-through
// without a blur: over the soft fields a blur would hardly show, and they scroll.

/** The glass's colours, in dark mode ([DarkGlass]) and light ([LightGlass]). */
@Immutable
internal class GlassColors(
    /** Behind everything, under the colour fields; and how strongly the fields show on it. */
    val page: Color,
    val fieldStrength: Float,
    /** Over the blur in the bars, the dock and the suggestions. */
    val bar: Color,
    /** The search box and the round buttons on the bar: a faint fill. */
    val control: Color,
    /** Glass's rim: a hairline, lighter along the top edge ([rimTop]), where the light catches it. */
    val rim: Color,
    val rimTop: Color,
    /** Under the dock and the suggestions. */
    val shadow: Color,
    /** Over the screen under the suggestions. */
    val scrim: Color,
)

internal val DarkGlass = GlassColors(
    page = Color(0xFF0A0B10),
    fieldStrength = 1f,
    bar = Color(0xFF10121A).copy(alpha = 0.55f),
    control = Color.White.copy(alpha = 0.07f),
    rim = Color.White.copy(alpha = 0.14f),
    rimTop = Color.White.copy(alpha = 0.26f),
    shadow = Color.Black.copy(alpha = 0.45f),
    scrim = Color.Black.copy(alpha = 0.32f),
)

/** The same on a light page: pale fields, and white glass with a grey rim. */
internal val LightGlass = GlassColors(
    page = Color(0xFFF6F7FA),
    fieldStrength = 0.42f,
    bar = Color.White.copy(alpha = 0.62f),
    control = Color.White.copy(alpha = 0.6f),
    rim = Color.Black.copy(alpha = 0.08f),
    rimTop = Color.Black.copy(alpha = 0.05f),
    shadow = Color.Black.copy(alpha = 0.12f),
    scrim = Color.Black.copy(alpha = 0.12f),
)

@Composable
internal fun glassColors(): GlassColors = if (isSystemInDarkTheme()) DarkGlass else LightGlass

/** Glass's rim: a hairline around [shape], lighter along the top. */
internal fun Modifier.glassRim(shape: Shape, glass: GlassColors): Modifier =
    border(1.dp, Brush.verticalGradient(0f to glass.rimTop, 0.35f to glass.rim, 1f to glass.rim), shape)

/**
 * See-through glass in [shape] on the page: a faint fill inside glass's rim, not frosted (over
 * the soft colour fields a blur would hardly show). The top bar's buttons and search box, and
 * the player's buttons and boxes.
 */
internal fun Modifier.glassSurface(shape: Shape, glass: GlassColors): Modifier =
    clip(shape).background(glass.control).glassRim(shape, glass)

/**
 * The screen under the glass: what's drawn in [backdropSource] is kept in [layer] as well, for
 * the glass over it to draw again, blurred ([frosted]).
 */
@Stable
internal class Backdrop(internal val layer: GraphicsLayer) {
    /** Where the screen is, in the window. */
    internal var bounds by mutableStateOf(Rect.Zero)
}

@Composable
internal fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

/**
 * Keeps what's drawn here in [backdrop] too, for the glass over it. No glass in here that blurs
 * it: that glass would draw itself.
 */
internal fun Modifier.backdropSource(backdrop: Backdrop): Modifier = this
    .onGloballyPositioned { backdrop.bounds = it.rectInRoot() }
    .drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }

private fun LayoutCoordinates.rectInRoot() = Rect(positionInRoot(), size.toSize())

/** How far the glass blurs: Android's blur radius (the blur's spread is about 0.6 of it). */
private val GlassBlur = 40.dp

/**
 * Frosted glass in [shape]: the screen in [backdrop] under it, blurred and a little more
 * colourful, under [tint]. Moving things under it (a list scrolling) show in the blur as they move: the blur draws the
 * screen's own layer, which Android draws afresh in each place it's drawn.
 */
internal fun Modifier.frosted(backdrop: Backdrop, shape: Shape, tint: Color): Modifier =
    this then FrostedElement(backdrop, shape, tint)

private data class FrostedElement(val backdrop: Backdrop, val shape: Shape, val tint: Color) : ModifierNodeElement<FrostedNode>() {
    override fun create() = FrostedNode(backdrop, shape, tint)

    override fun update(node: FrostedNode) {
        node.backdrop = backdrop
        node.shape = shape
        node.tint = tint
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "frosted"
    }
}

private class FrostedNode(var backdrop: Backdrop, var shape: Shape, var tint: Color) :
    Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    /** The blurred screen, as much of it as is under the glass (and around it, for the blur to bring in). */
    private var layer: GraphicsLayer? = null
    /** Where the glass is, in the window. */
    private var here = Rect.Zero
    private var effect: RenderEffect? = null
    private var effectRadius = 0f

    override fun onAttach() {
        layer = requireGraphicsContext().createGraphicsLayer()
    }

    override fun onDetach() {
        layer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        layer = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val rect = coordinates.rectInRoot()
        if (rect != here) {
            here = rect
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val layer = layer
        val screen = backdrop.bounds
        val radius = GlassBlur.toPx()
        // With some of what's around it, for the blur to bring in from the edges.
        val area = here.inflate(radius).intersect(screen)
        val outline = shape.createOutline(size, layoutDirection, this)
        if (layer != null && area.width >= 1f && area.height >= 1f) {
            if (effect == null || effectRadius != radius) {
                effect = blurEffect(radius)
                effectRadius = radius
            }
            layer.renderEffect = effect
            layer.topLeft = IntOffset((area.left - here.left).roundToInt(), (area.top - here.top).roundToInt())
            layer.record(IntSize(area.width.roundToInt(), area.height.roundToInt())) {
                translate(screen.left - area.left, screen.top - area.top) { drawLayer(backdrop.layer) }
            }
            clipOutline(outline) { drawLayer(layer) }
        }
        drawOutline(outline, tint)
        drawContent()
    }
}

private fun blurEffect(radius: Float): RenderEffect {
    // Blurring greys colours a little; the design gives them back 60% more saturation.
    val saturate = android.graphics.ColorMatrix().apply { setSaturation(1.6f) }
    return android.graphics.RenderEffect.createColorFilterEffect(
        ColorMatrixColorFilter(saturate),
        android.graphics.RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP),
    ).asComposeRenderEffect()
}

private inline fun DrawScope.clipOutline(outline: Outline, block: DrawScope.() -> Unit) {
    when (outline) {
        is Outline.Rectangle -> clipRect(outline.rect.left, outline.rect.top, outline.rect.right, outline.rect.bottom, block = block)
        else -> clipPath(Path().apply { addOutline(outline) }, block = block)
    }
}

/**
 * A soft shadow under glass, [offsetY] down: only outside it, so it doesn't darken the glass
 * from below.
 */
internal fun Modifier.glassShadow(shape: Shape, color: Color, blur: Dp, offsetY: Dp): Modifier {
    if (color.alpha == 0f) return this
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val glass = Path().apply { addOutline(outline) }
        val shadow = Path().apply {
            addOutline(outline)
            translate(Offset(0f, offsetY.toPx()))
        }.asAndroidPath()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb()
            maskFilter = BlurMaskFilter(blur.toPx(), BlurMaskFilter.Blur.NORMAL)
        }
        onDrawBehind {
            clipPath(glass, ClipOp.Difference) {
                drawIntoCanvas { it.nativeCanvas.drawPath(shadow, paint) }
            }
        }
    }
}

// --- Colour fields ---------------------------------------------------------------------------

/**
 * A soft round field of colour behind a screen: [color] at [alpha], its centre at [x] and [y]
 * (shares of the screen's width and height), [size] across and blurred by [blur] (shares of the
 * screen's width). The fields stay put while the screen scrolls.
 */
@Immutable
internal data class ColourField(val color: Color, val alpha: Float, val x: Float, val y: Float, val size: Float, val blur: Float)

/**
 * Each screen's colour fields, from the design (its app screens at 1280 × 800, and Analytics'
 * three parts), and the player's.
 */
internal object Fields {
    private val Blue = Color(0xFF2F6FE0)
    private val Violet = Color(0xFF7B4FE0)
    private val Teal = Color(0xFF0F9E86)
    private val Orange = Color(0xFFE0703A)

    val ForYou = listOf(
        ColourField(Blue, 0.50f, x = 0.094f, y = 0.10f, size = 0.44f, blur = 0.094f),
        ColourField(Violet, 0.42f, x = 0.94f, y = 0.175f, size = 0.41f, blur = 0.094f),
        ColourField(Teal, 0.30f, x = 0.53f, y = 1.025f, size = 0.47f, blur = 0.10f),
    )
    val Subscriptions = listOf(
        ColourField(Violet, 0.45f, x = 0.078f, y = 0.575f, size = 0.47f, blur = 0.094f),
        ColourField(Blue, 0.50f, x = 0.89f, y = 0.15f, size = 0.47f, blur = 0.094f),
        ColourField(Orange, 0.26f, x = 0.70f, y = 0.925f, size = 0.41f, blur = 0.10f),
    )
    val History = listOf(
        ColourField(Teal, 0.40f, x = 0.078f, y = 0.15f, size = 0.44f, blur = 0.094f),
        ColourField(Blue, 0.50f, x = 0.90f, y = 0.29f, size = 0.45f, blur = 0.094f),
        ColourField(Violet, 0.34f, x = 0.55f, y = 0.975f, size = 0.44f, blur = 0.10f),
    )
    val Habits = listOf(
        ColourField(Blue, 0.55f, x = 0.15f, y = 0.10f, size = 0.62f, blur = 0.11f),
        ColourField(Violet, 0.45f, x = 0.88f, y = 0.37f, size = 0.64f, blur = 0.12f),
        ColourField(Teal, 0.38f, x = 0.16f, y = 0.67f, size = 0.56f, blur = 0.12f),
        ColourField(Orange, 0.30f, x = 0.84f, y = 0.90f, size = 0.60f, blur = 0.13f),
    )
    val Content = listOf(
        ColourField(Violet, 0.48f, x = 0.14f, y = 0.13f, size = 0.64f, blur = 0.12f),
        ColourField(Blue, 0.52f, x = 0.89f, y = 0.51f, size = 0.62f, blur = 0.115f),
        ColourField(Teal, 0.38f, x = 0.16f, y = 0.88f, size = 0.56f, blur = 0.12f),
    )
    val Discovery = listOf(
        ColourField(Blue, 0.55f, x = 0.87f, y = 0.14f, size = 0.62f, blur = 0.115f),
        ColourField(Orange, 0.32f, x = 0.10f, y = 0.60f, size = 0.60f, blur = 0.125f),
        ColourField(Violet, 0.42f, x = 0.88f, y = 0.92f, size = 0.56f, blur = 0.12f),
    )

    /**
     * The full-size player's: a glow around the video (top left on a big screen), and colour
     * behind Up next and the details.
     */
    val Player = listOf(
        ColourField(Blue, 0.50f, x = 0.28f, y = 0.30f, size = 0.60f, blur = 0.11f),
        ColourField(Violet, 0.42f, x = 0.93f, y = 0.16f, size = 0.44f, blur = 0.10f),
        ColourField(Teal, 0.30f, x = 0.55f, y = 1.0f, size = 0.48f, blur = 0.10f),
    )
}

/** The page's colour, and [fields] on it, fading from one set to the next when they change (another tab). */
@Composable
internal fun ColourFields(fields: List<ColourField>, modifier: Modifier = Modifier) {
    val glass = glassColors()
    Box(modifier.fillMaxSize().background(glass.page)) {
        Crossfade(fields, animationSpec = tween(300), label = "colour fields") { shown ->
            Spacer(
                Modifier.fillMaxSize().drawWithCache {
                    val discs = shown.map { it.disc(size, glass.fieldStrength) }
                    onDrawBehind { discs.forEach { (brush, centre, radius) -> drawCircle(brush, radius, centre) } }
                },
            )
        }
    }
}

private data class Disc(val brush: Brush, val centre: Offset, val radius: Float)

/**
 * A field as a radial gradient: a disc blurred by a normal distribution, whose colour fades
 * across its edge as the distribution's share.
 */
private fun ColourField.disc(screen: Size, strength: Float): Disc {
    val r = screen.width * size / 2
    val spread = (screen.width * blur).coerceAtLeast(1f)
    val reach = r + 2.5f * spread
    val centre = Offset(screen.width * x, screen.height * y)
    val stops = Array(9) { i ->
        val t = i / 8f
        val left = if (i == 8) 0f else blurredEdge((r - t * reach) / spread)
        t to color.copy(alpha = alpha * strength * left)
    }
    return Disc(Brush.radialGradient(*stops, center = centre, radius = reach), centre, reach)
}

/** How much of a blurred edge's colour is left [d] blur spreads inside it (negative: outside it). */
private fun blurredEdge(d: Float): Float = 1f / (1f + exp(-1.702f * d))

/** What's under a screen: the page's colour with its colour [fields], over the screen in [backdrop] ([Backdrop.bounds]). */
@Immutable
internal class Page(val backdrop: Backdrop, val fields: List<ColourField>)

/** The [Page] under the [GlassScaffold] this is in. */
internal val LocalPage = compositionLocalOf<Page?> { null }

/**
 * The [page] drawn again behind this, as it is where this is on the screen: for something that
 * stays put while a list scrolls under it (the channel list's category headings). The rows
 * going under it go out of sight, and it looks like the page around it rather than a band
 * across it. No glass: a blur here would have to draw the screen it's in.
 */
internal fun Modifier.pageBehind(page: Page, glass: GlassColors): Modifier = this then PageBehindElement(page, glass)

private data class PageBehindElement(val page: Page, val glass: GlassColors) : ModifierNodeElement<PageBehindNode>() {
    override fun create() = PageBehindNode(page, glass)

    override fun update(node: PageBehindNode) {
        node.page = page
        node.glass = glass
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "pageBehind"
    }
}

private class PageBehindNode(var page: Page, var glass: GlassColors) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    /** Where this is, in the window. */
    private var here = Offset.Zero

    /** The fields' discs, for the screen's size and the glass they were made for: made again only when those change, not as this moves. */
    private var discs = emptyList<Disc>()
    private var discsFor: Triple<Size, List<ColourField>, Float>? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val at = coordinates.positionInRoot()
        if (at != here) {
            here = at
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val screen = page.backdrop.bounds
        val key = Triple(screen.size, page.fields, glass.fieldStrength)
        if (key != discsFor) {
            discs = page.fields.map { it.disc(screen.size, glass.fieldStrength) }
            discsFor = key
        }
        drawRect(glass.page)
        // The fields where they are on the screen: from the screen's corner, not this one's. Only
        // what's behind this: drawing isn't kept inside it, and the discs are far bigger.
        clipRect {
            translate(screen.left - here.x, screen.top - here.y) {
                discs.forEach { (brush, centre, radius) -> drawCircle(brush, radius, centre) }
            }
        }
        drawContent()
    }
}

/** Colour fields a screen sets for itself (Analytics: one set for each part), in place of the frame's. */
@Stable
internal class FieldsOverride {
    var fields by mutableStateOf<List<ColourField>?>(null)
}

internal val LocalFieldsOverride = staticCompositionLocalOf { FieldsOverride() }

/** Puts [fields] behind this screen while it shows. */
@Composable
internal fun ScreenFields(fields: List<ColourField>) {
    val override = LocalFieldsOverride.current
    DisposableEffect(override, fields) {
        override.fields = fields
        onDispose { if (override.fields == fields) override.fields = null }
    }
}

// --- Android's navigation bar ---------------------------------------------------------------

/**
 * Android's navigation bar (or the taskbar), solid in the page's colour, over the whole app.
 * The app is drawn under it and it's see-through, so what scrolls under it would show through,
 * and the app's glass would reach outside the app. Taps on it don't reach what's hidden under
 * it either. It's at the bottom, or at a side on a phone held sideways. The status bar stays
 * see-through, like the app's own glass top bar under it.
 */
@Composable
internal fun NavigationBarBackground() {
    val bars = WindowInsets.navigationBars
    val solid = Modifier
        .background(glassColors().page)
        .pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsBottomHeight(bars).then(solid))
        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().windowInsetsStartWidth(bars).then(solid))
        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().windowInsetsEndWidth(bars).then(solid))
    }
}

// --- The frame ------------------------------------------------------------------------------

/** Whether a list is scrolled under the top bar: the bar is frosted then, and clear while nothing is. */
@Stable
internal class TopBarCover {
    var covered by mutableStateOf(false)
}

/**
 * A row a screen puts under the top bar's own, on its glass ([content], set by [UnderTopBar]):
 * it stays there while the screen scrolls under it, as Analytics' parts and range do. The top
 * bar says how tall it is ([height]).
 */
@Stable
internal class TopBarRow {
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
    var height by mutableStateOf(0.dp)
}

/** The [TopBarRow] of the [GlassScaffold] this is in. */
internal val LocalTopBarRow = staticCompositionLocalOf<TopBarRow?> { null }

/**
 * Puts [content] under the top bar's row, on its glass, while this is shown: the screen's lists
 * start below it ([LocalBars]), and scroll on under it. It's composed in the top bar, so it
 * gets the top bar's composition locals, not the screen's: [content] provides what it needs.
 */
@Composable
internal fun UnderTopBar(content: @Composable () -> Unit) {
    val row = LocalTopBarRow.current ?: return
    val current = rememberUpdatedState(content)
    DisposableEffect(row) {
        val shown: @Composable () -> Unit = { current.value() }
        row.content = shown
        onDispose { if (row.content === shown) row.content = null }
    }
}

/**
 * How far the glass bars reach into the screen, [top] and [bottom]: lists add it to their
 * padding, so their first rows start below the top bar and their last can come clear of the
 * bottom one, while the rest scrolls on underneath. They tell the top bar when they're
 * scrolled under it ([cover], [CoversTopBar]).
 */
@Immutable
internal data class Bars(val top: Dp = 0.dp, val bottom: Dp = 0.dp, val cover: TopBarCover? = null)

internal val LocalBars = compositionLocalOf { Bars() }

/** A list's padding: [top] and [bottom] below and above the bars, [horizontal] at the sides. */
@Composable
internal fun barsPadding(horizontal: Dp = 0.dp, top: Dp = 0.dp, bottom: Dp = 0.dp): PaddingValues {
    val bars = LocalBars.current
    return PaddingValues(start = horizontal, end = horizontal, top = bars.top + top, bottom = bars.bottom + bottom)
}

/** Pull to refresh, its spinner coming down from under the top bar rather than behind it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RefreshBox(isRefreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val state = rememberPullToRefreshState()
    val top = LocalBars.current.top
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        state = state,
        indicator = {
            PullToRefreshDefaults.Indicator(state = state, isRefreshing = isRefreshing, modifier = Modifier.align(Alignment.TopCenter).padding(top = top))
        },
        content = content,
    )
}

/** Tells the top bar while [state]'s list is scrolled under it (when the list starts under it). */
@Composable
internal fun CoversTopBar(state: ScrollableState) {
    val cover = LocalBars.current.cover ?: return
    LaunchedEffect(state, cover) { snapshotFlow { state.canScrollBackward }.collect { cover.covered = it } }
    DisposableEffect(state, cover) { onDispose { cover.covered = false } }
}

/**
 * A screen in frosted glass: [content] fills it, over the colour [fields], and scrolls under
 * [topBar] and [bottomBar], whose glass blurs it ([Backdrop]). The lists in it take their
 * padding from [LocalBars]. [overlay] goes over it all (the search's suggestions), told where
 * the top bar ends.
 */
@Composable
internal fun GlassScaffold(
    fields: List<ColourField>,
    topBar: @Composable (backdrop: Backdrop, covered: Boolean) -> Unit,
    bottomBar: @Composable (backdrop: Backdrop) -> Unit,
    overlay: @Composable (backdrop: Backdrop, barBottom: Dp) -> Unit = { _, _ -> },
    content: @Composable () -> Unit,
) {
    val backdrop = rememberBackdrop()
    val cover = remember { TopBarCover() }
    val row = remember { TopBarRow() }
    val override = remember { FieldsOverride() }
    var barBottom by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    CompositionLocalProvider(LocalTopBarRow provides row) {
        Box(Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    Box(Modifier.onGloballyPositioned { barBottom = with(density) { (it.positionInRoot().y + it.size.height).toDp() } }) {
                        topBar(backdrop, cover.covered)
                    }
                },
                bottomBar = { bottomBar(backdrop) },
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
            ) { padding ->
                val direction = LocalLayoutDirection.current
                val shown = override.fields ?: fields
                val page = remember(backdrop, shown) { Page(backdrop, shown) }
                Box(Modifier.fillMaxSize().backdropSource(backdrop)) {
                    ColourFields(shown)
                    CompositionLocalProvider(
                        LocalBars provides Bars(padding.calculateTopPadding(), padding.calculateBottomPadding(), cover),
                        LocalFieldsOverride provides override,
                        LocalPage provides page,
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(start = padding.calculateStartPadding(direction), end = padding.calculateEndPadding(direction)),
                        ) {
                            content()
                        }
                    }
                }
            }
            // Under the search box: over the row a screen put under the bar, if any.
            overlay(backdrop, barBottom - row.height)
        }
    }
}
