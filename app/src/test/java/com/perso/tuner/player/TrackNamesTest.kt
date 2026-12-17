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

    @Test
    fun `a language written with its family or in three letters is named all the same`() {
        // As ExoPlayer writes Croatian, Serbian and Bosnian: Serbo-Croatian, then the language.
        assertEquals("hrvatski", TunerPlayer.languageLabel("hbs-hrv"))
        assertEquals("српски", TunerPlayer.languageLabel("hbs-srp"))
        assertEquals("hrvatski", TunerPlayer.languageLabel("hrv"))
        assertEquals("français", TunerPlayer.languageLabel("fra"))
        // A region after the language.
        assertEquals("português", TunerPlayer.languageLabel("pt-br"))
        // Unknown: the code as it came.
        assertEquals("xyz-abc", TunerPlayer.languageLabel("xyz-abc"))
    }
}
