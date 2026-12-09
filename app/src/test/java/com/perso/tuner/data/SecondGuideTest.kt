package com.perso.tuner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.StringReader

class SecondGuideTest {

    @Test
    fun `a provider's name and a guide's name for one channel boil down to the same`() {
        assertEquals("tf1", guideName("TF1"))
        assertEquals("tf1", guideName("FR: TF1 4K HDR (Resolution Exc"))
        assertEquals("tf1", guideName("|FR| TF1 FHD"))
        assertEquals("tf1", guideName("VIP: TF1 ᴿᴬᵂ"))
        assertEquals("canal+sport", guideName("VIP: CANAL+ SPORT ᴴᴰ"))
        assertEquals("13emerue", guideName("PRIME: 13EME RUE ᴿᴬᵂ"))
        assertEquals("france2", guideName("FRANCE 2 4K"))
        assertEquals(guideName("France 2"), guideName("FRANCE 2 HEVC"))
        assertEquals(guideName("Paris Première"), guideName("PARIS PREMIERE HD"))
        assertEquals(guideName("BFM TV"), guideName("BFMTV"))
        assertEquals(guideName("Canal+ Sport"), guideName("CANAL+ SPORT FHD BKP"))
        assertEquals("france2", guideNameOfId("France2.fr"))
        assertEquals("france2", guideNameOfId("France.2..fr"))
    }

    @Test
    fun `different channels stay different`() {
        assertNotEquals(guideName("Canal+ Sport"), guideName("Canal Sport"))
        assertNotEquals(guideName("RMC Sport 1"), guideName("RMC Sport 2"))
        assertNotEquals(guideName("M6"), guideName("M6 Music"))
        // A channel called after its quality keeps a name.
        assertEquals("ultra", guideName("ULTRA HD 4K"))
    }

    private val guide = """<?xml version="1.0" encoding="UTF-8"?>
        <tv>
          <channel id="TF1.fr"><display-name>TF1</display-name><icon src="http://x/tf1.png"/></channel>
          <channel id="C8.fr"><display-name>C8</display-name></channel>
          <channel id="ParisPremiere.fr"><display-name lang="fr">Paris Première</display-name></channel>
          <programme start="20261208190000 +0100" stop="20261208200000 +0100" channel="TF1.fr"><title>Avant</title></programme>
          <programme start="20261208200000 +0100" stop="20261208204500 +0100" channel="TF1.fr"><title>JT 20h</title><desc>Le journal</desc></programme>
          <programme start="20261208200000 +0100" stop="20261208210000 +0100" channel="C8.fr"><title>Pas demandé</title></programme>
          <programme start="20261208210000 +0100" stop="20261208230000 +0100" channel="ParisPremiere.fr"><title>Film</title></programme>
          <programme start="20261208210000 +0100" stop="20261208230000 +0100" channel="France.2..fr"><title>Sans déclaration</title></programme>
        </tv>"""

    private fun parser() = KXmlParser().apply { setInput(StringReader(guide)) }

    @Test
    fun `the guide's channels are listed by name`() {
        assertEquals(setOf("tf1", "c8", "parispremiere"), xmlTvChannelNames(parser()))
    }

    @Test
    fun `programmes are found by the channel's name, or by its id when the guide declares nothing`() {
        val from = parseXmlTvTime("20261208193000 +0100")!!
        val to = parseXmlTvTime("20261209000000 +0100")!!
        val found = ArrayList<Pair<String, String>>()
        parseXmlTvByName(parser(), setOf("tf1", "parispremiere", "france2", "arte"), from, to) { name, _, _, title, _ -> found += name to title }
        assertEquals(listOf("tf1" to "Avant", "tf1" to "JT 20h", "parispremiere" to "Film", "france2" to "Sans déclaration"), found)
    }
}
