package com.perso.tuner.player

import kotlin.math.abs
import kotlin.math.roundToInt

/** The rhythms video is made in, in pictures a second. */
private val STANDARD_RATES = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 48f, 50f, 59.94f, 60f, 100f, 119.88f, 120f)

/** [rate] as the standard rhythm it is a measurement of (25.003 → 25); itself when it is none of them. */
fun standardRate(rate: Float): Float = STANDARD_RATES.minByOrNull { abs(it - rate) }?.takeIf { abs(it - rate) / it < 0.004f } ?: rate

/**
 * True when a screen refreshing [hz] times a second shows video of [rate] pictures a second evenly: each
 * picture stays up for the same whole number of refreshes (25 on 50, 24 on 120). A hair's difference is let
 * through (23.976 on 24, 59.94 on 60): one repeated picture every half minute is not worth a change of mode.
 */
fun showsEvenly(hz: Float, rate: Float): Boolean {
    if (hz <= 0f || rate <= 0f) return false
    val times = (hz / rate).roundToInt()
    return times in 1..5 && abs(hz - times * rate) / hz < 0.003f
}

/**
 * The refresh rate to switch a screen to for video of [rate] pictures a second, out of those it [offered];
 * null to leave it as it is, because [current] already shows that video evenly or nothing on offer would.
 * French TV (25 or 50 a second) on a screen running at 60 judders on every camera pan; at 50 it doesn't.
 * Of several that fit, the fastest up to 60 is taken (the menus drawn over the picture stay smooth), else the slowest above.
 */
fun refreshRateFor(rate: Float, current: Float, offered: List<Float>): Float? {
    if (rate <= 0f || showsEvenly(current, rate)) return null
    val fits = offered.filter { showsEvenly(it, rate) }
    return fits.filter { it <= 60.5f }.maxOrNull() ?: fits.minOrNull()
}
