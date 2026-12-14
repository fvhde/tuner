package com.perso.tuner.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

/**
 * Frosted glass without a real backdrop blur, which Android can't do over a video surface.
 *
 * A tiny copy (160×90) of whatever is behind the panels is kept here: a frame of the video, or the
 * still of a movie page. It is blurred once on the CPU (a few thousand pixels) and every panel then
 * paints its own slice of it, stretched back to full size, under a dark tint. Stretching a blurred
 * thumbnail *is* the blur, so drawing the panels costs the GPU nothing special.
 *
 * Reading a video frame back is the expensive part: about 200 ms on a mid-range TV, during which the
 * interface can't draw. So frames are only grabbed while the remote is at rest (see [captureVideo]),
 * and each new one is cross-faded in slowly. To hide that the frame is old, the glass over video is
 * not opaque: about a fifth of the live picture shows through it.
 */
class Glass {
    /** The "Panel style" setting: glass, or the plain solid panels. */
    var on by mutableStateOf(true)

    /**
     * Light glass rather than dark: what is behind the pane is blurred as before but hardly darkened, and a
     * grey-white wash is laid over it, so a pane is lighter than what surrounds it and takes the colour of
     * what is behind it (a smoky pane over a dark scene, an orange one over a sunset). Dark glass is the
     * near-black pane, for whoever finds text hard to read on the light one.
     */
    var clear by mutableStateOf(true)

    /** The "Glass blur" setting, as a blur radius on the 160-pixel-wide copy: 2 light, 4 medium, 8 strong. */
    @Volatile
    var radius = 4

    /** True while live or on-demand video is drawn behind the UI. */
    var videoBehind by mutableStateOf(false)
        private set

    fun videoIsBehind(behind: Boolean) {
        videoBehind = behind
        if (!behind) clear(VIDEO) // a blurred frame of a picture that is gone would be a lie
    }

    /** When the last video frame was grabbed; an old one isn't worth starting from. */
    private var videoFrameAt = 0L

    fun dropStaleVideo() {
        if (System.currentTimeMillis() - videoFrameAt > 4000) clear(VIDEO)
    }

    /** Where the 1280×720 stage sits inside the window, in pixels. Written during layout. */
    var origin = Offset.Zero
    var stage = IntSize.Zero

    private var previous by mutableStateOf<ImageBitmap?>(null)
    private var current by mutableStateOf<ImageBitmap?>(null)
    private var owner: Any? = null
    private val mix = Animatable(1f)

    /** Cross-fades to a new blurred frame. [by] identifies who supplies frames, so a screen that is leaving can't wipe its successor's. */
    /**
     * [steady]: the change is spread evenly over the whole time rather than eased in and out. An eased
     * fade every few seconds is an event the eye catches (the pane "readjusting"); a pane that is always
     * drifting a little towards the picture behind it is just glass.
     */
    suspend fun show(by: Any, frame: Bitmap, fadeMillis: Int, steady: Boolean = false) {
        // A new reading takes over from the one still fading in.
        fading?.cancel()
        fading = coroutineContext[kotlinx.coroutines.Job]
        previous = if (owner === by) current else null
        owner = by
        if (by === VIDEO) videoFrameAt = System.currentTimeMillis()
        current = frame.asImageBitmap()
        if (!steady) {
            steadyOn = false
            mix.snapTo(0f)
            mix.animateTo(1f, tween(fadeMillis, easing = FastOutSlowInEasing))
            return
        }
        // The steady fade lasts until the next reading, so it never stops. Moved at every frame, it kept the
        // whole screen redrawing sixty times a second for a change too slow to see, which a weak TV stick
        // feels. It moves in small steps instead, on the ticks of the clock that already moves the background
        // (a dozen a second), so that one redraw serves both: each step a thirtieth of the way, a shift of
        // colour no eye can catch. With Motion off, it ticks by itself, ten times a second.
        mix.snapTo(1f)
        steadySeconds = fadeMillis / 1000f
        steadyFrom = time()
        steadyOn = true
        val start = android.os.SystemClock.uptimeMillis()
        while (true) {
            // Over by the clock's own time, not the wall's: the clock stands still while keys are pressed, and a fade
            // timed by the wall would then end with a jump.
            if (time() - steadyFrom >= steadySeconds + STEADY_STEP / 1000f) break
            // A clock that went away meanwhile (Motion switched off) must not hold the fade for ever.
            if (android.os.SystemClock.uptimeMillis() - start > 4L * fadeMillis + 60_000L) break
            delay(STEADY_STEP)
            if (clock == null && !keysBusy()) ownClock.floatValue += STEADY_STEP / 1000f
        }
        // Done: the panes stop following the clock until the next reading.
        steadyOn = false
    }

    /** True while the remote is in use (see AppState.keysBusy); set by TunerRoot. */
    var keysBusy: () -> Boolean = { false }

    private var fading: kotlinx.coroutines.Job? = null

    /**
     * The clock that moves everything that moves by itself (see TunerRoot), in seconds, while Motion is on:
     * a steady fade follows its ticks. Null with Motion off, when the fade keeps [ownClock].
     */
    var clock: androidx.compose.runtime.FloatState? = null
    private val ownClock = androidx.compose.runtime.mutableFloatStateOf(0f)
    private var steadyOn by mutableStateOf(false)
    private var steadyFrom = 0f
    private var steadySeconds = 1f
    private fun time(): Float = (clock ?: ownClock).floatValue

    /** How far the frame on show has come in: read while drawing, so a steady fade redraws only on the clock's ticks. */
    private fun progress(): Float = if (steadyOn) ((time() - steadyFrom) / steadySeconds).coerceIn(0f, 1f) else mix.value

    fun clear(by: Any) {
        if (owner !== by) return
        owner = null
        previous = null
        current = null
    }

    /**
     * Paints the panel background for a panel whose top-left corner is at [at] on the stage, then [wash] over it
     * (the pane's own lightness, see `surface`).
     */
    fun draw(scope: DrawScope, at: Offset, wash: Color = Color.Transparent) = with(scope) {
        val now = current
        // With nothing blurred to show: over the soft placeholder art a light tint already reads as
        // glass; over sharp video it has to be dark to stay readable.
        if (now == null || stage == IntSize.Zero) {
            // The tint and the wash are two flat colours: laid as one, they cost the graphics chip one pass over
            // the panel instead of two, for the same colour (a whole screen of it on Football's panel).
            drawRect(over(TINT.copy(alpha = if (videoBehind) (if (clear) PLAIN_CLEAR else PLAIN) else if (clear) ART_CLEAR else CLEAR), wash))
            return
        }
        val offset = IntOffset(-at.x.toInt(), -at.y.toInt())
        val before = previous
        val t = progress()
        // Over video the blurred frame is not opaque: a little of the live picture comes through a dark
        // veil. The frame is always a few seconds old, so on a cut the panel reacts at once (through
        // the bleed) and the blur then eases over to the new scene, instead of sitting on stale colours.
        // Either glass lets about a seventh of the live picture through its blurred copy of it.
        val solidity = if (!videoBehind) 1f else if (clear) SOLIDITY_CLEAR else SOLIDITY
        val veil = if (clear) VEIL_CLEAR else VEIL
        val plain = if (clear) PLAIN_CLEAR else PLAIN
        if (videoBehind) drawRect(TINT.copy(alpha = if (before == null) plain + (veil - plain) * t else veil))
        // Two translucent layers that add up to exactly `solidity` at every point of the cross-fade.
        val top = solidity * t
        if (before != null && t < 1f) drawImage(before, dstOffset = offset, dstSize = stage, alpha = solidity * (1 - t) / (1 - top), filterQuality = FilterQuality.Low)
        drawImage(now, dstOffset = offset, dstSize = stage, alpha = top, filterQuality = FilterQuality.Low)
        if (wash.alpha > 0f) drawRect(wash)
    }

    /** [top] laid over [under], as one colour: painting it once looks exactly like painting the two in turn. */
    private fun over(under: Color, top: Color): Color {
        val a = top.alpha + under.alpha * (1 - top.alpha)
        if (a <= 0f) return Color.Transparent
        fun mix(t: Float, u: Float) = ((t * top.alpha + u * under.alpha * (1 - top.alpha)) / a).coerceIn(0f, 1f)
        return Color(mix(top.red, under.red), mix(top.green, under.green), mix(top.blue, under.blue), a)
    }

    companion object {
        /** Owner token of the frames that come from the video. */
        val VIDEO = Any()
        private const val PLAIN = .8f
        /** Over the placeholder art: dark, clear glass. The art's colour comes through it darker but as saturated as it is. */
        private const val CLEAR = .38f
        // Together these let about 14 % of the live picture through: enough to register a cut at once,
        // not enough for an on-screen ticker behind a panel to fight with the panel's own text.
        private const val VEIL = .34f
        private const val SOLIDITY = .78f
        // The light pane: less of the live picture through it (a film's white-on-black credits stayed readable behind a panel's own text), under a lighter veil; over the menus' own art, hardly a tint.
        private const val PLAIN_CLEAR = .46f
        private const val VEIL_CLEAR = .22f
        private const val SOLIDITY_CLEAR = .93f
        private const val ART_CLEAR = .08f
        const val W = 160
        const val H = 90
        /** How often a steady fade moves (see [show]). */
        private const val STEADY_STEP = 100L
        // Near black and neutral: a tint with a colour of its own (it used to be a blue-grey) greys out whatever is behind it.
        private val TINT = Color(0xFF05070A)

        /** Two passes of a box blur, in place. On 14 400 pixels this takes about a millisecond. */
        fun blur(bitmap: Bitmap, radius: Int, clear: Boolean = false) {
            val w = bitmap.width
            val h = bitmap.height
            val src = IntArray(w * h)
            val dst = IntArray(w * h)
            bitmap.getPixels(src, 0, w, 0, 0, w, h)
            repeat(2) {
                boxPass(src, dst, w, h, radius, horizontal = true)
                boxPass(dst, src, w, h, radius, horizontal = false)
            }
            // Finish the look here, on 14 400 pixels, instead of on every panel on every frame:
            // boost the colours (saturate 175 %), then lay the dark tint over them.
            for (i in src.indices) {
                val p = src[i]
                var r = p shr 16 and 0xFF; var g = p shr 8 and 0xFF; var b = p and 0xFF
                val grey = (r * 54 + g * 183 + b * 19) shr 8
                r = (grey + (r - grey) * 7 / 4).coerceIn(0, 255); g = (grey + (g - grey) * 7 / 4).coerceIn(0, 255); b = (grey + (b - grey) * 7 / 4).coerceIn(0, 255)
                // The tint is heavier the brighter the picture is: dark and middling scenes keep more than half of
                // their light (the pane reads as glass, not as a dark box), while a bright pitch or snow is
                // held down to where white text still stands out on it.
                // (Light glass keeps nearly all of a dark scene and two fifths of a white one: seen on an all-white studio set, half left white text too faint.)
                val keep = if (clear) 226 - (grey * 122 shr 8) else 150 - (grey * 58 shr 8)
                r = r * keep shr 8; g = g * keep shr 8; b = b * keep shr 8
                src[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            bitmap.setPixels(src, 0, w, 0, 0, w, h)
        }

        /**
         * Moves [frame] only part of the way from [last] (what the panes show now) to what was just read:
         * [share] hundredths of it. With the steady fade, a change of scene then reaches the glass as a slow
         * drift of colour over a few seconds, with no moment at which it can be seen to happen.
         */
        fun settle(frame: Bitmap, last: Bitmap, share: Int) {
            if (frame.width != last.width || frame.height != last.height) return
            val n = frame.width * frame.height
            val a = IntArray(n)
            val b = IntArray(n)
            frame.getPixels(a, 0, frame.width, 0, 0, frame.width, frame.height)
            last.getPixels(b, 0, frame.width, 0, 0, frame.width, frame.height)
            val keep = 100 - share
            for (i in 0 until n) {
                val p = a[i]; val q = b[i]
                val r = ((p shr 16 and 0xFF) * share + (q shr 16 and 0xFF) * keep) / 100
                val g = ((p shr 8 and 0xFF) * share + (q shr 8 and 0xFF) * keep) / 100
                val bl = ((p and 0xFF) * share + (q and 0xFF) * keep) / 100
                a[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
            frame.setPixels(a, 0, frame.width, 0, 0, frame.width, frame.height)
        }

        private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
            val lines = if (horizontal) h else w
            val length = if (horizontal) w else h
            val window = 2 * r + 1
            for (line in 0 until lines) {
                var sr = 0; var sg = 0; var sb = 0
                fun at(i: Int): Int {
                    val c = i.coerceIn(0, length - 1)
                    return if (horizontal) src[line * w + c] else src[c * w + line]
                }
                for (i in -r..r) { val p = at(i); sr += p shr 16 and 0xFF; sg += p shr 8 and 0xFF; sb += p and 0xFF }
                for (i in 0 until length) {
                    val out = (0xFF shl 24) or ((sr / window) shl 16) or ((sg / window) shl 8) or (sb / window)
                    if (horizontal) dst[line * w + i] = out else dst[i * w + line] = out
                    val leaving = at(i - r)
                    val entering = at(i + r + 1)
                    sr += (entering shr 16 and 0xFF) - (leaving shr 16 and 0xFF)
                    sg += (entering shr 8 and 0xFF) - (leaving shr 8 and 0xFF)
                    sb += (entering and 0xFF) - (leaving and 0xFF)
                }
            }
        }

        /** A blurred thumbnail of a still image, cropped the way the page shows it (filling the screen, anchored to the top). */
        suspend fun still(context: Context, url: String, radius: Int, clear: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
            val request = ImageRequest.Builder(context).data(url).size(W * 2, H * 2).allowHardware(false).build()
            val source = (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap ?: return@withContext null
            val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val scale = maxOf(W.toFloat() / source.width, H.toFloat() / source.height)
            val w = source.width * scale
            Canvas(out).drawBitmap(source, null, RectF((W - w) / 2, 0f, (W + w) / 2, source.height * scale), Paint(Paint.FILTER_BITMAP_FLAG))
            blur(out, radius, clear)
            out
        }
    }
}

val LocalGlass = compositionLocalOf<Glass?> { null }

/**
 * Feeds [glass] with blurred frames of the video for as long as the calling coroutine runs (that is,
 * while a panel is over the picture). A grab stalls drawing for its duration, so one is only made
 * once the remote has been still for a while, then every [PERIOD] ms for as long as it stays still.
 *
 * The first one comes quickly ([QUIET_FIRST]): a panel that has just opened shouldn't sit plain. The
 * others wait until the remote has rested [QUIET], so that none lands between two presses of a key
 * the viewer is still pressing: while the focus moves the glass holds still, and drifts on after. On a
 * device where a grab is slow (a TV stick), [QUIET_SLOW]: the same look, read less often.
 */
suspend fun captureVideo(view: SurfaceView, glass: Glass, lastInput: () -> Long) {
    if (Build.VERSION.SDK_INT < 24) return
    val thread = HandlerThread("glass").apply { start() }
    val handler = Handler(thread.looper)
    val owner = Glass.VIDEO
    glass.dropStaleVideo()
    var lastGrab = 0L
    // Three buffers: the two on screen (cross-fading) and the one being filled.
    val pool = Array(3) { Bitmap.createBitmap(Glass.W, Glass.H, Bitmap.Config.ARGB_8888) }
    var grab: Bitmap? = null
    var shown: Bitmap? = null
    var n = 0
    var failures = 0
    var spent = 0L
    // How long a grab takes here, on average over the last few.
    var cost = 0L
    try {
        while (coroutineContext.isActive) {
            val quiet = if (shown == null) QUIET_FIRST else if (cost > SLOW_GRAB) QUIET_SLOW else QUIET
            val quietFor = System.currentTimeMillis() - lastInput()
            if (quietFor < quiet) { delay(quiet - quietFor + 10); continue }
            val sinceGrab = System.currentTimeMillis() - lastGrab
            if (sinceGrab < PERIOD) { delay(minOf(PERIOD - sinceGrab, 150L)); continue }
            val started = System.currentTimeMillis()
            lastGrab = started
            val stage = glass.stage
            if (view.width > 0 && view.height > 0 && stage.width > 0 && view.holder.surface.isValid) {
                // The picture may be letterboxed: grab it at its own shape, then place it on a black 16:9 frame.
                val gw = (Glass.W * view.width.toFloat() / stage.width).toInt().coerceIn(8, Glass.W)
                val gh = (Glass.H * view.height.toFloat() / stage.height).toInt().coerceIn(8, Glass.H)
                val g = grab?.takeIf { it.width == gw && it.height == gh } ?: Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888).also { grab = it }
                val frame = pool[n % pool.size]
                val ok = suspendCancellableCoroutine { cont ->
                    try {
                        PixelCopy.request(view, g, { result ->
                            if (result == PixelCopy.SUCCESS) {
                                frame.eraseColor(android.graphics.Color.BLACK)
                                Canvas(frame).drawBitmap(g, (Glass.W - gw) / 2f, (Glass.H - gh) / 2f, null)
                                Glass.blur(frame, glass.radius, glass.clear)
                                shown?.let { Glass.settle(frame, it, SHARE) }
                            }
                            if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS)
                        }, handler)
                    } catch (e: IllegalArgumentException) {
                        if (cont.isActive) cont.resume(false) // surface went away between the check and the call
                    }
                }
                if (ok) {
                    n++
                    failures = 0
                    val took = System.currentTimeMillis() - started
                    cost = if (cost == 0L) took else (cost * 3 + took) / 4
                    spent += took
                    if (n % 40 == 0) { android.util.Log.d("Glass", "video frame grab: ${spent / 40} ms on average"); spent = 0 }
                    // The first reading comes in quickly (there was only a plain tint); after that the glass never
                    // stops moving: each reading is faded in evenly over the whole time until the next one.
                    val first = shown == null
                    shown = frame
                    kotlinx.coroutines.CoroutineScope(coroutineContext).launch { glass.show(owner, frame, if (first) FIRST_FADE else (PERIOD - 100).toInt(), steady = !first) }
                } else if (++failures > 5) {
                    // Some TVs put video on a plane that can't be read back: give up, panels fall back to a plain tint.
                    android.util.Log.w("Glass", "this device can't read video frames back; panels use a plain tint")
                    glass.clear(owner)
                    return
                }
            }
        }
    } finally {
        // The last frame stays: reopening the OSD a moment later starts from glass, not from a blank panel.
        thread.quitSafely()
    }
}

private const val QUIET_FIRST = 400L
private const val QUIET = 1500L
private const val QUIET_SLOW = 3000L
/** A grab that takes longer than this, on average, makes the device a slow one (see [captureVideo]). */
private const val SLOW_GRAB = 80L
private const val PERIOD = 3000L
private const val FIRST_FADE = 500

/** How far, in hundredths, the glass moves towards each new reading of the picture. */
private const val SHARE = 62
