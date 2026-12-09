package com.perso.tuner.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RefreshRateTest {
    private val tv = listOf(24f, 25f, 30f, 50f, 60f)

    @Test
    fun `French TV moves a 60 Hz screen to 50`() {
        assertEquals(50f, refreshRateFor(25f, 60f, tv))
        assertEquals(50f, refreshRateFor(50f, 60f, tv))
    }

    @Test
    fun `a screen already in step is left alone`() {
        assertNull(refreshRateFor(50f, 50f, tv))
        assertNull(refreshRateFor(25f, 50f, tv))
        assertNull(refreshRateFor(30f, 60f, tv))
        assertNull(refreshRateFor(59.94f, 60f, tv))
        assertNull(refreshRateFor(24f, 120f, listOf(60f, 120f)))
    }

    @Test
    fun `a film gets 24 when the screen has nothing faster that fits`() {
        assertEquals(24f, refreshRateFor(23.976f, 60f, tv))
        assertEquals(24f, refreshRateFor(24f, 50f, tv))
        assertEquals(120f, refreshRateFor(24f, 60f, listOf(60f, 90f, 120f)))
    }

    @Test
    fun `coming back from 50 to a 30 a second stream`() {
        assertEquals(60f, refreshRateFor(30f, 50f, tv))
        assertEquals(60f, refreshRateFor(29.97f, 50f, tv))
    }

    @Test
    fun `a screen with one rhythm is never asked to change`() {
        assertNull(refreshRateFor(25f, 60f, listOf(60f)))
        assertNull(refreshRateFor(0f, 60f, tv))
    }

    @Test
    fun `what fits and what doesn't`() {
        assertTrue(showsEvenly(50f, 25f))
        assertTrue(showsEvenly(60f, 59.94f))
        assertFalse(showsEvenly(60f, 25f))
        assertFalse(showsEvenly(60f, 50f))
        assertFalse(showsEvenly(60f, 24f))
    }

    @Test
    fun `a measured rate is read as the standard one it stands for`() {
        assertEquals(25f, standardRate(25.004f))
        assertEquals(50f, standardRate(49.97f))
        assertEquals(23.976f, standardRate(23.98f))
        assertEquals(59.94f, standardRate(59.93f))
        assertEquals(15f, standardRate(15f))
    }
}
