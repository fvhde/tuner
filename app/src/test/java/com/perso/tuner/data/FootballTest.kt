package com.perso.tuner.data

import com.perso.tuner.text.Lang
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs against answers recorded from the real service (trimmed), so a change in its format shows up here. */
class FootballTest {
    private fun load(name: String) = Json.parseToJsonElement(javaClass.getResource("/football/$name")!!.readText()) as JsonObject

    @Test
    fun `a day's list keeps only the followed competitions`() {
        val list = parseFixtures(load("fixtures.json"))
        assertEquals(4, list.size)
        assertTrue(list.all { it.leagueId in COMPETITIONS })
        val psg = list.first { it.away.name == "Paris Saint Germain" }
        assertEquals("Toulouse", psg.home.name)
        assertEquals("Ligue 1", psg.league)
        assertEquals("Matchday 13", psg.round)
        assertEquals("NS", psg.status)
        assertFalse(psg.started)
        assertNull(psg.homeGoals)
    }

    @Test
    fun `a match carries its events, statistics and line-ups`() {
        val d = parseMatchDetail(load("detail.json"))!!
        assertEquals("Tottenham", d.fixture.home.name)
        assertEquals(1, d.fixture.homeGoals)
        assertEquals("FT", d.fixture.clock)
        assertEquals(14, d.events.size)
        val goal = d.events.first { it.type == "Goal" }
        assertEquals(21, goal.minute)
        assertFalse(goal.home)
        assertEquals("Rodrigo Muniz", goal.player)
        assertEquals("Possession", d.stats.first().label)
        assertEquals("57%", d.stats.first().home)
        assertEquals("0.57", d.stats.first { it.label == "Expected goals (xG)" }.home)
        assertEquals("4-3-3", d.home?.formation)
        assertEquals(11, d.home?.starters?.size)
        assertNotNull(d.away)
    }

    @Test
    fun `a match carries its players' ratings, best first`() {
        val players = parseMatchDetail(load("detail.json"))!!.players
        assertEquals("L. Bergvall", players.first().name)
        assertEquals(8.2f, players.first().rating!!, 0.001f)
        assertTrue(players.first().home)
        assertTrue(players.zipWithNext().all { (a, b) -> (a.rating ?: 0f) >= (b.rating ?: 0f) })
        assertTrue(players.all { it.minutes > 0 })
    }

    @Test
    fun `one answer gives the score and the events of every followed match in play`() {
        val live = parseLive(load("live.json"))
        assertEquals(listOf("Bologna", "Toulouse", "Bayern München", "Alaves"), live.map { it.fixture.home.name })
        assertTrue(live.all { it.fixture.live && !it.full && it.stats.isEmpty() && it.home == null })
        val psg = live.first { it.fixture.home.name == "Toulouse" }
        assertEquals(0 to 2, psg.fixture.homeGoals to psg.fixture.awayGoals)
        assertEquals("55'", psg.fixture.clock)
        assertEquals(listOf(15, 30), psg.events.filter { it.type == "Goal" }.map { it.minute })
        assertEquals("HT", live.last().fixture.clock)
    }

    @Test
    fun `a fresh reading is shown at once unless it holds a goal the stream hasn't shown yet`() {
        val live = parseLive(load("live.json")).associateBy { it.fixture.home.name }
        val minute = 60_000L
        // Toulouse 0-2 at 55', last goal at 30': nothing to give away.
        assertTrue(revealsNothing(live.getValue("Toulouse"), minute))
        // Bologna at 55' with a penalty missed at 53': the score didn't move, but the miss itself may still be to come on screen.
        assertFalse(revealsNothing(live.getValue("Bologna"), minute))
        assertTrue(revealsNothing(live.getValue("Bayern München"), minute))
        // Alaves at half-time: a goal at 43' and a video review at 45' may not have been on screen yet.
        assertFalse(revealsNothing(live.getValue("Alaves"), minute))
        // A goal in the minute being played is held back, and one from ten minutes ago isn't…
        val psg = live.getValue("Toulouse")
        val goal = psg.events.first { it.type == "Goal" }
        assertFalse(revealsNothing(psg.copy(events = psg.events + goal.copy(minute = 55), fixture = psg.fixture.copy(awayGoals = 3)), minute))
        assertTrue(revealsNothing(psg.copy(events = psg.events + goal.copy(minute = 45), fixture = psg.fixture.copy(awayGoals = 3)), minute))
        // …and a score the events can't explain yet is a goal that has only just gone in.
        assertFalse(revealsNothing(psg.copy(fixture = psg.fixture.copy(awayGoals = 3)), minute))
        // With no delay asked for, only the minute being played counts.
        assertTrue(revealsNothing(psg.copy(events = psg.events + goal.copy(minute = 53), fixture = psg.fixture.copy(awayGoals = 3)), 0))
        // A finished match has nothing left to give away.
        assertTrue(revealsNothing(psg.copy(fixture = psg.fixture.copy(status = "FT", awayGoals = 3)), minute))
    }

    @Test
    fun `a day's list is only asked for again when there is a reason`() {
        val hour = 3_600_000L
        val now = 1_800_000_000_000L
        val base = parseFixtures(load("fixtures.json")).first()
        fun f(id: Int, kickoff: Long, status: String) = base.copy(id = id, kickoff = kickoff, status = status)
        val evening = listOf(f(1, now + 2 * hour, "NS"), f(2, now + 4 * hour, "NS"))
        // Read this morning: good for the day, with or without anybody looking at scores.
        assertFalse(dayListDue(evening, now - 3 * hour, now, results = true))
        // Read yesterday (as "tomorrow"): kick-off times may have moved, one more look…
        assertTrue(dayListDue(evening, now - 13 * hour, now, results = false))
        // …unless the scores service follows those matches too: it says when one moves. One it doesn't follow still counts.
        assertFalse(dayListDue(evening, now - 13 * hour, now, results = false, covered = setOf(1, 2)))
        assertTrue(dayListDue(evening, now - 13 * hour, now, results = false, covered = setOf(1)))
        // Matches being played are no reason: their scores come from the shared call.
        val playing = listOf(f(1, now - hour, "2H"), f(2, now + hour, "NS"))
        assertFalse(dayListDue(playing, now - 2 * hour, now, results = true))
        // A match that must be long over and was never seen to end: settle it, but only for somebody looking at results…
        val stale = listOf(f(1, now - 5 * hour, "2H"), f(2, now - 4 * hour, "FT"))
        assertTrue(dayListDue(stale, now - 4 * hour, now, results = true))
        assertFalse(dayListDue(stale, now - 4 * hour, now, results = false))
        // …and once only: a list read after the match must have ended isn't asked for again.
        assertFalse(dayListDue(stale, now - hour, now, results = true))
        // A match seen to leave play is confirmed ten minutes later, not at once.
        val over = listOf(f(1, now - 2 * hour, "FT"))
        assertFalse(dayListDue(over, now - 3 * hour, now, results = true, ended = mapOf(1 to now - 5 * 60_000L)))
        assertTrue(dayListDue(over, now - 3 * hour, now, results = true, ended = mapOf(1 to now - 11 * 60_000L)))
        // Everything played or called off: never again.
        assertFalse(dayListDue(listOf(f(1, now - 30 * hour, "FT"), f(2, now - 30 * hour, "PST")), now - 40 * hour, now, results = true))
    }

    @Test
    fun `the scores service's matches are paired with the fixtures by competition, kick-off and club`() {
        val lines = parseScoreLines(load("scores.json"))
        // Only the competitions the hub follows (the answer also holds the Dutch, Portuguese and second English divisions).
        assertTrue(lines.isNotEmpty() && lines.all { it.leagueId in COMPETITIONS })
        val fixtures = parseFixtures(load("fixtures.json")).associateBy { it.home.name }
        val psg = scoreFor(fixtures.getValue("Toulouse"), lines)!!
        assertEquals("FT", psg.status)
        assertEquals(0 to 2, psg.homeGoals to psg.awayGoals)
        // Spelled differently by the two services.
        assertEquals(1 to 0, scoreFor(fixtures.getValue("Bayern München"), lines)!!.let { it.homeGoals to it.awayGoals })
        assertEquals(2 to 2, scoreFor(fixtures.getValue("Alaves"), lines)!!.let { it.homeGoals to it.awayGoals })
        // Several matches of one league at the same time: the clubs' names decide.
        val slot = lines.filter { it.leagueId == 78 }.groupBy { it.kickoff }.values.first { it.size >= 4 }
        val base = fixtures.getValue("Bayern München")
        fun fixture(home: String, away: String) = base.copy(kickoff = slot.first().kickoff, home = Team(1, home), away = Team(2, away))
        assertTrue(scoreFor(fixture("Bayer Leverkusen", "Borussia Mönchengladbach"), slot)!!.home.contains("Leverkusen"))
        assertTrue(scoreFor(fixture("RB Leipzig", "FSV Mainz 05"), slot)!!.home.contains("Leipzig"))
        assertTrue(scoreFor(fixture("Union Berlin", "Hamburger SV"), slot)!!.home.contains("Union"))
        // Another day, another league: nothing.
        assertNull(scoreFor(base.copy(kickoff = base.kickoff + 86_400_000L * 30), lines))
        assertNull(scoreFor(base.copy(leagueId = 3), lines))
    }

    @Test
    fun `a match can be shown from the scores service alone`() {
        val lines = parseScoreLines(load("scores.json"))
        val line = lines.first { it.homeName == "Toulouse" }
        val f = fixtureOf(line)
        assertTrue(f.id < 0) // no number API-Football knows: no statistics can be asked for it
        assertEquals("Ligue 1", f.league)
        assertEquals("Toulouse" to "PSG", f.home.name to f.away.name)
        assertEquals("FT", f.clock)
        assertEquals(0 to 2, f.homeGoals to f.awayGoals)
        assertTrue(f.home.logo!!.startsWith("https://crests.football-data.org/"))
        // It is found again in the next answer (to follow its score), and by the real fixture that replaces it.
        assertEquals(line, scoreFor(f, lines))
        assertEquals(line, scoreFor(parseFixtures(load("fixtures.json")).first { it.home.name == "Toulouse" }, lines))
        // Before kick-off there is no score to show.
        assertNull(fixtureOf(line.copy(status = "NS", homeGoals = null, awayGoals = null)).homeGoals)
        assertFalse(fixtureOf(line.copy(status = "PST")).started)
    }

    @Test
    fun `the scores service only ever moves a match forward`() {
        val f = parseFixtures(load("fixtures.json")).first().copy(status = "NS", homeGoals = null, awayGoals = null, elapsed = null)
        fun line(status: String, home: Int?, away: Int?) = ScoreLine(f.leagueId, f.kickoff, status, null, f.home.name, f.away.name, home, away)
        // Kick-off, a goal, the end.
        val started = mergeScore(f, line("1H", 0, 0), apiFresh = false, provisional = false)!!
        assertTrue(started.live)
        assertEquals("Live", started.clock)
        assertEquals(1, mergeScore(started, line("1H", 1, 0), apiFresh = false, provisional = false)!!.homeGoals)
        assertEquals("FT", mergeScore(started, line("FT", 2, 1), apiFresh = false, provisional = false)!!.status)
        assertEquals("PST", mergeScore(f, line("PST", null, null), apiFresh = false, provisional = false)!!.status)
        // Before kick-off, a match moved by two hours is found again by its clubs and takes the new time.
        val moved = line("NS", null, null).copy(kickoff = f.kickoff + 7_200_000L)
        assertEquals(moved, scoreFor(f, listOf(moved, moved.copy(home = "Somebody", away = "Else", kickoff = f.kickoff + 3_600_000L))))
        assertEquals(f.kickoff + 7_200_000L, mergeScore(f, moved, apiFresh = false, provisional = false)!!.kickoff)
        assertNull(mergeScore(f, line("NS", null, null), apiFresh = false, provisional = false))
        // Running behind API-Football: it never takes a goal back, restarts a match or reopens a result.
        val ahead = f.copy(status = "2H", elapsed = 70, homeGoals = 2, awayGoals = 1)
        assertNull(mergeScore(ahead, line("2H", 1, 1), apiFresh = true, provisional = false))
        assertNull(mergeScore(ahead, line("2H", 1, 1), apiFresh = false, provisional = false))
        // Nor does it bring an earlier part of the match back; it may announce the next one.
        assertNull(mergeScore(ahead, line("HT", 2, 1), apiFresh = false, provisional = false))
        assertEquals("HT", mergeScore(ahead.copy(status = "1H", elapsed = 44), line("HT", 2, 1), apiFresh = false, provisional = false)!!.status)
        assertNull(mergeScore(ahead, line("NS", null, null), apiFresh = false, provisional = false))
        assertNull(mergeScore(ahead.copy(status = "FT"), line("2H", 2, 1), apiFresh = false, provisional = false))
        // While API-Football's reading is fresh its minute stays, and a new goal still gets through.
        val goal = mergeScore(ahead, line("2H", 3, 1), apiFresh = true, provisional = false)!!
        assertEquals(3 to 70, goal.homeGoals to goal.elapsed)
        assertNull(mergeScore(ahead, line("2H", 2, 1), apiFresh = true, provisional = false))
        // A result of our own making (the match was seen to leave play) is confirmed; a real one is left alone.
        val guessed = ahead.copy(status = "FT")
        assertEquals(3, mergeScore(guessed, line("FT", 3, 1), apiFresh = false, provisional = true)!!.homeGoals)
        assertNull(mergeScore(guessed, line("FT", 3, 1), apiFresh = false, provisional = false))
    }

    @Test
    fun `one reading of the clock gives the minute for the rest of the half`() {
        val f = parseFixtures(load("fixtures.json")).first().copy(status = "2H", elapsed = 52)
        val read = 1_000_000_000L
        val mark = ClockMark("2H", 52, read)
        assertEquals("52'", runningClock(f, mark, read))
        assertEquals("52'", runningClock(f, mark, read + 59_000))
        assertEquals("63'", runningClock(f, mark, read + 11 * 60_000))
        // Added time, then a reading too old to mean anything.
        assertEquals("90+'", runningClock(f, mark, read + 41 * 60_000))
        assertEquals("Live", runningClock(f, mark, read + 80 * 60_000))
        // The first half's reading says nothing about the second; no reading at all, nothing either.
        assertEquals("Live", runningClock(f, ClockMark("1H", 40, read), read))
        assertEquals("Live", runningClock(f, null, read))
        assertEquals("45+'", runningClock(f.copy(status = "1H"), ClockMark("1H", 45, read), read + 2 * 60_000))
        // Outside the halves the clock is the status itself.
        assertEquals("HT", runningClock(f.copy(status = "HT"), mark, read))
        assertEquals("FT", runningClock(f.copy(status = "FT"), mark, read))
    }

    @Test
    fun `a followed club is recognised whichever service lists its match`() {
        val psg = FavouriteTeam(85, "Paris Saint Germain", alias = "PSG")
        assertTrue(isTeam(psg, Team(85, "Paris SG")))
        assertFalse(isTeam(psg, Team(81, "Paris Saint Germain")))
        // A match built from the scores service has no numbers: the name it uses there decides.
        assertTrue(isTeam(psg, Team(-1, "PSG")))
        assertTrue(isTeam(psg, Team(-2, "Paris Saint-Germain FC")))
        assertFalse(isTeam(psg, Team(-1, "Paris FC")))
        assertFalse(isTeam(FavouriteTeam(33, "Manchester United"), Team(-1, "Man City")))
        assertFalse(isTeam(FavouriteTeam(34, "Newcastle United"), Team(-1, "Man United")))
        // Picked from such a match, it has no number yet and goes by its name.
        assertTrue(isTeam(FavouriteTeam(-1, "Marseille"), Team(81, "Marseille")))
        assertEquals(listOf(psg), decodeFavourites(encodeFavourites(listOf(psg))))
        assertEquals(emptyList<FavouriteTeam>(), decodeFavourites("not json"))
    }

    @Test
    fun `a reminder is due from five minutes before kick-off until the match is nearly over`() {
        val f = parseFixtures(load("fixtures.json")).first().copy(status = "NS", homeGoals = null, awayGoals = null, elapsed = null)
        val min = 60_000L
        assertFalse(reminderDue(f, f.kickoff - 6 * min))
        assertTrue(reminderDue(f, f.kickoff - 5 * min))
        assertTrue(reminderDue(f.copy(status = "2H"), f.kickoff + 70 * min))
        assertFalse(reminderDue(f.copy(status = "2H"), f.kickoff + 101 * min))
        assertFalse(reminderDue(f.copy(status = "FT"), f.kickoff + 95 * min))
        assertFalse(reminderDue(f.copy(status = "PST"), f.kickoff))
        val kept = listOf(Reminder(f, true), Reminder(f.copy(id = 7), false))
        assertEquals(kept, decodeReminders(encodeReminders(kept)))
        assertEquals(emptyList<Reminder>(), decodeReminders(""))
    }

    @Test
    fun `the pre-match answer gives both seasons, the comparison and the last meetings`() {
        val p = parsePreview(load("preview.json"))!!
        assertEquals(TeamRecord("LDLDWDWDLWDW", 12, 4, 5, 3, 19, 17), p.home)
        assertEquals("Recent form", p.compare.first().label)
        assertEquals("35%", p.compare.first().home)
        assertEquals(6, p.meetings.size)
        assertEquals("Paris Saint Germain", p.meetings.first().home)
        assertEquals(3, p.meetings.first().homeGoals)
        assertTrue(p.meetings.zipWithNext().all { (a, b) -> a.date >= b.date })
        assertEquals(listOf("0%", "50%", "50%"), p.chances)
    }

    @Test
    fun `a club followed from a table is recognised under either of its names`() {
        // Followed from the table: the short name, with the full one kept beside it.
        val psg = FavouriteTeam(0, "PSG", alias = "Paris Saint-Germain FC")
        assertTrue(isTeam(psg, Team(85, "Paris Saint Germain"))) // as API-Football lists its matches
        assertTrue(isTeam(psg, Team(-1, "PSG"))) // as the scores service does
        assertFalse(isTeam(psg, Team(1045, "Paris FC")))
        val barca = FavouriteTeam(0, "Barça", alias = "FC Barcelona")
        assertTrue(isTeam(barca, Team(529, "Barcelona")))
        assertTrue(namedLike(FavouriteTeam(80, "Marseille"), "Olympique de Marseille").not()) // the full name alone doesn't say it…
        assertTrue(namedLike(FavouriteTeam(80, "Marseille"), "Marseille")) // …the short one does: a table's line is tried under both
    }

    @Test
    fun `league tables and scorers are read from football-data`() {
        val table = parseStandings(load("standings.json"))
        assertEquals(4, table.size)
        assertEquals(TableRow(1, Team(524, "PSG", "https://crests.football-data.org/524.png"), 12, 9, 2, 1, 27, 12, 29, fullName = "Paris Saint-Germain FC"), table.first())
        val scorers = parseScorers(load("scorers.json"))
        assertEquals(3, scorers.size)
        assertEquals("Amine Gouiri", scorers.first().name)
        assertEquals("Marseille", scorers.first().team.name)
        assertEquals(9, scorers.first().goals)
        assertEquals(4, scorers.first().assists)
    }

    @Test
    fun `errors come inside a successful answer`() {
        assertNull(footballError(load("fixtures.json")))
        val bad = Json.parseToJsonElement("""{"errors":{"token":"Error/Missing application key."},"response":[]}""") as JsonObject
        assertEquals("Error/Missing application key.", footballError(bad))
    }

    @Test
    fun `clubs are recognised the way a French guide writes them`() {
        fun says(text: String, team: String) = mentions(plain(text), team)
        assertTrue(says("Toulouse / PSG", "Paris Saint Germain"))
        assertTrue(says("Ligue 1 : Paris-SG - Marseille", "Marseille"))
        assertTrue(says("FC Barcelone / Séville FC", "Barcelona"))
        assertTrue(says("FC Barcelone / Séville FC", "Sevilla"))
        assertTrue(says("Bayern Munich / Paderborn", "Bayern München"))
        assertTrue(says("Bayern Munich / Paderborn", "SC Paderborn 07"))
        assertTrue(says("Bologne - AS Rome", "Bologna"))
        assertTrue(says("Bologne - AS Rome", "AS Roma"))
        assertTrue(says("Liverpool / Sunderland", "Sunderland"))
        assertTrue(says("Manchester City / Arsenal", "Manchester City"))
        assertFalse(says("Manchester City / Arsenal", "Manchester United"))
        assertFalse(says("Biarritz / Provence Rugby", "Paris Saint Germain"))
        assertFalse(says("Le Grand Format", "Marseille")) // "om" must be a word, not part of one
    }

    @Test
    fun `the TV listing names the broadcaster of each match`() {
        val lines = parseFootao(javaClass.getResource("/football/footao.html")!!.readText())
        val psg = lines.first { it.teams.startsWith("Toulouse") }
        assertEquals("Toulouse · Paris PSG", psg.teams)
        assertEquals(listOf("Ligue 1+"), psg.broadcasters)
        assertEquals("Ligue 1", psg.competition)
        assertEquals(listOf("DAZN", "Disney+"), lines.first { it.teams.startsWith("Alav") }.broadcasters)
        // 20:45 in France on 4 December 2026 is 19:45 UTC
        assertEquals(1796413500000L, psg.kickoff)
        val team = { name: String -> Team(1, name) }
        val fixture = Fixture(1, 61, "Ligue 1", null, psg.kickoff, "NS", null, team("Toulouse"), team("Paris Saint Germain"))
        assertEquals(psg, lines.forFixture(fixture))
        assertNull(lines.forFixture(fixture.copy(kickoff = psg.kickoff + 3 * 3600_000L)))
    }

    @Test
    fun `a broadcaster is found among the user's channels by name`() {
        fun ch(name: String, sort: Int) = Channel("k$sort", sort, name, null, null, "c", sort, null, sort)
        val pool = listOf(
            ch("LIGUE 1+ LA CHAINE SD", 1) to "LIGUE 1+ FRANCE · DAZN", ch("LIGUE 1+ LA CHAINE FHD", 2) to "LIGUE 1+ FRANCE · DAZN",
            ch("MATCH 3 HD (MULTI AUDIO StadiumFX)", 3) to "LIGUE 1+ FRANCE · DAZN", ch("BEIN SPORTS FRANCE LIGUE 1 FHD (CHAINE EXCLUSIVE)", 4) to "FR SPORTS (France)",
            ch("BEIN SPORTS 3 HD", 5) to "FR SPORTS (France)", ch("BEIN SPORTS 3 FHD", 6) to "FR SPORTS (France)", ch("BEIN SPORTS 1 FHD", 7) to "FR SPORTS (France)",
            ch("LA CHAINE L'EQUIPE FHD", 8) to "FR SPORTS (France)", ch("CANAL+ FOOT FHD", 9) to "FR SPORTS (France)", ch("CANAL+ FHD", 10) to "FR TV",
            ch("DAZN LALIGA 1 HD (LIVE MATCH ONLY)", 11) to "FR LALIGA · SERIE A", ch("DAZN SERIE A 2 HD", 12) to "FR LALIGA · SERIE A",
        )
        fun names(broadcaster: String, competition: String? = null) = channelsFor(broadcaster, competition, pool).map { it.name }
        assertEquals(listOf("LIGUE 1+ LA CHAINE FHD", "LIGUE 1+ LA CHAINE SD"), names("Ligue 1+"))
        assertEquals(listOf("BEIN SPORTS 3 FHD", "BEIN SPORTS 3 HD"), names("beIN SPORTS 3"))
        assertEquals(listOf("LA CHAINE L'EQUIPE FHD"), names("L’Equipe"))
        assertEquals(listOf("CANAL+ FOOT FHD"), names("Canal+ Foot"))
        assertEquals(listOf("CANAL+ FHD"), names("Canal+"))
        assertEquals(listOf("MATCH 3 HD (MULTI AUDIO StadiumFX)"), names("Ligue 1+ add. 3"))
        assertEquals(listOf("DAZN LALIGA 1 HD (LIVE MATCH ONLY)"), names("DAZN", "Liga"))
        assertEquals(listOf("DAZN SERIE A 2 HD"), names("DAZN", "Serie A"))
        assertTrue(names("YouTube").isEmpty())
    }

    @Test
    fun `a provider's labels and raised letters don't hide a channel`() {
        fun ch(name: String, sort: Int) = Channel("k$sort", sort, name, null, null, "c", sort, null, sort)
        val sport = "FR| FRANCE SPORT ⱽᴵᴾ ᴿᴬᵂ"
        val pool = listOf(
            ch("VIP: BEIN SPORTS 1 ᴿᴬᵂ", 1) to sport, ch("VIP: BEIN SPORTS 1 ᴴᴰ", 2) to sport, ch("FR: BEIN SPORTS 1 4K", 3) to "FR| SPORT HD/4K",
            ch("VIP: BEIN SPORTS MAX 10 ᴴᴰ", 4) to sport, ch("VIP: CANAL+ FOOT ᴿᴬᵂ", 5) to sport, ch("FR: CANAL+ Sport 360 HEVC", 6) to "FR| FRANCE HEVC VIP",
            ch("VIP: CANAL+ SPORT ᴴᴰ", 7) to sport, ch("FR: CANAL+ LIVE 4 ᴿᴬᵂ", 8) to "FR| CANAL+ LIVE ᴿᴬᵂ", ch("FR: CANAL+ LIVE 14 ᴿᴬᵂ", 9) to "FR| CANAL+ LIVE ᴿᴬᵂ",
            ch("VIP: CANAL+ ᴴᴰ", 10) to "FR| FRANCE ⱽᴵᴾ ᴿᴬᵂ", ch("FR:L`EQUIPE HD", 11) to "FR| SPORT HD/4K",
            ch("VIP: LIGUE 1+ 1 ᴿᴬᵂ", 12) to sport, ch("FR: LIGUE1+ 1 ⱽᴵᴾ ᴴᴰ", 13) to "FR| LIGUE1+ ⱽᴵᴾ ᴿᴬᵂ", ch("VIP: LIGUE 1+ 4 ᴿᴬᵂ", 14) to sport,
            ch("FR: LIGUE 1+ ◉ ᴿᴬᵂ", 15) to "FR| LIGUE1+ ◉", ch("FR BEIN SPORTS 2 HD", 16) to sport,
            ch("Live | FC Séville vs. Málaga | LALIGA EA Sports | 8K EXCLUSIVE | FR: DAZN PPV 2", 17) to "FR| DAZN PPV",
            ch("NO EVENT STREAMING NOW - | 8K EXCLUSIVE | FR: DAZN PPV 3", 18) to "FR| DAZN PPV",
            ch("FR: DAZN 1 ᴿᴬᵂ", 19) to "FR| DAZN LA LIGA PPV",
        )
        fun names(broadcaster: String, competition: String? = null) = channelsFor(broadcaster, competition, pool).map { it.name }
        assertEquals("bein sports 1", station("VIP: BEIN SPORTS 1 ᴿᴬᵂ"))
        assertEquals("ligue 1+ 1", station("FR: LIGUE1+ 1 ⱽᴵᴾ ᴴᴰ"))
        assertEquals(listOf("VIP: BEIN SPORTS 1 ᴿᴬᵂ", "VIP: BEIN SPORTS 1 ᴴᴰ", "FR: BEIN SPORTS 1 4K"), names("beIN SPORTS 1"))
        assertEquals(listOf("VIP: BEIN SPORTS MAX 10 ᴴᴰ"), names("beIN SPORTS MAX 10"))
        assertEquals(listOf("VIP: CANAL+ FOOT ᴿᴬᵂ"), names("Canal+ Foot"))
        assertEquals(listOf("VIP: CANAL+ SPORT ᴴᴰ"), names("Canal+ Sport"))
        assertEquals(listOf("FR: CANAL+ Sport 360 HEVC"), names("Canal+ Sport 360"))
        assertEquals(listOf("FR: CANAL+ LIVE 4 ᴿᴬᵂ"), names("Canal+ Live 4"))
        assertEquals(listOf("VIP: CANAL+ ᴴᴰ"), names("Canal+"))
        assertEquals(listOf("FR:L`EQUIPE HD"), names("L’Equipe"))
        // The main channel is the unnumbered one or number 1; an extra feed is one of the numbered ones.
        assertEquals(listOf("FR: LIGUE 1+ ◉ ᴿᴬᵂ", "VIP: LIGUE 1+ 1 ᴿᴬᵂ", "FR: LIGUE1+ 1 ⱽᴵᴾ ᴴᴰ"), names("Ligue 1+"))
        assertEquals(listOf("VIP: LIGUE 1+ 4 ᴿᴬᵂ"), names("Ligue 1+ add. 3"))
        // A label with no colon after it: the station's name is still whole at the end.
        assertEquals(listOf("FR BEIN SPORTS 2 HD"), names("beIN SPORTS 2"))
        assertTrue(names("YouTube").isEmpty())
        // Plain "DAZN": the DAZN channels of that competition's folder, never one put up for another match.
        assertEquals(listOf("FR: DAZN 1 ᴿᴬᵂ"), names("DAZN", "Liga"))

        val plainNames = pool.map { plain(it.first.name) }
        assertEquals(listOf("Live | FC Séville vs. Málaga | LALIGA EA Sports | 8K EXCLUSIVE | FR: DAZN PPV 2"), eventChannels("Sevilla", "Malaga", pool, plainNames).map { it.name })
        assertTrue(eventChannels("Sevilla", "Real Betis", pool, plainNames).isEmpty())
    }

    @Test
    fun `a folder's title line is not a channel`() {
        assertTrue(isSeparator("##### LIGUE 1+ ◉ ᴿᴬᵂ #####"))
        assertTrue(isSeparator("  ####### CANAL+ LIVE ᴴᴰ #######"))
        assertFalse(isSeparator("FR: LIGUE 1+ ◉ ᴿᴬᵂ"))
        assertFalse(isSeparator("C8 #1"))
    }

    @Test
    fun `a programme is the broadcast only around kick-off and with both clubs`() {
        val kickoff = 1_000_000_000_000L
        val team = { name: String -> Team(1, name) }
        val f = Fixture(1, 61, "Ligue 1", null, kickoff, "NS", null, team("Toulouse"), team("Paris Saint Germain"))
        fun prog(startMin: Int, endMin: Int, title: String) = Prog(kickoff + startMin * 60_000L, kickoff + endMin * 60_000L, title, null)
        assertTrue(broadcasts(prog(-15, 110, "Toulouse / PSG"), f))
        assertTrue(broadcasts(prog(0, 105, "Ligue 1 - Toulouse - Paris"), f))
        assertFalse(broadcasts(prog(600, 710, "Toulouse / PSG"), f))       // the replay next morning
        assertFalse(broadcasts(prog(-15, 110, "Toulouse / Lyon"), f))      // another match
        assertFalse(broadcasts(prog(-60, 10, "Toulouse / PSG : l'avant-match"), f)) // ends before the match is under way
        // Seen for real: a documentary on the Moulin Rouge, on air at kick-off, naming Toulouse(-Lautrec) and Paris.
        assertFalse(broadcasts(prog(15, 45, "Paläste der Nacht: Moulin Rouge Paris - Toulouse-Lautrec"), f))
    }

    @Test
    fun `the cups are followed under the names broadcasters use, and scored by ESPN`() {
        CUPS.forEach { assertEquals(it.name, COMPETITIONS[it.api]); assertEquals(it.slug, ESPN_SCORES[it.api]) }
        assertEquals("Carabao Cup", COMPETITIONS[48])
        assertEquals("uefa.europa", ESPN_SCORES[3])
        // The leagues keep football-data.org.
        assertNull(ESPN_SCORES[61])
    }

    @Test
    fun `a cup's matches in play are read from ESPN's scoreboard, under API-Football's number`() {
        val board = parseEspnBoard(load("espn-board.json"), "esp.copa_del_rey", 143)
        assertEquals(3, board.size)
        assertTrue(board.all { it.leagueId == 143 && it.code == "esp.copa_del_rey" })
        val betis = board.first { it.away == "Real Betis" }
        assertEquals("2H", betis.status)
        assertEquals(47, betis.minute)
        assertEquals(0, betis.homeGoals)
        assertEquals(1, betis.awayGoals)
        val later = board.first { it.home == "Antequera CF" }
        assertEquals("NS", later.status)
        assertNull(later.minute)
        assertNull(later.homeGoals)
        // API-Football's fixture finds its line among the two kicked off at the same time.
        val f = Fixture(1, 143, "Copa del Rey", "Round of 32", betis.kickoff, "1H", 30, Team(1, "Zamora CF"), Team(2, "Real Betis"), 0, 0)
        assertEquals(betis, scoreFor(f, board))
    }

    @Test
    fun `a cup's round is named whatever the size of its draw`() {
        try {
            Lang.choice = "en"
            assertEquals("Round of 64", roundName("Round of 64"))
            assertEquals("Round of 32", roundName("1/16-finals"))
            assertEquals("3rd Round", roundName("3rd Round Proper"))
            Lang.choice = "fr"
            assertEquals("32es de finale", roundName("Round of 64"))
            assertEquals("16es de finale", roundName("1/16-finals"))
            assertEquals("8es de finale", roundName("Round of 16"))
            assertEquals("Quarts de finale", roundName("1/4-finals"))
            assertEquals("1er tour", roundName("1st Round"))
            assertEquals("5e tour", roundName("5th Round"))
        } finally {
            Lang.choice = ""
        }
    }

    @Test
    fun `a programme is told to be football by its guide's own words`() {
        assertTrue(looksLikeFootball("Football : Coupe du Roi", "Real Saragosse - FC Barcelone"))
        assertTrue(looksLikeFootball("Carabao Cup", "Manchester City - Bradford"))
        assertTrue(looksLikeFootball("Football : DFB-Pokal", null))
        assertTrue(looksLikeFootball("Football : Serie A", null))
        assertTrue(looksLikeFootball("Ligue 1 McDonald's", "Lyon - Nantes"))
        assertTrue(looksLikeFootball("Direct", "Football. Liga, 16e journée."))
        assertTrue(looksLikeFootball("Ligue des champions", null))
        assertFalse(looksLikeFootball("Ça commence aujourd'hui", "Faustine Bollaert accueille des témoins."))
        assertFalse(looksLikeFootball("Rugby : Top 14", "Toulouse - Racing 92"))
        // Football named far down a news programme's text doesn't make it a match.
        assertFalse(looksLikeFootball("Journal de 20h", "Les titres de l'actualité. ".repeat(6) + "Football : le PSG s'impose."))
    }

    @Test
    fun `a match shown again the next day is known by the guide, highlights and the live broadcast are not`() {
        val kickoff = 1_000_000_000_000L
        val team = { name: String -> Team(1, name) }
        val played = Fixture(1, 39, "Premier League", null, kickoff, "FT", null, team("Arsenal"), team("Bournemouth"), 4, 1)
        fun prog(startMin: Int, endMin: Int, title: String) = Prog(kickoff + startMin * 60_000L, kickoff + endMin * 60_000L, title, null)
        assertTrue(showsAgain(prog(14 * 60, 16 * 60, "Football : Premier League - Arsenal / Bournemouth"), played))
        assertTrue(showsAgain(prog(3 * 60, 5 * 60, "Rediffusion : Arsenal - Bournemouth"), played))
        // The live broadcast is not a rerun, nor a magazine's few minutes of the match.
        assertFalse(showsAgain(prog(-10, 110, "Arsenal / Bournemouth"), played))
        assertFalse(showsAgain(prog(14 * 60, 14 * 60 + 26, "Le résumé : Arsenal - Bournemouth"), played))
        // A rerun names both clubs, and a match called off has none.
        assertFalse(showsAgain(prog(14 * 60, 16 * 60, "Football : Premier League - Arsenal / Chelsea"), played))
        assertFalse(showsAgain(prog(14 * 60, 16 * 60, "Arsenal / Bournemouth"), played.copy(status = "PST")))
    }
}
