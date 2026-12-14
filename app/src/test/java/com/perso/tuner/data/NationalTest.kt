package com.perso.tuner.data

import com.perso.tuner.text.Lang
import com.perso.tuner.text.tr
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** National teams: their names in every spelling, and what ESPN's feed says (answers recorded from it, cut down). */
class NationalTest {
    private fun load(name: String) = Json.parseToJsonElement(javaClass.getResource("/football/$name")!!.readText()) as JsonObject

    @After
    fun back() { Lang.choice = "" }

    @Test
    fun `a country is one team whichever service or listing names it`() {
        assertEquals("TR", countryOf("Turkey"))
        assertEquals("TR", countryOf("Türkiye"))
        assertEquals("TR", countryOf("Turquie"))
        assertEquals("BF", countryOf("Burkina Faso"))
        assertEquals("ENG", countryOf("Angleterre"))
        assertNull(countryOf("Lyon"))
        assertNull(countryOf("Paris Saint Germain"))
        assertTrue(sameClub("Ivory Coast", "Côte d'Ivoire"))
        assertTrue(sameClub("Czech Republic", "Czechia"))
        assertTrue(sameClub("Congo DR", "DR Congo"))
        assertFalse(sameClub("Congo", "DR Congo"))
    }

    @Test
    fun `in French a national team goes by its French name, and a club keeps its own`() {
        Lang.choice = "fr"
        assertEquals("Côte d'Ivoire", teamName("Ivory Coast"))
        assertEquals("Centrafrique", teamName("Central African Republic"))
        assertEquals("Maroc", teamName("Morocco"))
        assertEquals("Bénin", teamName("Benin"))
        assertEquals("Turquie", teamName("Türkiye"))
        assertEquals("Angleterre", teamName("England"))
        assertEquals("RD Congo", teamName("Congo DR"))
        assertEquals("Burkina Faso", Team(2845, "Burkina Faso").label)
        assertEquals("Paris Saint Germain", teamName("Paris Saint Germain"))
        assertEquals("Monaco", teamName("Monaco"))
        Lang.choice = "en"
        assertEquals("Ivory Coast", teamName("Ivory Coast"))
    }

    @Test
    fun `a French listing is understood for a match the data service names in English`() {
        val listing = plain("Allemagne - Espagne")
        assertTrue(mentions(listing, "Germany"))
        assertTrue(mentions(listing, "Spain"))
        assertTrue(mentions(plain("Centrafrique / Burkina Faso"), "Central African Republic"))
        assertTrue(mentions(plain("Bénin - Burkina Faso"), "Benin"))
        // A country is named in full: Niger is not the start of Nigeria.
        assertFalse(mentions(plain("Nigeria - Ghana"), "Niger"))
        // The clubs are found as before.
        assertTrue(mentions(plain("PSG - OM"), "Paris Saint Germain"))
    }

    @Test
    fun `a qualifying competition's groups, each in its order`() {
        val rows = parseEspnStandings(load("espn-standings.json"))
        val f = rows.filter { it.group == "F" }
        assertEquals(listOf("Benin", "Burkina Faso", "Mauritania", "Central African Republic"), f.map { it.team.name })
        val bf = f[1]
        assertEquals(2, bf.position)
        assertEquals(2845, bf.team.id)
        assertTrue(bf.espn)
        assertEquals(listOf(4, 3, 1, 0, 6, 2, 10), listOf(bf.played, bf.won, bf.draw, bf.lost, bf.goalsFor, bf.goalsAgainst, bf.points))
        assertTrue(bf.team.logo!!.startsWith("https://"))
        // The groups come one after the other, not mixed.
        assertEquals(listOf("A", "F"), rows.map { it.group }.distinct())
        assertEquals("A1", groupName("Group A1"))
        assertEquals("A", groupName("2026 FIFA World Cup CAF Qualifying - Group A"))
    }

    @Test
    fun `a national team's coming matches`() {
        val next = parseEspnSchedule(load("espn-next.json"))
        assertEquals(2, next.size)
        val m = next[0]
        assertEquals("Benin", m.homeName)
        assertEquals("Burkina Faso", m.awayName)
        assertEquals(2845, m.awayId)
        assertEquals(36, m.leagueId)
        assertEquals("caf.nations_qual", m.code)
        assertEquals("NS", m.status)
        assertNull(m.homeGoals)
        assertEquals(espnTime("2027-03-24T18:00:00Z"), m.kickoff)
        assertEquals(1805911200000L, m.kickoff)
        // Shown on Home as a match of the hub's own competitions.
        val f = fixtureOf(m)
        assertEquals("AFCON qualifiers", f.league)
        assertTrue(f.id < 0)
    }

    @Test
    fun `a national team's results, friendlies included`() {
        val played = parseEspnSchedule(load("espn-played.json"))
        val last = played.first { it.homeName == "Mauritania" }
        assertEquals("FT", last.status)
        assertEquals(1, last.homeGoals)
        assertEquals(3, last.awayGoals)
        val friendly = played.first { it.homeName == "Argentina" }
        assertEquals(FRIENDLIES, friendly.leagueId)
        assertEquals("Friendly", competitionName(friendly.code, friendly.league))
        assertEquals(7, friendly.homeGoals)
    }

    @Test
    fun `ESPN's list of national teams gives each its number`() {
        val teams = parseEspnTeams(load("espn-teams.json"))
        assertEquals(2845, teams.first { it.name == "Burkina Faso" }.id)
        // API-Football's "Turkey" is ESPN's "Türkiye".
        assertEquals(465, teams.first { sameClub(it.name, "Turkey") }.id)
    }

    @Test
    fun `a match in play is told by ESPN's state and half`() {
        fun status(name: String, state: String, period: Int) =
            espnStatus(Json.parseToJsonElement("""{"period":$period,"type":{"name":"$name","state":"$state"}}""") as JsonObject)
        assertEquals("NS", status("STATUS_SCHEDULED", "pre", 0))
        assertEquals("1H", status("STATUS_FIRST_HALF", "in", 1))
        assertEquals("HT", status("STATUS_HALFTIME", "in", 1))
        assertEquals("2H", status("STATUS_SECOND_HALF", "in", 2))
        assertEquals("FT", status("STATUS_FULL_TIME", "post", 2))
        assertEquals("PEN", status("STATUS_FINAL_PEN", "post", 5))
        assertEquals("PST", status("STATUS_POSTPONED", "post", 0))
    }

    @Test
    fun `API-Football's national competitions are followed, under the hub's short names`() {
        val json = """{"fixture":{"id":1,"timestamp":"1805911200","status":{"short":"NS"}},"league":{"id":36,"name":"Africa Cup of Nations - Qualification","round":"Group F - 5"},
            "teams":{"home":{"id":1500,"name":"Benin"},"away":{"id":1501,"name":"Burkina Faso"}},"goals":{"home":null,"away":null}}"""
        val f = parseFixture(Json.parseToJsonElement(json) as JsonObject)!!
        assertEquals("AFCON qualifiers", f.league)
        assertTrue(f.leagueId in COMPETITIONS)
        for (id in listOf(1, 4, 5, 6, 10, 29, 32, 36, 960)) assertTrue("$id", id in COMPETITIONS)
    }

    @Test
    fun `every national competition's name has its French`() {
        Lang.choice = "fr"
        for (c in NATIONAL) if (c.name != "Euro") assertNotEquals(c.name, tr(c.name))
        assertEquals("Groupe F - J5", roundName("Group F - 5"))
    }
}
