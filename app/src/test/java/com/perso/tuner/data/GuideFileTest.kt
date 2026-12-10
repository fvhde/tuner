package com.perso.tuner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.zip.GZIPOutputStream

/** The provider's whole guide, read fast: [scanProgrammes] and what is built on it for Search and for "Tonight". */
class GuideFileTest {
    private val hour = 3600_000L
    private val now = parseXmlTvTime("20261210140000 +0100")!!

    /** A stream that gives its bytes a few at a time, as a slow download or a gzip stream does. */
    private class Trickle(private val data: ByteArray, private val step: Int) : InputStream() {
        private var at = 0
        override fun read(): Int = if (at < data.size) data[at++].toInt() and 0xFF else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (at >= data.size) return -1
            val n = minOf(len, step, data.size - at)
            System.arraycopy(data, at, b, off, n)
            at += n
            return n
        }
    }

    private fun channel(key: String, name: String, guideId: String, num: Int = 1) = Channel(key, num, name, null, guideId, "cat", null, null, num)

    private fun find(xml: String, needle: String, channels: List<Channel>, limit: Int = 8): List<FoundProgramme> {
        val byId = HashMap<String, Channel>()
        channels.forEach { c -> if (c.epgId!! !in byId) byId[c.epgId!!] = c }
        return findProgrammes(ByteArrayInputStream(xml.toByteArray()), byId, needle, now, now + 48 * hour, limit)
    }

    private val tf1 = channel("1", "TF1 HD", "TF1.fr", 1)
    private val france2 = channel("2", "France 2", "France2.fr", 2)
    private val equipe = channel("21", "L'Equipe", "LEquipe.fr", 21)
    private val m6 = channel("6", "M6", "M6.fr", 6)

    private val guide = """<?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv generator-info-name="test">
          <channel id="TF1.fr"><display-name>TF1</display-name></channel>
          <channel id="LEquipe.fr"><display-name>L'Équipe</display-name></channel>
          <programme start="20261210130000 +0100" stop="20261210150000 +0100" channel="TF1.fr"><title lang="fr">Les feux de l'amour</title><desc lang="fr">Un feuilleton.</desc></programme>
          <programme start="20261210150000 +0100" stop="20261210160000 +0100" channel="TF1.fr">
            <title lang="fr">Téléfilm &amp; compagnie</title>
            <sub-title>Un titre qui n'en est pas un : équipe</sub-title>
          </programme>
          <programme start="20261210210500 +0100" stop="20261210230000 +0100" channel="TF1.fr"><title>Koh-Lanta</title><desc>Les aventuriers &lt;de&gt; l&apos;île.</desc></programme>
          <programme channel="LEquipe.fr" stop="20261210234500 +0100" start="20261210224500 +0100"><title>L&#39;Équipe du soir</title></programme>
          <programme start='20261211194500 +0100' stop='20261211205000 +0100' channel='LEquipe.fr'><title><![CDATA[L'Équipe de Greg & Cie]]></title></programme>
          <programme start="20261211205000 +0100" stop="20261211230000 +0100" channel="M6.fr"><title>Le Meilleur Pâtissier</title></programme>
          <programme start="20261209205000 +0100" stop="20261209230000 +0100" channel="M6.fr"><title>Hier soir, équipe de nuit</title></programme>
          <programme start="20261213205000 +0100" stop="20261213230000 +0100" channel="M6.fr"><title>Dans trois jours, équipe de jour</title></programme>
          <programme start="20261210200000 +0100" stop="20261210210000 +0100" channel="Hidden.fr"><title>Équipe cachée</title></programme>
          <programme start="20261210160000 +0100" stop="20261210170000 +0100" channel="TF1.fr"/>
        </tv>
    """.trimIndent()

    @Test
    fun `a time read from the bytes is the time the parser reads`() {
        val values = listOf(
            "20261204203000 +0100", "20261204203000 -0500", "20261204203000", "202612042030", "20260229120000 +0000", "20240229235959 +0530",
            "  20261204203000 +0100 ", "20261231235959 +1400", "19991231235959 -1200", "20270101000000 Z", "2026120420300 +0100",
            "20261204", "", "soon", "2026-12-04 20:30",
        )
        for (v in values) {
            val bytes = "xx$v\"".toByteArray()
            assertEquals(v, parseXmlTvTime(v) ?: NO_TIME, xmlTvMillis(bytes, 2, 2 + v.toByteArray().size))
        }
    }

    @Test
    fun `titles are compared without accents, capitals or punctuation`() {
        assertEquals("l equipe du soir", foldGuideTitle("L'Équipe du soir"))
        assertEquals("n oubliez pas les paroles", foldGuideTitle("N’oubliez pas les paroles !"))
        assertEquals("coeur de foret", foldGuideTitle("  CŒUR de forêt…"))
        assertEquals("c a vous la suite", foldGuideTitle("C à vous, la suite"))
        assertEquals("20h30 le dimanche", foldGuideTitle("20h30 – le dimanche"))
        // An accent written as a character of its own, as some files have it.
        assertEquals("equipe", foldGuideTitle("Équipe"))
        assertEquals("", foldGuideTitle(" - ! "))
    }

    @Test
    fun `a search finds a title whatever its accents and says where and when it is on`() {
        val found = find(guide, "equipe", listOf(tf1, equipe, m6))
        // Not the sub-title, not last night's, not the one in three days, not the channel that isn't listed.
        assertEquals(listOf("L'Équipe du soir", "L'Équipe de Greg & Cie"), found.map { it.title })
        assertEquals(listOf(equipe, equipe), found.map { it.channel })
        assertEquals(parseXmlTvTime("20261210224500 +0100"), found[0].start)
        assertEquals(parseXmlTvTime("20261210234500 +0100"), found[0].end)
        assertEquals(found, find(guide, "ÉQUIPE", listOf(tf1, equipe, m6)))
        assertEquals(listOf("L'Équipe du soir"), find(guide, "l equipe du", listOf(tf1, equipe, m6)).map { it.title })
        assertEquals(listOf("Téléfilm & compagnie"), find(guide, "telefilm & comp", listOf(tf1)).map { it.title })
        assertEquals(listOf("Le Meilleur Pâtissier"), find(guide, "patissier", listOf(tf1, equipe, m6)).map { it.title })
        assertEquals(emptyList<FoundProgramme>(), find(guide, "introuvable", listOf(tf1, equipe, m6)))
        assertEquals(emptyList<FoundProgramme>(), find(guide, " ' ", listOf(tf1, equipe, m6)))
    }

    @Test
    fun `what is on now comes first, then the soonest, and no more than asked`() {
        val xml = """<tv>
            <programme start="20261211210000 +0100" stop="20261211220000 +0100" channel="M6.fr"><title>Journal de demain</title></programme>
            <programme start="20261210200000 +0100" stop="20261210204500 +0100" channel="France2.fr"><title>Journal de 20 heures</title></programme>
            <programme start="20261210133000 +0100" stop="20261210143000 +0100" channel="M6.fr"><title>Le journal en cours</title></programme>
            <programme start="20261210130000 +0100" stop="20261210141500 +0100" channel="TF1.fr"><title>Journal de 13 heures</title></programme>
            <programme start="20261210120000 +0100" stop="20261210140000 +0100" channel="France2.fr"><title>Journal fini à l'instant</title></programme>
        </tv>"""
        val all = listOf(tf1, france2, m6)
        assertEquals(listOf("Journal de 13 heures", "Le journal en cours", "Journal de 20 heures", "Journal de demain"), find(xml, "journal", all).map { it.title })
        assertEquals(listOf("Journal de 13 heures", "Le journal en cours", "Journal de 20 heures"), find(xml, "journal", all, limit = 3).map { it.title })
    }

    @Test
    fun `a programme shown again, or on two qualities of a channel, is one answer`() {
        val xml = """<tv>
            <programme start="20261211190000 +0100" stop="20261211200000 +0100" channel="TF1.fr"><title>Demain nous appartient</title></programme>
            <programme start="20261210190000 +0100" stop="20261210200000 +0100" channel="TF1.fr"><title>Demain nous appartient</title></programme>
            <programme start="20261210190000 +0100" stop="20261210200000 +0100" channel="TF1UHD.fr"><title>Demain nous appartient</title></programme>
            <programme start="20261210190000 +0100" stop="20261210200000 +0100" channel="M6.fr"><title>Demain nous appartient</title></programme>
        </tv>"""
        val found = find(xml, "demain nous", listOf(tf1, channel("101", "FR: TF1 4K", "TF1UHD.fr", 101), m6))
        assertEquals(listOf(tf1 to "20261210190000 +0100", m6 to "20261210190000 +0100"), found.map { f -> f.channel to "20261210190000 +0100".takeIf { parseXmlTvTime(it) == f.start } })
    }

    @Test
    fun `the guide of a channel is read with its descriptions`() {
        val read = readProgrammes(ByteArrayInputStream(guide.toByteArray()), setOf("TF1.fr", "LEquipe.fr"), now - 3 * hour, now + 48 * hour)
        assertEquals(setOf("TF1.fr", "LEquipe.fr"), read.keys)
        val first = read.getValue("TF1.fr")
        assertEquals(listOf("Les feux de l'amour", "Téléfilm & compagnie", "No title", "Koh-Lanta"), first.map { it.title })
        assertEquals(listOf("Un feuilleton.", null, null, "Les aventuriers <de> l'île."), first.map { it.desc })
        assertEquals(listOf("L'Équipe du soir", "L'Équipe de Greg & Cie"), read.getValue("LEquipe.fr").map { it.title })
    }

    /** A guide like the real ones: many channels, programmes of every length, texts with everything in them. */
    private fun bigGuide(channels: Int, each: Int): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<tv>\n")
        for (c in 0 until channels) append("<channel id=\"ch$c.fr\"><display-name>Chaîne $c</display-name></channel>\n")
        val texts = listOf("Journal", "L'Équipe du soir", "Série &amp; film", "Météo", "Ça commence aujourd&#39;hui", "العربية", "Émission 😀 spéciale")
        for (c in 0 until channels) {
            var t = now - 30 * hour
            for (p in 0 until each) {
                val length = (20 + (c * 7 + p * 13) % 100) * 60_000L
                fun stamp(ms: Long) = java.text.SimpleDateFormat("yyyyMMddHHmmss Z", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone(if (c % 2 == 0) "Europe/Paris" else "UTC") }.format(java.util.Date(ms))
                append("<programme start=\"${stamp(t)}\" stop=\"${stamp(t + length)}\" channel=\"ch$c.fr\">")
                append(if (p % 5 == 0) "\n  " else "").append("<title lang=\"fr\">${texts[(c + p) % texts.size]} $p</title>")
                if (p % 3 != 0) append("<desc lang=\"fr\">Description de l'émission $p, avec un &lt;signe&gt; et \"des guillemets\". ${"Bla ".repeat((c + p) % 40)}</desc>")
                append("<category>Divers</category></programme>\n")
                t += length
            }
        }
        append("</tv>\n")
    }

    private fun withPullParser(xml: String, ids: Set<String>, from: Long, to: Long): Map<String, List<Prog>> {
        val out = HashMap<String, ArrayList<Prog>>()
        val parser = KXmlParser()
        parser.setInput(ByteArrayInputStream(xml.toByteArray()), null)
        parseXmlTv(parser, ids, from, to) { id, start, end, title, desc -> out.getOrPut(id) { ArrayList() } += Prog(start, end, title, desc) }
        out.values.forEach { list -> list.sortBy { it.start } }
        return out
    }

    @Test
    fun `the fast reading gives what the XML parser gives, however the bytes arrive`() {
        val xml = bigGuide(channels = 30, each = 80)
        val ids = setOf("ch0.fr", "ch3.fr", "ch7.fr", "ch23.fr", "absent.fr")
        val expected = withPullParser(xml, ids, now - 3 * hour, now + 36 * hour)
        assertTrue(expected.values.sumOf { it.size } > 50)
        val bytes = xml.toByteArray()
        assertTrue("the sample must be longer than the scan's buffer", bytes.size > 400_000)
        for (step in listOf(1, 7, 1000, 65_536, Int.MAX_VALUE)) {
            assertEquals("bytes arriving $step at a time", expected, readProgrammes(Trickle(bytes, step), ids, now - 3 * hour, now + 36 * hour))
        }
    }

    @Test
    fun `a gzipped guide, a one-byte encoding and a file cut short are read too`() {
        val zipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(guide.toByteArray()) } }.toByteArray()
        val fromZip = findProgrammes(maybeGunzip(ByteArrayInputStream(zipped)), mapOf("LEquipe.fr" to equipe), "equipe", now, now + 48 * hour, 8)
        assertEquals(listOf("L'Équipe du soir", "L'Équipe de Greg & Cie"), fromZip.map { it.title })

        val latin = "<?xml version='1.0' encoding='ISO-8859-1'?><tv><programme start=\"20261210210000 +0100\" stop=\"20261210220000 +0100\" channel=\"M6.fr\"><title>Scènes de ménages</title></programme></tv>"
        val fromLatin = findProgrammes(ByteArrayInputStream(latin.toByteArray(Charsets.ISO_8859_1)), mapOf("M6.fr" to m6), "scenes de menages", now, now + 48 * hour, 8)
        assertEquals(listOf("Scènes de ménages"), fromLatin.map { it.title })

        // The download stopped in the middle of the last programme wanted: the ones before it are there.
        val cut = guide.substring(0, guide.indexOf("de Greg"))
        assertEquals(listOf("L'Équipe du soir"), find(cut, "equipe", listOf(equipe)).map { it.title })
    }

    @Test
    fun `a programme longer than the buffer is read whole, and a scan can be stopped`() {
        val long = "x".repeat(300_000)
        val xml = "<tv><programme start=\"20261210210000 +0100\" stop=\"20261210220000 +0100\" channel=\"M6.fr\"><desc>$long</desc><title>Après un long texte</title></programme>" +
            "<programme start=\"20261210220000 +0100\" stop=\"20261210230000 +0100\" channel=\"M6.fr\"><title>Et la suite</title></programme></tv>"
        val read = readProgrammes(Trickle(xml.toByteArray(), 5000), setOf("M6.fr"), now, now + 48 * hour).getValue("M6.fr")
        assertEquals(listOf("Après un long texte", "Et la suite"), read.map { it.title })
        assertEquals(300_000, read[0].desc!!.length)

        var asked = 0
        try {
            readProgrammes(Trickle(bigGuide(30, 80).toByteArray(), 65_536), setOf("ch23.fr"), now, now + 48 * hour) { ++asked < 3 }
            fail("the scan went on after it was told to stop")
        } catch (e: CancellationException) {
            assertEquals(3, asked)
        }
    }

    @Test
    fun `a programme is turned away by its time before its channel is even looked at`() {
        val seen = ArrayList<String>()
        var handed = 0
        scanProgrammes(ByteArrayInputStream(guide.toByteArray()), now, now + 48 * hour, { seen += it; it == "TF1.fr" }) { b ->
            handed++
            assertEquals("TF1.fr", b.channel)
            assertFalse(b.titleHas("equipe"))
        }
        // Last night's and the one in three days never reach the channel test; each channel is asked about once in a row.
        assertEquals(listOf("TF1.fr", "LEquipe.fr", "M6.fr", "Hidden.fr", "TF1.fr"), seen)
        assertEquals(4, handed)
        assertNull(readProgrammes(ByteArrayInputStream(guide.toByteArray()), setOf("M6.fr"), now + 60 * hour, now + 70 * hour)["M6.fr"])
    }
}
