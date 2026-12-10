package com.perso.tuner.ui

import com.perso.tuner.text.Lang
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** The pure parts of "Tonight" and of the programme search: which evening is meant, and how a time is said. */
class ProgrammesTest {
    private val paris = TimeZone.getTimeZone("Europe/Paris")

    /** "2026-12-10 14:00" on the clocks of [zone]. */
    private fun at(text: String, zone: TimeZone = paris): Long {
        val (date, time) = text.split(' ')
        val (y, m, d) = date.split('-').map { it.toInt() }
        val (h, min) = time.split(':').map { it.toInt() }
        val c = Calendar.getInstance(zone)
        c.clear()
        c.set(y, m - 1, d, h, min)
        return c.timeInMillis
    }

    private fun french(block: () -> Unit) {
        val before = Lang.choice
        Lang.choice = "fr"
        try { block() } finally { Lang.choice = before }
    }

    @Test
    fun `tonight is this evening at half past eight`() {
        assertEquals(at("2026-12-10 20:30"), tonightStart(at("2026-12-10 14:00"), paris))
        assertEquals(at("2026-12-10 20:30"), tonightStart(at("2026-12-10 00:10"), paris))
        assertEquals(at("2026-12-10 20:30"), tonightStart(at("2026-12-10 06:00"), paris))
        // During the evening it is still this one (the guide then has nowhere to jump to: it is on now).
        assertEquals(at("2026-12-10 20:30"), tonightStart(at("2026-12-10 21:45"), paris))
        assertEquals(at("2026-12-10 20:30"), tonightStart(at("2026-12-10 23:30"), paris))
    }

    @Test
    fun `past half past eleven tonight is tomorrow's evening`() {
        assertEquals(at("2026-12-11 20:30"), tonightStart(at("2026-12-10 23:31"), paris))
        assertEquals(at("2026-12-11 20:30"), tonightStart(at("2026-12-10 23:59"), paris))
        assertEquals(at("2027-01-01 20:30"), tonightStart(at("2026-12-31 23:45"), paris))
        // The night the clocks go forward is 23 hours long: still half past eight on the clock.
        assertEquals(at("2026-03-29 20:30"), tonightStart(at("2026-03-28 23:45"), paris))
        assertEquals(at("2026-10-25 20:30"), tonightStart(at("2026-10-24 23:45"), paris))
    }

    @Test
    fun `the evening is the viewer's own, wherever the TV is`() {
        val newYork = TimeZone.getTimeZone("America/New_York")
        val noon = at("2026-12-10 12:00", newYork)
        assertEquals(at("2026-12-10 20:30", newYork), tonightStart(noon, newYork))
        // The same moment is six in the evening in Paris, and two in the morning of the next day in Tokyo.
        assertEquals(at("2026-12-10 20:30"), tonightStart(noon, paris))
        assertEquals(at("2026-12-11 20:30", TimeZone.getTimeZone("Asia/Tokyo")), tonightStart(noon, TimeZone.getTimeZone("Asia/Tokyo")))
    }

    @Test
    fun `days are counted on the calendar, not in hours`() {
        val now = at("2026-12-10 23:50")
        assertEquals(0, daysAhead(at("2026-12-10 00:05"), now, paris))
        assertEquals(1, daysAhead(at("2026-12-11 00:05"), now, paris))
        assertEquals(2, daysAhead(at("2026-12-12 23:59"), now, paris))
        assertEquals(1, daysAhead(at("2026-03-29 20:30"), at("2026-03-28 23:45"), paris))
    }

    @Test
    fun `when a programme is on, in words`() {
        val now = at("2026-12-10 14:00")
        assertEquals("on now", whenLabel(at("2026-12-10 13:30"), at("2026-12-10 14:30"), now, paris))
        assertEquals("on now", whenLabel(now, at("2026-12-10 14:30"), now, paris))
        assertEquals("tonight 21:10", whenLabel(at("2026-12-10 21:10"), at("2026-12-10 23:00"), now, paris))
        assertEquals("today 16:30", whenLabel(at("2026-12-10 16:30"), at("2026-12-10 17:00"), now, paris))
        assertEquals("tomorrow 20:50", whenLabel(at("2026-12-11 20:50"), at("2026-12-11 23:00"), now, paris))
        assertEquals("tomorrow 00:40", whenLabel(at("2026-12-11 00:40"), at("2026-12-11 02:00"), now, paris))
        assertEquals("Saturday 09:05", whenLabel(at("2026-12-12 09:05"), at("2026-12-12 10:00"), now, paris))
        // Said in the evening, what follows midnight is still tonight.
        val evening = at("2026-12-10 22:00")
        assertEquals("tonight 00:40", whenLabel(at("2026-12-11 00:40"), at("2026-12-11 02:00"), evening, paris))
        assertEquals("tonight 23:15", whenLabel(at("2026-12-10 23:15"), at("2026-12-11 00:40"), evening, paris))
        assertEquals("tomorrow 06:00", whenLabel(at("2026-12-11 06:00"), at("2026-12-11 07:00"), evening, paris))
    }

    @Test
    fun `and in French`() = french {
        val now = at("2026-12-10 14:00")
        assertEquals("en cours", whenLabel(at("2026-12-10 13:30"), at("2026-12-10 14:30"), now, paris))
        assertEquals("ce soir 21:10", whenLabel(at("2026-12-10 21:10"), at("2026-12-10 23:00"), now, paris))
        assertEquals("aujourd'hui 16:30", whenLabel(at("2026-12-10 16:30"), at("2026-12-10 17:00"), now, paris))
        assertEquals("demain 20:50", whenLabel(at("2026-12-11 20:50"), at("2026-12-11 23:00"), now, paris))
        assertEquals("samedi 09:05", whenLabel(at("2026-12-12 09:05"), at("2026-12-12 10:00"), now, paris))
        assertEquals("cette nuit 00:40", whenLabel(at("2026-12-11 00:40"), at("2026-12-11 02:00"), at("2026-12-10 22:00"), paris))
    }
}
