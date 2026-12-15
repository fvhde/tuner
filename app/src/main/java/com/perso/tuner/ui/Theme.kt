package com.perso.tuner.ui

import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.perso.tuner.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Design tokens from the handoff. Every size in the UI code is in the mock's 1280×720 units:
 * the activity overrides the density so that the screen is always 1280 units wide.
 */
object T {
    /** What is behind everything. True black: on an OLED those pixels are off, and colour next to them looks its strongest. */
    val Base = Color(0xFF000000)
    val Ink = Color(0xFF0B0E14)
    val Text = Color(0xFFFFFFFF)
    val Sub = Color(0xFFFFFFFF).copy(alpha = .82f)
    val SubInk = Color(0xFF0B0E14).copy(alpha = .72f)

    /** Solid panel. The frosted-glass version over live video is for a later release. */
    val Surface = Color(0xFF14171E)
    val Border = Color.White.copy(alpha = .14f)
    val Live = Color(0xFFEE3A30)
    val Warn = Color(0xFFF5A524)
}

fun white(alpha: Float) = Color.White.copy(alpha = alpha)
fun text(alpha: Float) = T.Text.copy(alpha = alpha)
fun ink(alpha: Float) = T.Ink.copy(alpha = alpha)

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun manrope(weight: Int) =
    Font(R.font.manrope, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val Manrope = FontFamily(manrope(400), manrope(500), manrope(600), manrope(700), manrope(800))

/** Foreground of the current item: text on a panel, ink on a focused (white) item. */
val LocalFg = compositionLocalOf { T.Text }

/** Secondary text colour that follows the focus inversion. */
val LocalSub = compositionLocalOf { T.Sub }

@Composable
fun Tx(
    text: String,
    size: Int,
    weight: Int = 400,
    color: Color = LocalFg.current,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    lineHeight: Float? = null,
    spacing: Float = 0f,
    align: TextAlign = TextAlign.Start,
) {
    BasicText(
        text = text,
        modifier = modifier,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            color = color,
            fontSize = size.sp,
            fontWeight = FontWeight(weight),
            fontFamily = Manrope,
            lineHeight = if (lineHeight != null) (size * lineHeight).sp else TextUnit.Unspecified,
            letterSpacing = spacing.em,
            textAlign = align,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
        ),
    )
}

@Composable
fun Ic(icon: ImageVector, size: Int, tint: Color = LocalFg.current, modifier: Modifier = Modifier) {
    Image(
        painter = rememberVectorPainter(icon),
        contentDescription = null,
        modifier = modifier.size(size.dp),
        colorFilter = ColorFilter.tint(tint),
    )
}

/**
 * Sets the text colours for everything inside an item that can take the focus. In focus an item is bright
 * glass and its text stays white (its secondary text comes up to nearly white); [solid] is for the few
 * buttons that turn solid white in focus, whose text flips to ink.
 */
@Composable
fun Tint(focused: Boolean, solid: Boolean = false, content: @Composable () -> Unit) {
    // The colours fade with the fill behind them, so a solid button is never white-on-white on the way.
    val f by animateFloatAsState(if (focused) 1f else 0f, following(tween(FOCUS_MS)), label = "tint")
    CompositionLocalProvider(
        LocalFg provides if (solid) lerp(T.Text, T.Ink, f) else T.Text,
        LocalSub provides if (solid) lerp(T.Sub, T.SubInk, f) else lerp(T.Sub, T.Text.copy(alpha = .94f), f),
        content = content,
    )
}

fun Modifier.panel(radius: Int = 22, color: Color = T.Surface, border: Color = T.Border): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    if (color != T.Surface) return clip(shape).background(color).border(1.dp, border, shape)
    // A pane of glass: a soft shadow around it, the light it catches along its top edge, and a rim that is brighter at the top.
    // The rim: a thin line of light, brightest where the light falls (top-left), faint along the sides, and lifting again a little at the bottom-right.
    val rim = Brush.linearGradient(
        0f to border.copy(alpha = (border.alpha * 3.2f).coerceAtMost(1f)), .35f to border.copy(alpha = border.alpha * 1.1f),
        .75f to border.copy(alpha = border.alpha * .7f), 1f to border.copy(alpha = border.alpha * 1.6f),
    )
    return lift(radius).clip(shape).surface(radius).border(1.dp, rim, shape)
}

/** The shadow of a glass panel: three thin rings outside its edge, so that nothing is laid under the glass itself. */
private fun Modifier.lift(radius: Int): Modifier = composed {
    val glass = LocalGlass.current
    if (glass == null || !glass.on) return@composed this
    drawBehind {
        val w = 3.dp.toPx()
        val corner = minOf(radius.dp.toPx(), size.minDimension / 2)
        for (i in 0 until 3) {
            val grow = w * (i + .5f)
            drawRoundRect(
                Color.Black.copy(alpha = .13f - .04f * i), Offset(-grow, -grow + 2.dp.toPx()),
                androidx.compose.ui.geometry.Size(size.width + 2 * grow, size.height + 2 * grow),
                androidx.compose.ui.geometry.CornerRadius(corner + grow), androidx.compose.ui.graphics.drawscope.Stroke(w),
            )
        }
    }
}

/**
 * For a backdrop: makes it as wide as the whole screen, under a phone's camera notch too, although
 * the screen it belongs to keeps clear of the notch. On a TV there is no notch and this does nothing.
 */
fun Modifier.bleed(): Modifier = composed {
    val notch = WindowInsets.displayCutout
    layout { measurable, constraints ->
        val left = notch.getLeft(this, layoutDirection)
        val right = notch.getRight(this, layoutDirection)
        val wide = constraints.maxWidth + left + right
        val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
        layout(constraints.maxWidth, placeable.height) { placeable.place(-left, 0) }
    }
}

/**
 * The clock that things moving by themselves follow, in seconds, or null when Settings › Appearance ›
 * Motion is off. Read it while drawing (or in a layer block), never while composing.
 */
val LocalMotion = staticCompositionLocalOf<androidx.compose.runtime.FloatState?> { null }

/**
 * A panel that must stay readable over anything, other panels included: dialogs, the match panel over the
 * hub. Glass there would let the screen underneath show through its text.
 */
fun Modifier.solidPanel(radius: Int, border: Color = Color.White.copy(alpha = .18f)): Modifier =
    background(T.Surface, RoundedCornerShape(radius.dp)).panel(radius, T.Surface, border)

/** The panel material: frosted glass (see [Glass]) or, when that is switched off, the solid colour. */
private fun Modifier.surface(radius: Int): Modifier = composed {
    val glass = LocalGlass.current
    if (glass == null || !glass.on) return@composed background(T.Surface)
    var at by remember { mutableStateOf(Offset.Zero) }
    onGloballyPositioned { at = it.positionInRoot() - glass.origin }.drawBehind {
        // Dark glass: a faint frost, so that over a black scene it is still a pane and not a hole. Light glass:
        // the wash is what makes the pane lighter than its surroundings, smoky grey over black, and the colour
        // of whatever is behind it elsewhere. Laid by the glass itself, with its tint when it can (see Glass.draw).
        glass.draw(this, at, wash = Color.White.copy(alpha = if (glass.clear) .115f else .035f))
    }
        // Everything on the pane but the glass itself (its light, its rim, what it holds) is kept as a picture of its own,
        // drawn again only when something on it changes. A TV's graphics chip pays the same for each thing drawn,
        // however small (some 50 µs on the TCL), and Home's thirteen panes came to over two hundred a frame.
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawBehind {
        if (!glass.clear) {
            // And the light along the top edge.
            val reach = minOf(72.dp.toPx(), size.height * .6f)
            drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .10f), Color.Transparent), endY = reach), size = androidx.compose.ui.geometry.Size(size.width, reach))
            return@drawBehind
        }
        // Light glass. It is a little domed: lighter towards the top, and a soft band of light just inside its edge, as a
        // pane with some thickness has. Nothing sharp: the thin rim itself is drawn by `panel`.
        drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = .07f), Color.Transparent), endY = size.height * .55f))
        val corner = minOf(radius.dp.toPx(), size.minDimension / 2)
        fun ring(inset: Float, width: Float, alpha: Float) = drawRoundRect(
            Color.White.copy(alpha = alpha), Offset(inset, inset), androidx.compose.ui.geometry.Size(size.width - 2 * inset, size.height - 2 * inset),
            androidx.compose.ui.geometry.CornerRadius(maxOf(0f, corner - inset)), style = androidx.compose.ui.graphics.drawscope.Stroke(width),
        )
        val band = minOf(6.dp.toPx(), size.minDimension / 6)
        ring(band / 2, band, .035f)
        ring(band / 4, band / 2, .04f)
    }
}

/**
 * A rounded fill. Drawn as a shape rather than by clipping: rounded clips are costly on TV GPUs and
 * a screen has dozens of these. Content that must be cut to the corners needs its own `clip`.
 */
fun Modifier.round(radius: Int, color: Color): Modifier = background(color, RoundedCornerShape(radius.dp))

/** Channel logo from the provider, with the channel's initials while it loads or when there is none. */
@Composable
fun Logo(url: String?, name: String, size: Int, radius: Int, focused: Boolean, textSize: Int = 14) {
    Box(
        Modifier.size(size.dp).round(radius, white(if (focused) .20f else .14f)),
        contentAlignment = Alignment.Center,
    ) {
        Tx(initials(name), textSize, 800)
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size((size - 6).dp),
            )
        }
    }
}

fun initials(name: String): String {
    val words = name.split(' ', '-', '_', '|', ':').filter { w -> w.any { it.isLetterOrDigit() } }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].filter { it.isLetterOrDigit() }.take(2).uppercase()
        else -> (words[0].first { it.isLetterOrDigit() }.toString() + words[1].first { it.isLetterOrDigit() }).uppercase()
    }
}

/** A stable hue per channel, so the placeholder art doesn't change between visits. */
fun hueOf(seed: String): Float = (abs(seed.hashCode()) % 360).toFloat()

/** CSS `oklch(l c h)` → linear sRGB, which may fall outside 0..1 when the screen can't show that colour. */
private fun oklchLinear(l: Float, c: Float, hueDeg: Float): DoubleArray {
    val h = Math.toRadians(hueDeg.toDouble())
    val a = c * cos(h)
    val b = c * sin(h)
    val l1 = (l + 0.3963377774 * a + 0.2158037573 * b).pow(3.0)
    val m1 = (l - 0.1055613458 * a - 0.0638541728 * b).pow(3.0)
    val s1 = (l - 0.0894841775 * a - 1.2914855480 * b).pow(3.0)
    return doubleArrayOf(
        4.0767416621 * l1 - 3.3077115913 * m1 + 0.2309699292 * s1,
        -1.2684380046 * l1 + 2.6097574011 * m1 - 0.3413193965 * s1,
        -0.0041960863 * l1 - 0.7034186147 * m1 + 1.7076147010 * s1,
    )
}

/** CSS `oklch(l c h)` → sRGB, to reuse the mock's colours as they are written. */
fun oklch(l: Float, c: Float, hueDeg: Float, alpha: Float = 1f): Color {
    fun gamma(x: Double): Float {
        val v = if (x <= 0.0031308) 12.92 * x else 1.055 * x.pow(1 / 2.4) - 0.055
        return v.coerceIn(0.0, 1.0).toFloat()
    }
    val rgb = oklchLinear(l, c, hueDeg)
    return Color(gamma(rgb[0]), gamma(rgb[1]), gamma(rgb[2]), alpha)
}

/**
 * The strongest colour the screen can show at that lightness and hue, up to the chroma [c] asked for.
 * Asking [oklch] for more than sRGB holds clips the channels, which bends the hue (a teal turns green);
 * here the chroma gives way instead, so every hue comes out as vivid as it can be and still itself.
 */
fun rich(l: Float, c: Float, hueDeg: Float, alpha: Float = 1f): Color {
    fun shows(chroma: Float) = oklchLinear(l, chroma, hueDeg).all { it >= -0.0005 && it <= 1.0005 }
    if (shows(c)) return oklch(l, c, hueDeg, alpha)
    var low = 0f
    var high = c
    repeat(8) {
        val mid = (low + high) / 2
        if (shows(mid)) low = mid else high = mid
    }
    return oklch(l, low, hueDeg, alpha)
}

private val artCache = object : android.util.LruCache<Long, ImageBitmap>(14) {}

/** The backgrounds on offer in Settings › Appearance, in the order OK goes through them. */
val BACKDROPS = listOf("Glow", "Aurora", "Gradient", "Horizon", "Plain", "Black")

/** The colours a background can be held to. The first follows what is in focus, and falls back on each screen's own colour. */
val BACKDROP_HUES = listOf("Automatic" to -1f, "Blue" to 250f, "Teal" to 200f, "Green" to 150f, "Amber" to 75f, "Red" to 25f, "Pink" to 350f, "Violet" to 300f)

/**
 * The art for one hue in one of the [BACKDROPS] styles, rendered once at thumbnail size: it is all soft
 * gradients, so it scales up losslessly. Every style stays dark enough for white text to read on it.
 */
private fun artBitmap(hue: Float, style: Int = 0, other: Float? = null): ImageBitmap {
    // [other]: a second colour that belongs to what is shown (a match's other club, a poster's other colour).
    val key = if (style == 5) 5_000_000L else style * 1_000_000L + hue.toInt() * 1000L + (other?.toInt()?.plus(1) ?: 0)
    artCache.get(key)?.let { return it }
    val w = 320
    val h = 180
    val bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(T.Base.toArgb())
    val paint = android.graphics.Paint(android.graphics.Paint.DITHER_FLAG)
    fun glow(color: Color, cx: Float, cy: Float, reach: Float) {
        val x = w * cx
        val y = h * cy
        val far = maxOf(hypot(x, y), hypot(w - x, y), hypot(x, h - y), hypot(w - x, h - y))
        paint.shader = android.graphics.RadialGradient(x, y, far * reach, color.toArgb(), color.copy(alpha = 0f).toArgb(), android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }
    fun sweep(x0: Float, y0: Float, x1: Float, y1: Float, colors: List<Color>, stops: FloatArray) {
        paint.shader = android.graphics.LinearGradient(w * x0, h * y0, w * x1, h * y1, colors.map { it.toArgb() }.toIntArray(), stops, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
    }
    when (style) {
        // Aurora: four neighbouring colours, one in each corner.
        1 -> {
            glow(rich(.62f, .22f, hue - (if (other == null) 35f else 0f)), .10f, .05f, .46f)
            glow(rich(.60f, .21f, other ?: (hue + 35f)), .92f, .18f, .44f)
            glow(rich(.50f, .18f, other?.plus(30f) ?: (hue + 95f)), .66f, 1f, .50f)
            glow(rich(.44f, .16f, hue - (if (other == null) 95f else 30f)), 0f, .95f, .42f)
        }
        // Gradient: one colour sliding into the dark, corner to corner.
        2 -> sweep(0f, 0f, 1f, 1f, listOf(rich(.52f, .20f, hue), rich(.28f, .13f, other ?: (hue + 35f)), T.Base), floatArrayOf(0f, .55f, 1f))
        // Horizon: dark above, light rising from the bottom edge.
        3 -> {
            sweep(0f, 0f, 0f, 1f, listOf(T.Base, T.Base, rich(.40f, .17f, hue)), floatArrayOf(0f, .35f, 1f))
            glow(rich(.66f, .22f, other ?: (hue + 25f)), .5f, 1.12f, .50f)
        }
        // Plain: one flat dark colour. Black: nothing at all.
        4 -> canvas.drawColor(rich(.22f, .08f, hue).toArgb())
        5 -> canvas.drawColor(android.graphics.Color.BLACK)
        else -> {
            // Strong colour that falls away to black: the black is what makes the colour look lit.
            glow(rich(.68f, .24f, hue), .74f, .26f, .54f)
            // With one colour to go on, the second glow is its neighbour on the wheel: where the two overlap they stay a
            // colour. The opposite colour, as it used to be, mixes to grey across the middle of the screen.
            glow(rich(if (other == null) .52f else .60f, if (other == null) .19f else .21f, other ?: ((hue + 310f) % 360f)), .12f, .96f, .58f)
        }
    }
    return bitmap.asImageBitmap().also { artCache.put(key, it) }
}

/**
 * The mock's stand-in for video: two soft glows on the base colour, shown whenever nothing is playing.
 * Drawn from a cached thumbnail, because computing two full-screen gradients on every frame is
 * more than a TV's graphics chip can do at 60 fps.
 */
fun Modifier.art(hue: Float, style: Int = 0): Modifier = drawBehind {
    drawImage(artBitmap(hue, style), dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Low)
}

/**
 * The art behind every screen that has no picture, in the colours of what is in focus ([tones]). A
 * change of colours fades in over the old ones: two stretched thumbnails for half a second, then one again.
 */
@Composable
fun ArtLayer(tones: Tones, style: Int) {
    val target = tones to style
    var shown by remember { mutableStateOf(target) }
    var before by remember { mutableStateOf<Pair<Tones, Int>?>(null) }
    val mix = remember { androidx.compose.animation.core.Animatable(1f) }
    androidx.compose.runtime.LaunchedEffect(target) {
        if (shown == target) return@LaunchedEffect
        before = shown
        shown = target
        mix.snapTo(0f)
        mix.animateTo(1f, tween(480))
        before = null
    }
    val motion = LocalMotion.current
    Box(
        Modifier.fillMaxSize()
            // The art drifts slowly: a little larger than the screen, it wanders inside its own margin.
            .then(if (motion == null) Modifier else Modifier.graphicsLayer {
                val t = motion.floatValue
                scaleX = 1.14f; scaleY = 1.14f
                translationX = cos(t / 9.0).toFloat() * size.width * .05f
                translationY = sin(t / 7.0).toFloat() * size.height * .05f
            })
            .drawBehind {
            val full = IntSize(size.width.toInt(), size.height.toInt())
            val old = before
            if (old != null) drawImage(artBitmap(old.first.main, old.second, old.first.second), dstSize = full, filterQuality = FilterQuality.Low)
            drawImage(artBitmap(shown.first.main, shown.second, shown.first.second), dstSize = full, alpha = if (old != null) mix.value else 1f, filterQuality = FilterQuality.Low)
        },
    )
}

/**
 * A soft halo in the accent colour around an item as it takes the focus. It is a few rounded
 * rectangles laid over one another, drawn only for the item that has the focus: no blur, no layer.
 */
@Composable
fun Modifier.glow(focused: Boolean, radius: Int): Modifier {
    val f = focusFraction(focused)
    if (f <= 0f) return this
    val accent = LocalAccent.current
    // Behind the item its halo; over it the rim of the bright glass it has become.
    return drawWithContent {
        halo(accent.value, f, radius.dp.toPx())
        drawContent()
        rim(f, radius.dp.toPx())
    }
}

/**
 * The edge of an item in focus: a thin line of light, brighter along the top where a pane of glass would
 * catch it. With the bright fill, this is what says "here" from across a room, without a white block.
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.rim(strength: Float, radius: Float) {
    val w = 1.5.dp.toPx()
    val corner = minOf(radius, size.minDimension / 2)
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = .85f * strength), Color.White.copy(alpha = .30f * strength))),
        Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
        androidx.compose.ui.geometry.CornerRadius(maxOf(0f, corner - w / 2)), style = androidx.compose.ui.graphics.drawscope.Stroke(w),
    )
}

/**
 * How strong the halo is (each of its rings, they add up towards the item) and how far each ring reaches.
 * Kept low: it is a hint of colour around the white item, not a lamp. At twice this it glared on a TV.
 */
const val HALO_ALPHA = .04f
const val HALO_STEP = 1.5f

/** The halo itself, around the whole drawing area. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.halo(color: Color, strength: Float, radius: Float, steps: Int = 6) {
    val corner = minOf(radius, size.minDimension / 2)
    for (i in steps downTo 1) {
        val grow = i * HALO_STEP.dp.toPx()
        drawRoundRect(
            color.copy(alpha = HALO_ALPHA * strength), Offset(-grow, -grow),
            androidx.compose.ui.geometry.Size(size.width + 2 * grow, size.height + 2 * grow),
            androidx.compose.ui.geometry.CornerRadius(corner + grow),
        )
    }
}

/** Marks the chosen one of a row of pills (a tab, a category) with a wash of the accent colour. */
@Composable
fun Modifier.accentPill(chosen: Boolean, radius: Int, strength: Float = .30f): Modifier {
    if (!chosen) return this
    val accent = LocalAccent.current
    return drawBehind {
        drawRoundRect(accent.value.copy(alpha = strength), cornerRadius = androidx.compose.ui.geometry.CornerRadius(minOf(radius.dp.toPx(), size.minDimension / 2)))
    }
}
