package com.perso.tuner.player

import com.perso.tuner.text.Lang
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackNamesTest {
    @After
    fun back() { Lang.choice = "" }

    @Test
    fun `the two codes that are not languages are named for what they are`() {
        Lang.choice = "fr"
        assertEquals("Audiodescription", TunerPlayer.languageLabel("qad"))
        assertEquals("Version originale", TunerPlayer.languageLabel("QAA"))
        Lang.choice = "en"
        assertEquals("Audio description", TunerPlayer.languageLabel("qad"))
        assertEquals("Original version", TunerPlayer.languageLabel("qaa"))
    }

    @Test
    fun `a language is given its own name for itself, and no name when the track doesn't say`() {
        assertEquals("français", TunerPlayer.languageLabel("fr"))
        assertEquals("English", TunerPlayer.languageLabel("en"))
        assertNull(TunerPlayer.languageLabel("und"))
        assertNull(TunerPlayer.languageLabel(null))
    }
}
