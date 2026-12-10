package com.perso.tuner.text

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class LangTest {
    @After
    fun back() { Lang.choice = "" }

    @Test
    fun `a place in a table is said the way each language says it`() {
        Lang.choice = "en"
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd"), listOf(1, 2, 3, 4, 11, 12, 13, 21, 22).map(::ordinal))
        Lang.choice = "fr"
        assertEquals(listOf("1re", "2e", "18e"), listOf(1, 2, 18).map(::ordinal))
    }

    @Test
    fun `counts take the singular the way each language does`() {
        Lang.choice = "en"
        assertEquals(listOf("0 channels", "1 channel", "2 channels"), listOf(0, 1, 2).map { plural(it, "%d channel", "%d channels") })
        Lang.choice = "fr"
        assertEquals(listOf("0 chaîne", "1 chaîne", "2 chaînes"), listOf(0, 1, 2).map { plural(it, "%d channel", "%d channels") })
    }
}
