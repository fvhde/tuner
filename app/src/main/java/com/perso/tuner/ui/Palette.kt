package com.perso.tuner.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * The colours of a picture, as hues of the OKLCH wheel (the one [oklch] draws with): the one that
 * dominates and, when the picture clearly has two, the other.
 */
data class Hues(val main: Float, val second: Float? = null)

/** What the background is painted in: one hue, or two when the thing in focus has two (a match's two clubs). */
data class Tones(val main: Float, val second: Float? = null)

private const val BINS = 36

/**
 * The dominant hues among [pixels] (ARGB). Grey, near-black and near-white pixels have no hue to give,
 * and vivid ones count for more than dull ones; null when the picture is, to the eye, black and white.
 */
fun dominantHues(pixels: IntArray): Hues? {
    val bins = FloatArray(BINS)
    val x = FloatArray(BINS)
    val y = FloatArray(BINS)
    var opaque = 0
    var coloured = 0
    for (p in pixels) {
        if ((p ushr 24) < 128) continue
        opaque++
        fun channel(shift: Int): Double {
            val v = ((p shr shift) and 0xFF) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        val r = channel(16); val g = channel(8); val b = channel(0)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        val light = 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s
        val ka = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
        val kb = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        val chroma = hypot(ka, kb)
        if (chroma < 0.05 || light < 0.18 || light > 0.97) continue
        coloured++
        val hue = (Math.toDegrees(atan2(kb, ka)) + 360.0) % 360.0
        val i = (hue / (360.0 / BINS)).toInt().coerceIn(0, BINS - 1)
        val weight = (chroma * chroma).toFloat()
        bins[i] += weight
        x[i] += weight * cos(Math.toRadians(hue)).toFloat()
        y[i] += weight * sin(Math.toRadians(hue)).toFloat()
    }
    if (opaque == 0 || coloured < opaque * 0.04) return null
    // Neighbouring bins are one colour: judge each bin together with its two neighbours.
    fun around(i: Int) = bins[(i + BINS - 1) % BINS] * .5f + bins[i] + bins[(i + 1) % BINS] * .5f
    fun hueAt(i: Int): Float {
        val around = listOf((i + BINS - 1) % BINS, i, (i + 1) % BINS)
        val h = Math.toDegrees(atan2(around.sumOf { y[it].toDouble() }, around.sumOf { x[it].toDouble() }))
        return ((h + 360.0) % 360.0).toFloat()
    }
    val first = (0 until BINS).maxByOrNull(::around) ?: return null
    if (around(first) <= 0f) return null
    // A second colour has to stand well apart on the wheel, and be more than a detail.
    val second = (0 until BINS)
        .filter { minOf((it - first + BINS) % BINS, (first - it + BINS) % BINS) >= 5 && around(it) >= around(first) * .2f }
        .maxByOrNull(::around)
    return Hues(hueAt(first), second?.let(::hueAt))
}

private val NO_HUES = Hues(Float.NaN)
private val hueCache = ConcurrentHashMap<String, Hues>()

/**
 * The colours of the picture at [url] (a crest, a poster, a channel logo), or null while they aren't
 * known and when it has none. The picture comes from the same cache the screen draws it from, read at
 * 48 pixels: a few thousand pixels to look at, once per picture.
 */
@Composable
fun imageHues(url: String?): Hues? {
    if (url.isNullOrBlank()) return null
    val context = LocalContext.current.applicationContext
    val state = produceState(hueCache[url], url) {
        value = hueCache[url]
        if (value == null) value = withContext(Dispatchers.Default) {
            val found = runCatching {
                val request = ImageRequest.Builder(context).data(url).size(48).allowHardware(false).build()
                val bitmap = (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
                val readable = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap else bitmap.copy(Bitmap.Config.ARGB_8888, false)
                val pixels = IntArray(readable.width * readable.height)
                readable.getPixels(pixels, 0, readable.width, 0, 0, readable.width, readable.height)
                dominantHues(pixels)
            }.getOrNull() ?: NO_HUES
            hueCache[url] = found
            found
        }
    }
    return state.value?.takeIf { !it.main.isNaN() }
}

/** A vivid colour of that hue, for marks and glows on the dark panels. */
fun vivid(hue: Float): Color = oklch(.76f, .15f, hue)

/**
 * The accent of the moment: the colour the focus glows in and the marks are drawn with. It follows the
 * background. It is handed around as a [State] on purpose: read its value while *drawing*, and its
 * fades repaint the few things that use it without recomposing anything.
 */
val LocalAccent = staticCompositionLocalOf<State<Color>> { mutableStateOf(vivid(250f)) }
