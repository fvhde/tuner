package com.perso.tuner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsersTest {
    @Test
    fun `titles lose the tags providers append`() {
        assertEquals(Title("The Gallerist", listOf("MULTI", "FHD"), "2026"), parseTitle("The Gallerist (MULTI) FHD 2026"))
        // Tags put first between pipes are tags too; a first word between pipes that isn't one is left alone.
        assertEquals(Title("Avengers: Endgame", listOf("MULTI", "IMAX", "UHD"), "2019"), parseTitle("|IMAX UHD| Avengers: Endgame (MULTI) 2019"))
        assertEquals("|Rec| 3", parseTitle("|Rec| 3").name)
        assertEquals(Title("Warm Bodies", listOf("DOLBY VISION"), "2013"), parseTitle("Warm Bodies - 2013 [DOLBY VISION]"))
        assertEquals(Title("Orgueil et Préjugés", listOf("MULTI", "FHD"), "2025"), parseTitle("Orgueil et Préjugés (2025) (MULTI) FHD"))
        assertEquals(Title("Young Sherlock", listOf("4K", "HDR10+"), null), parseTitle("Young Sherlock (4K) HDR10 PLUS"))
    }

    @Test
    fun `titles that are or contain a year are left alone`() {
        assertEquals("Blade Runner 2049", parseTitle("Blade Runner 2049 (MULTI) FHD 2017").name)
        assertEquals("2017", parseTitle("Blade Runner 2049 (MULTI) FHD 2017").year)
        assertEquals("Wonder Woman 1984", parseTitle("Wonder Woman 1984 (FR) FHD 2020").name)
        assertEquals("1917", parseTitle("1917").name)
        assertEquals("Plain Title", parseTitle("Plain Title").name)
    }

    @Test
    fun `channel and folder names lose their pipes`() {
        assertEquals("TF1 HD", channelName("|FR| TF1 HD"))
        assertEquals("LIGUE 1+ FRANCE · DAZN · MAGNUS TV", tidyName("LIGUE 1+ FRANCE | DAZN| MAGNUS TV"))
        assertEquals("Plain", channelName("Plain"))
    }

    @Test
    fun `episode titles keep only the episode's own name`() {
        assertEquals("The Ledger", episodeTitle("Some Show (FR) FHD - S01E03 - The Ledger", 3))
        assertEquals("Episode 3", episodeTitle("Some Show - S01E03", 3))
        assertEquals("Pilot", episodeTitle("Pilot", 1))
    }

    @Test
    fun `server addresses are reduced to scheme host and port`() {
        assertEquals("http://tv.example.net:8080", normalizeServer("tv.example.net:8080/player_api.php?username=a"))
        assertEquals("http://example.org", normalizeServer(" http://example.org/ "))
        assertEquals("https://example.org", normalizeServer("https://example.org:443/c/"))
        assertNull(normalizeServer("   "))
    }

    @Test
    fun `m3u entries carry their attributes and skip nothing`() {
        val text = """
            #EXTM3U url-tvg="http://guide.example/epg.xml.gz"
            #EXTINF:-1 tvg-id="one.uk" tvg-chno="7" tvg-logo="http://logo/1.png" group-title="News, UK",Channel One, live
            http://host/live/u/p/1.ts
            #EXTINF:-1,Bare Channel
            #EXTGRP:Extras
            http://host/live/u/p/2
        """.trimIndent()
        val entries = ArrayList<M3uEntry>()
        val epg = parseM3u(text.reader().buffered()) { entries += it }
        assertEquals("http://guide.example/epg.xml.gz", epg)
        assertEquals(2, entries.size)
        assertEquals(M3uEntry("Channel One, live", "http://host/live/u/p/1.ts", "one.uk", "http://logo/1.png", "News, UK", 7), entries[0])
        assertEquals(M3uEntry("Bare Channel", "http://host/live/u/p/2", null, null, "Extras", null), entries[1])
    }

    @Test
    fun `movies and episodes in a playlist are not live channels`() {
        assertTrue(isVodUrl("http://host/movie/u/p/12.mkv"))
        assertTrue(isVodUrl("http://host/series/u/p/12.mp4?token=1"))
        assertFalse(isVodUrl("http://host/live/u/p/12.ts"))
        assertFalse(isVodUrl("http://host/u/p/12"))
    }

    @Test
    fun `xmltv times honour their offset`() {
        assertEquals(1_796_416_200_000L, parseXmlTvTime("20261204203000 +0000"))
        assertEquals(1_796_416_200_000L, parseXmlTvTime("20261204213000 +0100"))
        assertEquals(1_796_416_200_000L, parseXmlTvTime("20261204203000"))
        assertNull(parseXmlTvTime("soon"))
    }

    @Test
    fun `overlapping guide entries are flattened`() {
        fun p(start: Int, end: Int, title: String) = Prog(start * 60_000L, end * 60_000L, title, null)
        val out = listOf(p(0, 60, "A"), p(0, 60, "A again"), p(30, 90, "B"), p(58, 61, "sliver"), p(90, 120, "C")).withoutOverlaps()
        assertEquals(listOf("A", "B", "C"), out.map { it.title })
        assertEquals(60 * 60_000L, out[1].start)
    }

    @Test
    fun `guide text is base64 unless it plainly is not`() {
        val decode: (String) -> ByteArray? = { runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull() }
        assertEquals("Journal de 20h", decodeEpgText("Sm91cm5hbCBkZSAyMGg=", decode))
        assertEquals("Plain title!", decodeEpgText("Plain title!", decode))
        assertNull(decodeEpgText("", decode))
    }

    @Test
    fun `durations come as seconds, a clock or minutes`() {
        assertEquals(5406, durationOf(5406, "01:30:06"))
        assertEquals(5406, durationOf(null, "01:30:06"))
        assertEquals(6300, durationOf(0, "105 min"))
        assertEquals(0, durationOf(null, null))
    }
}
