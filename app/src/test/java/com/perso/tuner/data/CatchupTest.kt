package com.perso.tuner.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.StringReader
import java.util.TimeZone

/** Catch-up asked of any provider: the two Xtream forms, the M3U conventions, and what an archive keeps. */
class CatchupTest {
    private val madrid = TimeZone.getTimeZone("Europe/Madrid")
    private val utc = TimeZone.getTimeZone("UTC")
    private val xtream = Playlist(Playlist.XTREAM, server = "http://host:8080/", user = "u", pass = "p")

    /** 17 December 2026, 13:20 UTC (14:20 in Madrid). */
    private val start = 1_797_513_600_000L

    private fun channel(archive: Boolean = true, days: Int = 7, url: String? = null, catchup: String? = null) =
        Channel("x:42", 1, "Sport", null, null, "live:1", 42, url, 0, archive = archive, archiveDays = days, catchup = catchup)

    @Test
    fun `an Xtream server is asked in its own time zone, the form that worked first`() {
        val urls = Catchup.urls(xtream, channel(), start, 90, madrid, form = "")
        assertEquals(listOf(Catchup.PATH, Catchup.PHP), urls.map { it.form })
        assertEquals("http://host:8080/timeshift/u/p/90/2026-12-17:14-20/42.ts", urls[0].url)
        assertEquals("http://host:8080/streaming/timeshift.php?username=u&password=p&stream=42&start=2026-12-17%3A14-20&duration=90", urls[1].url)
        // Once the second form is known to be the one, it comes first.
        assertEquals(Catchup.PHP, Catchup.urls(xtream, channel(), start, 90, madrid, form = Catchup.PHP).first().form)
        // When nothing worked, nothing is offered, nor for a channel without an archive.
        assertTrue(Catchup.urls(xtream, channel(), start, 90, madrid, form = Catchup.NONE).isEmpty())
        assertTrue(Catchup.urls(xtream, channel(archive = false), start, 90, madrid, form = "").isEmpty())
    }

    @Test
    fun `the server's zone is the one it names when its clock agrees, else the offset its clock shows`() {
        // 17 December 2026 13:20 UTC: 14:20 in Madrid.
        val utcSeconds = start / 1000
        assertEquals("Europe/Madrid", Catchup.serverZone("Europe/Madrid", "2026-12-17 14:20:03", utcSeconds))
        assertEquals("Europe/Madrid", Catchup.serverZone("Europe/Madrid", null, null))
        // Named one zone, keeping its clock in another.
        assertEquals("GMT+02:00", Catchup.serverZone("Europe/Madrid", "2026-12-17 15:19:58", utcSeconds))
        // A name Java doesn't know, or none.
        assertEquals("GMT+01:00", Catchup.serverZone("Madrid", "2026-12-17 14:20:00", utcSeconds))
        assertEquals("GMT-05:30", Catchup.serverZone(null, "2026-12-17 07:50:00", utcSeconds))
        assertNull(Catchup.serverZone("Somewhere", null, utcSeconds))
        assertNull(Catchup.serverZone(null, "not a time", utcSeconds))
    }

    @Test
    fun `an answer is a stream when its first bytes are one`() {
        val ts = ByteArray(564).also { b -> for (k in 40 until 564 step 188) b[k] = 0x47 }
        assertEquals(Sniff.MEDIA, Catchup.sniffed(ts, 564, "video/mp2t"))
        // MPEG-TS sent as text/html, as some servers label everything.
        assertEquals(Sniff.MEDIA, Catchup.sniffed(ts, 564, "text/html; charset=UTF-8"))
        assertEquals(Sniff.MEDIA, Catchup.sniffed("#EXTM3U\n#EXT-X-VERSION:3".toByteArray(), 25, "application/vnd.apple.mpegurl"))
        // What a provider sends for a past programme it doesn't have.
        assertEquals(Sniff.EMPTY, Catchup.sniffed(ByteArray(0), 0, "text/html; charset=UTF-8"))
        "<html><body>Not found</body></html>".toByteArray().let { assertEquals(Sniff.EMPTY, Catchup.sniffed(it, it.size, null)) }
        "{\"error\":\"no archive\"}".toByteArray().let { assertEquals(Sniff.EMPTY, Catchup.sniffed(it, it.size, "application/json")) }
    }

    @Test
    fun `an archive keeps as many days as the provider says, a day when it doesn't say`() {
        val now = start + 60 * 60_000L
        assertTrue(Catchup.keeps(channel(days = 3), now - 2 * 24 * 3_600_000L, now, ""))
        assertFalse(Catchup.keeps(channel(days = 1), now - 2 * 24 * 3_600_000L, now, ""))
        assertTrue(Catchup.keeps(channel(days = 0), now - 3_600_000L, now, ""))
        // Not what hasn't begun, nor with a provider where catch-up doesn't work.
        assertFalse(Catchup.keeps(channel(), now + 60_000L, now, ""))
        assertFalse(Catchup.keeps(channel(), now - 3_600_000L, now, Catchup.NONE))
    }

    @Test
    fun `an M3U playlist's own rule makes the address, in each of the usual conventions`() {
        val now = start + 3_600_000L
        val s = start / 1000
        val live = "http://tv.example/ch/index.m3u8"
        assertEquals("http://tv.example/arch?from=$s&len=5400&min=90", Catchup.m3uUrl("default|http://tv.example/arch?from={utc}&len={duration}&min={duration:60}", live, start, 90, now, utc))
        assertEquals("http://tv.example/ch/index.m3u8?utc=$s&lutc=${now / 1000}", Catchup.m3uUrl("append|?utc={utc}&lutc={lutc}", live, start, 90, now, utc))
        assertEquals("http://tv.example/ch/index.m3u8?token=1&utc=$s&lutc=${now / 1000}", Catchup.m3uUrl("shift|", "$live?token=1", start, 90, now, utc))
        assertEquals("http://tv.example/ch/index-$s-5400.m3u8", Catchup.m3uUrl("flussonic|", live, start, 90, now, utc))
        assertEquals("http://tv.example/ch/timeshift_abs-$s.ts", Catchup.m3uUrl("fs|", "http://tv.example/ch/mpegts", start, 90, now, utc))
        assertEquals("http://h:80/timeshift/u/p/90/2026-12-17:13-20/7.ts", Catchup.m3uUrl("xc|", "http://h:80/live/u/p/7.ts", start, 90, now, utc))
        assertEquals("http://tv.example/a?d=2026-12-17", Catchup.m3uUrl("default|http://tv.example/a?d={utc:Y-m-d}", live, start, 90, now, utc))
        assertNull(Catchup.m3uUrl("unknown|", live, start, 90, now, utc))
    }

    @Test
    fun `a playlist says its catch-up in the header or on each channel`() {
        val m3u = """
            #EXTM3U catchup="shift" catchup-days="5"
            #EXTINF:-1 tvg-id="a",A
            http://tv.example/a.ts
            #EXTINF:-1 catchup="default" catchup-source="http://tv.example/b?s={utc}" catchup-days="2",B
            http://tv.example/b.ts
            #EXTINF:-1 catchup="disabled",C
            http://tv.example/c.ts
        """.trimIndent()
        val entries = ArrayList<M3uEntry>()
        parseM3u(BufferedReader(StringReader(m3u))) { entries += it }
        assertEquals("shift|", entries[0].catchup)
        assertEquals(5, entries[0].catchupDays)
        assertEquals("default|http://tv.example/b?s={utc}", entries[1].catchup)
        assertEquals(2, entries[1].catchupDays)
        assertNull(entries[2].catchup)
    }
}
