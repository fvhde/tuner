package com.perso.tuner.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PaletteTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun apart(a: Float, b: Float) = minOf(abs(a - b), 360f - abs(a - b))

    @Test
    fun `a crest's colour is the vivid one, whatever white, black and transparency surround it`() {
        val red = rgb(214, 30, 40)
        val crest = IntArray(400) { i -> when { i < 120 -> red; i < 220 -> rgb(255, 255, 255); i < 300 -> rgb(10, 10, 10); else -> 0 } }
        val hues = dominantHues(crest)
        assertNotNull(hues)
        // Red sits near 25 degrees on the OKLCH wheel.
        assertTrue("was ${hues!!.main}", apart(hues.main, 25f) < 12f)
        assertNull(hues.second)
    }

    @Test
    fun `two colours that stand apart are both found, the larger first`() {
        val blue = rgb(20, 60, 200)
        val yellow = rgb(250, 210, 20)
        val hues = dominantHues(IntArray(300) { if (it < 180) blue else yellow })!!
        assertTrue("was ${hues.main}", apart(hues.main, 265f) < 15f)
        assertNotNull(hues.second)
        assertTrue("was ${hues.second}", apart(hues.second!!, 95f) < 20f)
    }

    @Test
    fun `a black and white picture has no colour to give`() {
        assertNull(dominantHues(IntArray(200) { if (it % 2 == 0) rgb(250, 250, 250) else rgb(20, 20, 20) }))
        assertNull(dominantHues(IntArray(50)))
        // A speck of colour on a grey picture isn't its colour.
        assertNull(dominantHues(IntArray(1000) { if (it < 20) rgb(255, 0, 0) else rgb(128, 128, 128) }))
        assertEquals(Tones(10f), Tones(10f, null))
    }
}
