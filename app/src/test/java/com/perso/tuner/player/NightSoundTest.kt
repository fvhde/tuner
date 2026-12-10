package com.perso.tuner.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10

class NightSoundTest {
    private fun db(x: Float) = 20 * log10(x)

    @Test
    fun `quiet passages are lifted, loud ones held down`() {
        // A whisper at -40 dB comes out 9 dB louder; a bang at full scale comes out well under where it went in.
        assertEquals(9f, db(NightSound.gainFor(0.01f)), 0.2f)
        assertTrue(NightSound.gainFor(1f) < 0.5f)
        // Above the threshold, 3 dB more in is 1 dB more out.
        val out1 = db(0.25f * NightSound.gainFor(0.25f))
        val out2 = db(0.5f * NightSound.gainFor(0.5f))
        assertEquals(2f, out2 - out1, 0.1f)
    }

    @Test
    fun `nothing goes over full scale`() {
        assertEquals(0.5f, NightSound.ceiling(0.5f), 0f)
        for (s in listOf(0.95f, 1.2f, 3f, -1.5f, -40f)) assertTrue(kotlin.math.abs(NightSound.ceiling(s)) <= 1f)
        assertTrue(NightSound.ceiling(-2f) < 0f)
    }
}
