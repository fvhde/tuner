package com.perso.tuner.data

import android.util.Xml
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.perso.tuner.text.Lang
import com.perso.tuner.text.plural
import com.perso.tuner.text.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable
data class Team(val id: Int, val name: String, val logo: String? = null)

@Serializable
data class Fixture(
    val id: Int,
    val leagueId: Int,
    val league: String,
    val round: String? = null,
    val kickoff: Long,
    val status: String,
    val elapsed: Int? = null,
    val home: Team,
    val away: Team,
    val homeGoals: Int? = null,
    val awayGoals: Int? = null,
) {
    val live get() = status in LIVE_CODES
    val finished get() = status in FINISHED_CODES
    val started get() = live || finished

    /** Nothing more will happen: played, or called off. */
    val settled get() = finished || status in OFF_CODES

    /** "67'", "HT", "FT", or nothing before kick-off. In English: [Football.clock] is what the screens read, and it translates. */
    val clock: String
        get() = when (status) {
            "HT" -> "HT"
            "FT" -> "FT"
            "AET" -> "AET"
            "PEN" -> "Pens"
            "BT" -> "Break"
            "P" -> "Pens"
            "PST" -> "Postponed"
            "CANC" -> "Cancelled"
            "ABD" -> "Abandoned"
            "SUSP", "INT" -> "Stopped"
            // A match known to be in play without its minute (the scores service doesn't give one).
            else -> if (live) elapsed?.let { "$it'" } ?: "Live" else ""
        }
}

// Status codes of the data service. Kept out of a companion object: a private one clashes with the
// serializer the compiler generates there once the release build has been optimised.
private val LIVE_CODES = setOf("1H", "HT", "2H", "ET", "BT", "P", "LIVE", "INT", "SUSP")
private val FINISHED_CODES = setOf("FT", "AET", "PEN")
private val OFF_CODES = setOf("PST", "CANC", "ABD", "AWD", "WO")

data class MatchEvent(val minute: Int, val extra: Int?, val home: Boolean, val type: String, val detail: String, val player: String?, val other: String?)
data class StatLine(val label: String, val home: String, val away: String)
data class LineupPlayer(val number: Int?, val name: String, val pos: String?)
data class Lineup(val formation: String?, val coach: String?, val starters: List<LineupPlayer>, val bench: List<LineupPlayer>)
/** One player's match: the data service's rating out of 10 and the counts behind it. */
data class PlayerLine(
    val name: String, val home: Boolean, val rating: Float?, val minutes: Int, val position: String?,
    val goals: Int, val assists: Int, val shots: Int, val keyPasses: Int, val saves: Int,
)

data class MatchDetail(
    val fixture: Fixture, val events: List<MatchEvent>, val stats: List<StatLine>, val home: Lineup?, val away: Lineup?,
    val players: List<PlayerLine> = emptyList(),
    /** False when only the score and the events are known (they come with the list of matches in play). */
    val full: Boolean = true,
)

/** A club's league season so far. [form] is its results oldest first: "WDLWW". */
data class TeamRecord(val form: String, val played: Int, val wins: Int, val draws: Int, val losses: Int, val goalsFor: Int, val goalsAgainst: Int)
data class Meeting(val date: Long, val home: String, val away: String, val homeGoals: Int?, val awayGoals: Int?)

/** What is known before kick-off: both seasons, how the sides compare, their last meetings, the service's forecast. */
data class Preview(
    val home: TeamRecord?, val away: TeamRecord?, val compare: List<StatLine>, val meetings: List<Meeting>,
    val advice: String?, val chances: List<String>,
)

data class TableRow(
    val position: Int, val team: Team, val played: Int, val won: Int, val draw: Int, val lost: Int, val goalsFor: Int, val goalsAgainst: Int, val points: Int,
    /** The club's name in full ("Olympique de Marseille"; [team] has the short one), for recognising it under either. */
    val fullName: String = team.name,
    /** The group the line belongs to ("F", "A1"), in a competition played in groups; empty in a league. */
    val group: String = "",
    /** Read from ESPN (a national team's group): [team] has ESPN's number, not the scores service's. */
    val espn: Boolean = false,
)
data class ScorerRow(val name: String, val team: Team, val goals: Int, val assists: Int, val penalties: Int, val played: Int)

/** The competitions football-data.org serves on its free tier, by its own codes. (It refuses the Europa League.) */
val TABLE_COMPETITIONS = listOf("FL1" to "Ligue 1", "PL" to "Premier League", "PD" to "La Liga", "SA" to "Serie A", "BL1" to "Bundesliga", "CL" to "Champions League")

private fun club(o: JsonObject?): Team? = o?.let { Team(it.int("id") ?: 0, it.str("shortName") ?: it.str("name") ?: return null, it.str("crest")) }

/** A league table from football-data.org: the overall table (not the home or away ones), groups one after the other. */
fun parseStandings(root: JsonObject): List<TableRow> =
    root.arr("standings").mapNotNull { it as? JsonObject }.filter { it.str("type") == "TOTAL" }.flatMap { block ->
        block.arr("table").mapNotNull { el ->
            val r = el as? JsonObject ?: return@mapNotNull null
            TableRow(
                r.int("position") ?: return@mapNotNull null, club(r.obj("team")) ?: return@mapNotNull null, r.int("playedGames") ?: 0,
                r.int("won") ?: 0, r.int("draw") ?: 0, r.int("lost") ?: 0, r.int("goalsFor") ?: 0, r.int("goalsAgainst") ?: 0, r.int("points") ?: 0,
                fullName = r.obj("team")?.str("name").orEmpty(),
            )
        }
    }

fun parseScorers(root: JsonObject): List<ScorerRow> = root.arr("scorers").mapNotNull { el ->
    val s = el as? JsonObject ?: return@mapNotNull null
    ScorerRow(
        s.obj("player")?.str("name") ?: return@mapNotNull null, club(s.obj("team")) ?: return@mapNotNull null,
        s.int("goals") ?: 0, s.int("assists") ?: 0, s.int("penalties") ?: 0, s.int("playedMatches") ?: 0,
    )
}

/** The competitions the hub follows, by API-Football league id, in display order: the clubs' leagues, their cups ([CUPS]), then the national teams' ([NATIONAL]). */
val COMPETITIONS: Map<Int, String> = linkedMapOf(
    2 to "Champions League", 3 to "Europa League",
    39 to "Premier League", 140 to "La Liga", 135 to "Serie A", 78 to "Bundesliga", 61 to "Ligue 1",
).apply { CUPS.forEach { put(it.api, it.name) }; NATIONAL.forEach { put(it.api, it.name) } }

// ------------------------------------------------------------------ reading API-Football

/** The API reports problems inside a 200 answer: `errors` is an empty list when all is well, an object otherwise. */
fun footballError(root: JsonObject): String? = when (val e = root["errors"]) {
    is JsonObject -> e.values.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull }
    is JsonArray -> e.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull }
    else -> null
}

private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.arr(key: String) = (this[key] as? JsonArray).orEmpty()

fun parseFixture(o: JsonObject): Fixture? {
    val f = o.obj("fixture") ?: return null
    val league = o.obj("league")
    val teams = o.obj("teams") ?: return null
    fun team(key: String) = teams.obj(key)?.let { Team(it.int("id") ?: 0, it.str("name") ?: "?", it.str("logo")) }
    val status = f.obj("status")
    return Fixture(
        id = f.int("id") ?: return null,
        leagueId = league?.int("id") ?: 0,
        // The national teams' competitions and the cups under the hub's short names ("Euro qualifiers", not "Euro Championship -
        // Qualification"; "Carabao Cup", not "League Cup"): the screens translate them.
        league = (NATIONAL.firstOrNull { it.api == league?.int("id") }?.name ?: CUPS.firstOrNull { it.api == league?.int("id") }?.name) ?: league?.str("name").orEmpty(),
        round = league?.str("round")?.replace("Regular Season - ", "Matchday "),
        kickoff = (f.str("timestamp")?.toLongOrNull() ?: return null) * 1000,
        status = status?.str("short") ?: "NS",
        elapsed = status?.int("elapsed"),
        home = team("home") ?: return null,
        away = team("away") ?: return null,
        homeGoals = o.obj("goals")?.int("home"),
        awayGoals = o.obj("goals")?.int("away"),
    )
}

/** The fixtures of the followed competitions out of a day's list (which holds every league in the world). */
fun parseFixtures(root: JsonObject): List<Fixture> =
    root.arr("response").mapNotNull { (it as? JsonObject)?.let(::parseFixture) }
        .filter { it.leagueId in COMPETITIONS }
        .sortedWith(compareBy({ it.kickoff }, { COMPETITIONS.keys.indexOf(it.leagueId) }))

private val MATCHDAY = Regex("""Matchday (\d+)""")
private val LEAGUE_STAGE = Regex("""League Stage - (\d+)""")
private val GROUP_STAGE = Regex("""Group Stage - (\d+)""")
private val GROUP = Regex("""Group (\w) - (\d+)""")

/**
 * A round as the data services name it ("Matchday 12", "League Stage - 6", "Quarter-finals"), in the language
 * of the interface. The fixture keeps the name as it came (it is written to disk), and a name that isn't
 * known here is given back as it is.
 */
fun roundName(round: String): String {
    MATCHDAY.matchEntire(round)?.let { return tr("Matchday %s", it.groupValues[1]) }
    LEAGUE_STAGE.matchEntire(round)?.let { return tr("League Stage - %s", it.groupValues[1]) }
    GROUP_STAGE.matchEntire(round)?.let { return tr("Group Stage - %s", it.groupValues[1]) }
    GROUP.matchEntire(round)?.let { return tr("Group %s - %s", it.groupValues[1], it.groupValues[2]) }
    // The cups number their rounds by the size of the draw ("Round of 64", "1/32-finals") or in order ("5th Round",
    // "3rd Round Proper"): every one of them, not only those in the dictionary.
    ROUND_OF.matchEntire(round)?.let { return if (Lang.french) finals(it.groupValues[1].toInt() / 2) else round }
    FRACTION.matchEntire(round)?.let { val n = it.groupValues[1].toInt(); return if (Lang.french) finals(n) else "Round of ${2 * n}" }
    ORDINAL.matchEntire(round)?.let { val n = it.groupValues[1].toInt(); return if (Lang.french) (if (n == 1) "1er tour" else "${n}e tour") else round.removeSuffix(" Proper") }
    // "Quarter-finals", "Final"…: the names without a number are in the dictionary as they come.
    return tr(round)
}

private val ROUND_OF = Regex("""Round of (\d+)""")
private val FRACTION = Regex("""1/(\d+)-finals?""")
private val ORDINAL = Regex("""(\d+)(?:st|nd|rd|th) Round(?: Proper)?""")

/** "8es de finale" for the round of 16 ([n] the matches it holds), the last three by name. */
private fun finals(n: Int): String = when (n) {
    1 -> "Finale"
    2 -> "Demi-finales"
    4 -> "Quarts de finale"
    else -> "${n}es de finale"
}

// The labels are also what the screens look a figure up by: they stay in English here and are translated where they are drawn.
private val STAT_ORDER = listOf(
    "Ball Possession" to "Possession", "expected_goals" to "Expected goals (xG)", "Total Shots" to "Shots",
    "Shots on Goal" to "Shots on target", "Shots insidebox" to "Shots inside the box", "Corner Kicks" to "Corners",
    "Fouls" to "Fouls", "Offsides" to "Offsides", "Yellow Cards" to "Yellow cards", "Red Cards" to "Red cards",
    "Goalkeeper Saves" to "Saves", "Total passes" to "Passes", "Passes %" to "Pass accuracy",
)

fun parseMatchDetail(root: JsonObject): MatchDetail? = (root.arr("response").firstOrNull() as? JsonObject)?.let { detailOf(it, full = true) }

/**
 * The followed matches out of "every match in play right now": one answer that carries the score, the clock
 * and the events of all of them, but no statistics, line-ups or player ratings.
 */
fun parseLive(root: JsonObject): List<MatchDetail> =
    root.arr("response").mapNotNull { (it as? JsonObject)?.let { o -> detailOf(o, full = false) } }.filter { it.fixture.leagueId in COMPETITIONS }

private fun detailOf(o: JsonObject, full: Boolean): MatchDetail? {
    val fixture = parseFixture(o) ?: return null
    val events = o.arr("events").mapNotNull { el ->
        val e = el as? JsonObject ?: return@mapNotNull null
        MatchEvent(
            minute = e.obj("time")?.int("elapsed") ?: return@mapNotNull null,
            extra = e.obj("time")?.int("extra"),
            home = e.obj("team")?.int("id") == fixture.home.id,
            type = e.str("type").orEmpty(),
            detail = e.str("detail").orEmpty(),
            player = e.obj("player")?.str("name"),
            other = e.obj("assist")?.str("name"),
        )
    }
    val byTeam = o.arr("statistics").mapNotNull { it as? JsonObject }.associate { block ->
        (block.obj("team")?.int("id") ?: 0) to block.arr("statistics").mapNotNull { it as? JsonObject }
            .associate { (it.str("type") ?: "") to (it.str("value") ?: "0") }
    }
    val h = byTeam[fixture.home.id].orEmpty()
    val a = byTeam[fixture.away.id].orEmpty()
    val stats = STAT_ORDER.mapNotNull { (key, label) -> if (key in h || key in a) StatLine(label, h[key] ?: "0", a[key] ?: "0") else null }
    fun lineup(teamId: Int): Lineup? {
        val l = o.arr("lineups").mapNotNull { it as? JsonObject }.firstOrNull { it.obj("team")?.int("id") == teamId } ?: return null
        fun players(key: String) = l.arr(key).mapNotNull { (it as? JsonObject)?.obj("player") }
            .mapNotNull { p -> p.str("name")?.let { LineupPlayer(p.int("number"), it, p.str("pos")) } }
        return Lineup(l.str("formation"), l.obj("coach")?.str("name"), players("startXI"), players("substitutes")).takeIf { it.starters.isNotEmpty() }
    }
    val players = o.arr("players").mapNotNull { it as? JsonObject }.flatMap { block ->
        val isHome = block.obj("team")?.int("id") == fixture.home.id
        block.arr("players").mapNotNull { el ->
            val p = el as? JsonObject ?: return@mapNotNull null
            val s = p.arr("statistics").firstOrNull() as? JsonObject ?: return@mapNotNull null
            val games = s.obj("games")
            PlayerLine(
                name = p.obj("player")?.str("name") ?: return@mapNotNull null, home = isHome,
                rating = games?.str("rating")?.toFloatOrNull(), minutes = games?.int("minutes") ?: 0, position = games?.str("position"),
                goals = s.obj("goals")?.int("total") ?: 0, assists = s.obj("goals")?.int("assists") ?: 0,
                shots = s.obj("shots")?.int("total") ?: 0, keyPasses = s.obj("passes")?.int("key") ?: 0, saves = s.obj("goals")?.int("saves") ?: 0,
            )
        }
    }.filter { it.minutes > 0 }.sortedByDescending { it.rating ?: 0f }
    return MatchDetail(fixture, events, stats, lineup(fixture.home.id), lineup(fixture.away.id), players, full)
}

// Labels drawn in the Form tab: in English here, translated where they are drawn.
private val COMPARE = listOf("form" to "Recent form", "att" to "Attack", "def" to "Defence", "h2h" to "Head-to-head", "total" to "Overall")

/** Reads the service's pre-match answer ("predictions"), keeping the facts and one line of its forecast. */
fun parsePreview(root: JsonObject): Preview? {
    val o = root.arr("response").firstOrNull() as? JsonObject ?: return null
    fun record(side: String): TeamRecord? {
        val league = o.obj("teams")?.obj(side)?.obj("league") ?: return null
        val f = league.obj("fixtures") ?: return null
        fun n(key: String) = f.obj(key)?.int("total") ?: 0
        val goals = league.obj("goals")
        return TeamRecord(
            league.str("form").orEmpty(), n("played"), n("wins"), n("draws"), n("loses"),
            goals?.obj("for")?.obj("total")?.int("total") ?: 0, goals?.obj("against")?.obj("total")?.int("total") ?: 0,
        )
    }
    val comparison = o.obj("comparison")
    val prediction = o.obj("predictions")
    val percent = prediction?.obj("percent")
    return Preview(
        home = record("home"), away = record("away"),
        compare = COMPARE.mapNotNull { (key, label) -> comparison?.obj(key)?.let { StatLine(label, it.str("home") ?: "0%", it.str("away") ?: "0%") } },
        meetings = o.arr("h2h").mapNotNull { el ->
            val m = el as? JsonObject ?: return@mapNotNull null
            Meeting(
                (m.obj("fixture")?.str("timestamp")?.toLongOrNull() ?: return@mapNotNull null) * 1000,
                m.obj("teams")?.obj("home")?.str("name") ?: return@mapNotNull null, m.obj("teams")?.obj("away")?.str("name") ?: return@mapNotNull null,
                m.obj("goals")?.int("home"), m.obj("goals")?.int("away"),
            )
        }.sortedByDescending { it.date },
        advice = prediction?.str("advice"),
        chances = listOfNotNull(percent?.str("home"), percent?.str("draw"), percent?.str("away")).takeIf { it.size == 3 }.orEmpty(),
    )
}

// ------------------------------------------------------------------ when to ask, and what may be shown

private const val MIN = 60_000L

/**
 * Is a day's list, read at [at], worth one of the day's hundred calls? Scores in play never are: they come
 * for every match at once from the list of matches in play. What does is a result to settle (only when
 * somebody is looking at [results]) or a schedule grown old. [ended] holds the matches seen to leave play, and when;
 * [covered] the matches football-data.org follows as well, whose schedule and results it gives for free.
 */
fun dayListDue(list: List<Fixture>, at: Long, now: Long, results: Boolean, ended: Map<Int, Long> = emptyMap(), covered: Set<Int> = emptySet()): Boolean {
    if (results) {
        // A match that left the list of matches in play ten minutes ago: its result is to be confirmed…
        if (list.any { f -> ended[f.id]?.let { now - it > 10 * MIN } == true }) return true
        // …and so is one that must be long over while we never saw it end.
        if (list.any { !it.settled && it.id !in ended && now > it.kickoff + 150 * MIN && at < it.kickoff + 150 * MIN }) return true
    }
    // Kick-off times do move: one more look on the day itself, unless the scores service ([covered]) watches the match too.
    return list.any { !it.settled && it.kickoff > now && it.id !in covered } && now - at > 12 * 60 * MIN
}

/**
 * Can [d], just read, be shown to somebody whose stream runs [delay] ms behind the stadium without giving
 * anything away? Yes when the score is fully explained by goals old enough to have been on screen: no goal
 * or video review in the last minutes, and no goal the events don't know of yet.
 */
fun revealsNothing(d: MatchDetail, delay: Long): Boolean {
    val f = d.fixture
    if (!f.live) return true
    val minute = f.elapsed ?: return false
    val recent = minute - (delay / MIN).toInt() - 1
    val goals = d.events.filter { it.type.equals("Goal", true) && !it.detail.contains("Missed", true) }
    if (goals.size != (f.homeGoals ?: 0) + (f.awayGoals ?: 0)) return false
    return d.events.none { (it.type.equals("Goal", true) || it.type.equals("Var", true)) && it.minute >= recent }
}

// ------------------------------------------------------------------ the running clock

/** Where API-Football last saw a match's clock: [elapsed] minutes on it during the period [status], read at [at]. */
data class ClockMark(val status: String, val elapsed: Int, val at: Long)

/** The periods during which the clock runs, and the minute each one ends on. */
private val RUNNING = mapOf("1H" to 45, "2H" to 90, "ET" to 120)
private val RUNNING_CODES = RUNNING.keys

/**
 * What to show as the clock of [f] at [now]. A match's clock runs without stopping through a half, so one
 * reading of it ([mark]) is enough to tell the minute for the rest of that half without asking again:
 * "63'", then "90+'" in added time. With no reading of the period being played, only "Live" is known.
 */
fun runningClock(f: Fixture, mark: ClockMark?, now: Long): String {
    val end = RUNNING[f.status] ?: return f.clock
    if (mark == null || mark.status != f.status) return "Live"
    val minute = mark.elapsed + ((now - mark.at) / MIN).toInt().coerceAtLeast(0)
    return when {
        minute > end + 25 -> "Live" // the period can't still be on: what is held is out of date
        minute > end -> "$end+'"
        else -> "$minute'"
    }
}

/** How far into a match a status code is, for the codes that follow one another; 0 for the others. */
private fun phase(status: String) = when (status) { "1H" -> 1; "HT" -> 2; "2H" -> 3; "ET" -> 4; "BT" -> 5; "P" -> 6; else -> 0 }

// ------------------------------------------------------------------ scores from football-data.org

/** football-data.org's codes for the competitions it shares with the hub, and API-Football's ids for them. */
val SCORE_LEAGUES = mapOf("FL1" to 61, "PL" to 39, "PD" to 140, "SA" to 135, "BL1" to 78, "CL" to 2, "WC" to 1, "EC" to 4)

/** One match as football-data.org lists it: where it stands and the score, nothing else. [status] is in API-Football's codes. */
data class ScoreLine(
    val leagueId: Int, val kickoff: Long, val status: String, val minute: Int?,
    val home: String, val away: String, val homeGoals: Int?, val awayGoals: Int?,
    /** The service's own number for the match, and what is needed to show it when API-Football has nothing to say. */
    val id: Int = 0, val homeName: String = home, val awayName: String = away, val homeCrest: String? = null, val awayCrest: String? = null,
    val matchday: Int? = null,
    /** The service's own numbers for the two clubs, and its code for the competition ("FL1"; ESPN's "caf.nations_qual" for a national team's match). */
    val homeId: Int = 0, val awayId: Int = 0, val code: String = "",
    /** The competition's name as the service gives it, for one the hub doesn't follow (see [competitionName]). */
    val league: String = "",
)

/**
 * A fixture made from the scores service alone, for the days API-Football can't be asked about (its daily
 * allowance is used up, or it doesn't answer). Its id is negative: no statistics can be asked for it.
 */
fun fixtureOf(s: ScoreLine): Fixture {
    val started = s.status != "NS" && s.status !in OFF_CODES
    return Fixture(
        id = -s.id, leagueId = s.leagueId, league = COMPETITIONS[s.leagueId] ?: s.league, round = s.matchday?.let { "Matchday $it" },
        kickoff = s.kickoff, status = s.status, elapsed = s.minute, home = Team(-1, s.homeName, s.homeCrest), away = Team(-2, s.awayName, s.awayCrest),
        homeGoals = s.homeGoals.takeIf { started }, awayGoals = s.awayGoals.takeIf { started },
    )
}

/** Reads football-data.org's list of matches, keeping the competitions the hub follows. */
fun parseScoreLines(root: JsonObject): List<ScoreLine> = root.arr("matches").mapNotNull { el ->
    val m = el as? JsonObject ?: return@mapNotNull null
    val league = SCORE_LEAGUES[m.obj("competition")?.str("code")] ?: return@mapNotNull null
    val kickoff = m.str("utcDate")?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return@mapNotNull null
    val score = m.obj("score")
    val half = score?.obj("halfTime")?.int("home")
    val status = when (m.str("status")) {
        "IN_PLAY" -> if (half == null) "1H" else "2H"
        "PAUSED" -> "HT"
        "FINISHED" -> when (score?.str("duration")) { "EXTRA_TIME" -> "AET"; "PENALTY_SHOOTOUT" -> "PEN"; else -> "FT" }
        "POSTPONED" -> "PST"
        "CANCELLED" -> "CANC"
        "SUSPENDED" -> "SUSP"
        "AWARDED" -> "AWD"
        else -> "NS"
    }
    // Both spellings of a club ("Paris Saint-Germain FC", "PSG") help recognising it.
    fun name(side: String) = m.obj(side)?.let { listOfNotNull(it.str("name"), it.str("shortName")).joinToString(" ") }.orEmpty()
    fun short(side: String) = m.obj(side)?.let { it.str("shortName") ?: it.str("name") }.orEmpty()
    ScoreLine(
        league, kickoff, status, m.int("minute"), name("homeTeam"), name("awayTeam"),
        score?.obj("fullTime")?.int("home"), score?.obj("fullTime")?.int("away"),
        id = m.int("id") ?: 0, homeName = short("homeTeam"), awayName = short("awayTeam"),
        homeCrest = m.obj("homeTeam")?.str("crest"), awayCrest = m.obj("awayTeam")?.str("crest"), matchday = m.int("matchday"),
        homeId = m.obj("homeTeam")?.int("id") ?: 0, awayId = m.obj("awayTeam")?.int("id") ?: 0, code = m.obj("competition")?.str("code").orEmpty(),
    )
}

private val CLUB_FILLER = setOf("fc", "cf", "ac", "as", "sc", "ss", "rc", "ssc", "afc", "cd", "ca", "sv", "club", "de", "calcio", "1", "04", "05", "07")

/** Each name's words, once worked out: the same few hundred club names are compared over and over (Home's next match, the guide's scan). */
private val CLUB_WORDS = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

private fun clubWords(name: String): Set<String> {
    CLUB_WORDS[name]?.let { return it }
    if (CLUB_WORDS.size > 4000) CLUB_WORDS.clear()
    return plain(name).split(' ').filterTo(HashSet()) { it.isNotBlank() && it !in CLUB_FILLER }.also { CLUB_WORDS[name] = it }
}

/** How much two spellings of a club have in common: the words they share, plus the usual aliases. */
private fun likeness(a: String, b: String): Int =
    clubWords(a).intersect(clubWords(b)).size + (if (mentions(plain(b), a) || mentions(plain(a), b)) 1 else 0)

/**
 * The line of [lines] that is fixture [f]: same competition, same kick-off (give or take ten minutes), and
 * of those the one whose clubs' names fit best. A lone candidate is taken as it is: the two services
 * don't always spell a club alike.
 */
fun scoreFor(f: Fixture, lines: List<ScoreLine>): ScoreLine? {
    val candidates = lines.filter { it.leagueId == f.leagueId && kotlin.math.abs(it.kickoff - f.kickoff) <= 10 * MIN }
    if (candidates.size == 1) return candidates.first()
    if (candidates.size > 1) return candidates.map { it to likeness(f.home.name, it.home) + likeness(f.away.name, it.away) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
    // Nothing at that time: the match may have been moved. Both clubs must then be recognised, a day and a half around.
    return lines.filter { it.leagueId == f.leagueId && kotlin.math.abs(it.kickoff - f.kickoff) <= 36 * 60 * MIN && likeness(f.home.name, it.home) > 0 && likeness(f.away.name, it.away) > 0 }
        .minByOrNull { kotlin.math.abs(it.kickoff - f.kickoff) }
}

// ------------------------------------------------------------------ the viewer's clubs and reminders

/**
 * A club the viewer follows. [id] is API-Football's number for it (0 or less when it was picked from a match
 * the scores service alone listed); [alias] is its name at the scores service, learnt the first time both
 * services list one of its matches, so that it is recognised whichever of the two a match comes from.
 */
@Serializable
data class FavouriteTeam(
    val id: Int, val name: String, val logo: String? = null, val alias: String = "",
    /** The scores service's number for the club, once known: its page (coming matches, results) is asked for by it. */
    val fd: Int = 0,
    /** A national team: its page and its next match come from ESPN, under ESPN's number for it ([espn], once known). */
    val national: Boolean = false,
    val espn: Int = 0,
)

/** A reminder the viewer asked for ([on]) or declined (a followed club's match is reminded of by default). */
@Serializable
data class Reminder(val fixture: Fixture, val on: Boolean)

private val plainJson = Json { ignoreUnknownKeys = true }
fun encodeReminders(list: List<Reminder>): String = plainJson.encodeToString(list)
fun decodeReminders(text: String): List<Reminder> = runCatching { plainJson.decodeFromString<List<Reminder>>(text) }.getOrDefault(emptyList())
fun encodeFavourites(list: List<FavouriteTeam>): String = plainJson.encodeToString(list)
fun decodeFavourites(text: String): List<FavouriteTeam> = runCatching { plainJson.decodeFromString<List<FavouriteTeam>>(text) }.getOrDefault(emptyList())

/** Two spellings of one club, apart from the filler words ("FC", "AC"…); or of one country ("Turkey", "Türkiye"). */
fun sameClub(a: String, b: String): Boolean =
    clubWords(a).let { it.isNotEmpty() && it == clubWords(b) } || countryOf(a)?.let { it == countryOf(b) } == true

/** True when [fav] goes by [name]: its own name or the one learnt from the other service. */
fun namedLike(fav: FavouriteTeam, name: String): Boolean =
    name.isNotBlank() && (sameClub(fav.name, name) || (fav.alias.isNotEmpty() && sameClub(fav.alias, name)))

/** True when [t] is the club [fav]: by number when both have one, else by name. */
fun isTeam(fav: FavouriteTeam, t: Team): Boolean =
    if (fav.id > 0 && t.id > 0) fav.id == t.id else sameClub(fav.name, t.name) || (fav.alias.isNotEmpty() && sameClub(fav.alias, t.name))

/** A reminder is due from [lead] before kick-off until the match is nearly over, and never for one called off or finished. */
fun reminderDue(f: Fixture, now: Long, lead: Long = 5 * MIN): Boolean = !f.settled && now >= f.kickoff - lead && now < f.kickoff + 100 * MIN

/**
 * What [f] becomes once the scores service says [s], or null when that changes nothing. The scores
 * service may run a little behind and knows no minute, so it only ever moves a match forward: it starts
 * it, adds goals, ends it (and, before kick-off, says when the match has been moved). [apiFresh]: API-Football gave a reading moments ago, which knows better where
 * the match stands. [provisional]: the result held is our own guess, to be confirmed.
 */
fun mergeScore(f: Fixture, s: ScoreLine, apiFresh: Boolean, provisional: Boolean): Fixture? {
    val said = f.copy(status = s.status, elapsed = s.minute, homeGoals = s.homeGoals ?: f.homeGoals, awayGoals = s.awayGoals ?: f.awayGoals)
    fun stage(x: Fixture) = if (x.settled) 2 else if (x.live) 1 else 0
    fun total(x: Fixture) = (x.homeGoals ?: 0) + (x.awayGoals ?: 0)
    val out = when {
        stage(said) < stage(f) -> return null
        stage(said) > stage(f) -> said
        f.settled -> if (provisional) said else return null
        f.live -> {
            val score = if (total(said) > total(f)) said else f
            // Within the match too it only moves forward: running behind, it must not bring half-time back.
            val base = if (apiFresh || phase(said.status) in 1..phase(f.status)) f else said
            base.copy(homeGoals = score.homeGoals, awayGoals = score.awayGoals)
        }
        else -> if (s.kickoff != f.kickoff) f.copy(kickoff = s.kickoff) else return null // not started: only the kick-off time can have moved
    }
    return out.takeIf { it != f }
}

// ------------------------------------------------------------------ finding a match in the TV guide

private val MARKS = Regex("\\p{Mn}+")
private val NOT_WORD = Regex("[^a-z0-9]+")

/** Lower case, no accents, no punctuation: "Bayern München" → "bayern munchen". */
fun plain(text: String): String =
    NOT_WORD.replace(MARKS.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase(), " ").trim()

/** The sport and its competitions, as a guide names them in a football broadcast's title or the start of its text. */
private val FOOTBALL_WORDS = Regex(
    """\b(football|soccer|ligue [12]|premier league|laliga|liga|serie a|bundesliga|eredivisie|champions league|ligue des champions|""" +
        """europa league|ligue europa|conference league|coupe de france|coupe du monde|world cup|ligue des nations|nations league|uefa|fifa|""" +
        // The cups, as French guides and the competitions' own names write them.
        """copa del rey|coupe du roi|fa cup|coupe d angleterre|carabao|league cup|coupe de la ligue|dfb pokal|pokal|coupe d allemagne|coppa italia|coupe d italie)\b""",
)

/**
 * True when a guide's programme is a football broadcast by its own words ("Football : Serie A", "Ligue 1
 * McDonald's"), for a channel Tuner hasn't matched to a fixture. Only the title and the start of the text are
 * read: a news programme can mention football further down.
 */
fun looksLikeFootball(title: String, desc: String?): Boolean =
    FOOTBALL_WORDS.containsMatchIn(plain(title + " " + desc.orEmpty().take(120)))

/**
 * How guides (French ones above all) write the clubs the data provider names differently.
 * Key: the provider's name once [plain]; value: what to look for, separated by "|".
 * A term of five letters or more also matches as the start of a word ("barcelon" finds Barcelone and Barcelona).
 */
private val ALIASES: Map<String, List<String>> = mapOf(
    "paris saint germain" to "paris saint germain|paris sg|psg|paris", "marseille" to "marseille|om", "lyon" to "lyon|ol",
    "saint etienne" to "saint etienne|st etienne|asse", "stade rennais" to "rennes|rennais", "rennes" to "rennes|rennais",
    "stade brestois 29" to "brest", "lille" to "lille|losc", "le havre" to "havre", "paris fc" to "paris fc",
    "real madrid" to "real madrid|r madrid", "atletico madrid" to "atletico|atleti", "barcelona" to "barcelon|barca",
    "athletic club" to "athletic bilbao|bilbao|athletic club", "real sociedad" to "sociedad", "real betis" to "betis",
    "sevilla" to "sevill", "valencia" to "valenc", "celta vigo" to "celta|vigo", "mallorca" to "mallorca|majorque",
    "rayo vallecano" to "rayo|vallecano", "alaves" to "alaves", "espanyol" to "espanyol", "villarreal" to "villarreal",
    "girona" to "girona|gerone", "osasuna" to "osasuna", "getafe" to "getafe", "racing santander" to "santander",
    "deportivo la coruna" to "deportivo|corogne|coruna",
    "manchester city" to "manchester city|man city|city", "manchester united" to "manchester united|man united|man utd|manchester utd",
    "tottenham" to "tottenham|spurs", "wolves" to "wolves|wolverhampton", "nottingham forest" to "nottingham|forest",
    "aston villa" to "aston villa|villa", "crystal palace" to "crystal palace|palace", "west ham" to "west ham",
    "newcastle" to "newcastle", "brighton" to "brighton", "leeds" to "leeds",
    "bayern munchen" to "bayern", "borussia dortmund" to "dortmund", "bayer leverkusen" to "leverkusen",
    "borussia monchengladbach" to "gladbach|monchengladbach", "eintracht frankfurt" to "frankfurt|francfort",
    "1 fc koln" to "koln|cologne", "fsv mainz 05" to "mainz|mayence", "sc freiburg" to "freiburg|fribourg",
    "werder bremen" to "bremen|breme|werder", "vfb stuttgart" to "stuttgart", "rb leipzig" to "leipzig",
    "union berlin" to "union berlin", "vfl wolfsburg" to "wolfsburg", "1899 hoffenheim" to "hoffenheim",
    "fc augsburg" to "augsburg|augsbourg", "hamburger sv" to "hamburg|hambourg", "fc st pauli" to "pauli",
    "sc paderborn 07" to "paderborn", "1 fc heidenheim" to "heidenheim",
    "inter" to "inter", "ac milan" to "ac milan|milan ac|milan", "juventus" to "juventus|juve", "napoli" to "napoli|naples",
    "as roma" to "roma|rome", "lazio" to "lazio", "fiorentina" to "fiorentina|florence", "atalanta" to "atalanta|bergame",
    "bologna" to "bologn", "genoa" to "genoa|genes", "torino" to "torino", "hellas verona" to "veron", "venezia" to "venezia|venise",
    "club brugge kv" to "brugge|bruges", "sporting cp" to "sporting", "fc porto" to "porto", "benfica" to "benfica",
    "psv eindhoven" to "psv|eindhoven", "red bull salzburg" to "salzburg|salzbourg", "fc copenhagen" to "copenhag",
    "slavia praha" to "slavia", "sparta praha" to "sparta", "fk crvena zvezda" to "etoile rouge|crvena|red star",
    "shakhtar donetsk" to "shakhtar|chakhtior", "olympiakos piraeus" to "olympiakos|olympiacos", "dinamo zagreb" to "zagreb",
    "bodo glimt" to "bodo|glimt",
).mapValues { it.value.split('|') }

/** Words too common in club names to identify one. */
private val GENERIC = setOf(
    "fc", "cf", "ac", "as", "sc", "ss", "us", "rc", "cd", "ud", "sv", "kv", "fk", "sk", "bk", "if", "afc", "vfl", "vfb", "tsg", "fsv", "bsc",
    "club", "real", "athletic", "atletico", "sporting", "united", "city", "olympique", "racing", "stade", "union", "saint",
    "de", "del", "la", "le", "les", "the", "and", "calcio", "football", "town", "rovers", "wanderers", "hotspur", "albion",
)

/** The terms that, found in a programme's text, mean it is about [team]. A country's team: all the spellings of the country ("germany", "allemagne"). */
fun teamTerms(team: String): List<String> {
    val name = plain(team)
    ALIASES[name]?.let { return it }
    countryOf(team)?.let { return countryNames(it) }
    val words = name.split(' ').filter { it.length >= 4 && it !in GENERIC && !it.all(Char::isDigit) }
    return words.ifEmpty { listOf(name) }
}

private fun hasTerm(text: String, term: String, stems: Boolean = true): Boolean {
    var i = text.indexOf(term)
    while (i >= 0) {
        val startsWord = i == 0 || text[i - 1] == ' '
        val end = i + term.length
        val endsWord = end == text.length || text[end] == ' '
        // Long terms may be word stems; short ones ("om", "city", "roma") must be the whole word.
        if (startsWord && (endsWord || (stems && term.length >= 5))) return true
        i = text.indexOf(term, i + 1)
    }
    return false
}

/**
 * What says [team] in a text ([plain] already), worked out once to look through many texts: the guide's
 * programmes, the provider's channel names. A country is named in full: "niger" is not the start of "nigeria".
 */
class TeamTerms(team: String) {
    private val terms = teamTerms(team)
    private val stems = !(countryOf(team) != null && plain(team) !in ALIASES)
    fun inText(plainText: String): Boolean = terms.any { hasTerm(plainText, it, stems) }
}

/** [plainText] must already be [plain]. A country is named in full: "niger" is not the start of "nigeria". */
fun mentions(plainText: String, team: String): Boolean = TeamTerms(team).inText(plainText)

/** True when [p] can be the live coverage of a match kicking off at [kickoff]: it must span most of the game. */
fun spansMatch(start: Long, end: Long, kickoff: Long): Boolean =
    start <= kickoff + 10 * 60_000L && start >= kickoff - 3 * 3600_000L && end >= kickoff + 75 * 60_000L

/**
 * True when [p] is the live broadcast of [f]: on air for the match and naming both clubs. The time test
 * is what keeps out a half-hour documentary on "Toulouse-Lautrec in Paris" on the night of Toulouse–Paris.
 */
fun broadcasts(p: Prog, f: Fixture): Boolean {
    if (!spansMatch(p.start, p.end, f.kickoff)) return false
    val text = plain(p.title + " " + p.desc.orEmpty())
    return mentions(text, f.home.name) && mentions(text, f.away.name)
}

/**
 * True when [p] shows [f] again after the event: a programme of an hour or more (the whole match, not a
 * few minutes of highlights) that begins once the match is over and names both clubs. Canal+ and beIN
 * show the night's big match again the next day.
 */
fun showsAgain(p: Prog, f: Fixture): Boolean {
    if (f.settled && !f.finished) return false // postponed, called off: nothing to show again
    if (p.start < f.kickoff + 105 * 60_000L || p.end - p.start < 60 * 60_000L) return false
    val text = plain(p.title + " " + p.desc.orEmpty())
    return mentions(text, f.home.name) && mentions(text, f.away.name)
}

/** Which of several versions of one channel to tune to: Full HD, then HD, the plain one, 4K (heavy), SD. Backups last of their kind. */
fun quality(name: String): Int {
    val t = tokens(name)
    val rank = when {
        "fhd" in t -> 0
        // "RAW" is a provider's word for the broadcaster's own feed passed on untouched: Full HD in practice.
        "fhd+" in t || "fhd++" in t || "raw" in t -> 1
        "hd" in t -> 2
        "4k" in t || "uhd" in t || "hevc" in t -> 6
        "sd" in t -> 8
        "low" in t -> 10
        else -> 4
    }
    return if ("bkp" in t) rank + 1 else rank
}

// ------------------------------------------------------------------ who shows it, according to a TV listing

/** One line of a football TV listing: a match and the broadcasters announced for it. */
data class TvListing(val kickoff: Long, val teams: String, val broadcasters: List<String>, val competition: String?)

private val EVENT = Regex("""itemtype="https://schema\.org/SportsEvent">(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
private val EVENT_TIME = Regex("""itemprop="startDate" content="(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})""")
private val EVENT_NAME = Regex("""itemprop="name">([^<]+)<""")
private val EVENT_CHANNEL = Regex("""alt="match (.*?) foot programme""")
private val EVENT_COMPETITION = Regex("""class="ap">\s*<a[^>]*>([^<]+)</a>""")
private val ENTITY = Regex("&(#\\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);")
private val NAMED = mapOf("amp" to "&", "nbsp" to " ", "eacute" to "é", "egrave" to "è", "ecirc" to "ê", "agrave" to "à", "acirc" to "â",
    "ccedil" to "ç", "iuml" to "ï", "icirc" to "î", "ocirc" to "ô", "ugrave" to "ù", "ucirc" to "û", "uuml" to "ü", "rsquo" to "'", "middot" to "·")

private fun unescape(s: String): String = ENTITY.replace(s) { m ->
    val e = m.groupValues[1]
    when {
        e.startsWith("#x") -> e.drop(2).toIntOrNull(16)?.toChar()?.toString()
        e.startsWith("#") -> e.drop(1).toIntOrNull()?.toChar()?.toString()
        else -> NAMED[e]
    } ?: m.value
}

/**
 * Reads footao.tv's programme page: each match is a schema.org SportsEvent with its start time (French
 * time), "Home · Away", and one logo per broadcaster whose alt text names it.
 */
fun parseFootao(html: String): List<TvListing> {
    val paris = TimeZone.getTimeZone("Europe/Paris")
    return EVENT.findAll(html).mapNotNull { m ->
        val block = m.groupValues[1]
        val t = EVENT_TIME.find(block)?.groupValues?.drop(1)?.map { it.toInt() } ?: return@mapNotNull null
        val name = EVENT_NAME.find(block)?.groupValues?.get(1)?.let(::unescape)?.trim() ?: return@mapNotNull null
        val cal = java.util.Calendar.getInstance(paris).apply { clear(); set(t[0], t[1] - 1, t[2], t[3], t[4]) }
        TvListing(
            kickoff = cal.timeInMillis,
            teams = name,
            broadcasters = EVENT_CHANNEL.findAll(block).map { unescape(it.groupValues[1]).trim() }.filter { it.isNotEmpty() }.distinct().toList(),
            competition = EVENT_COMPETITION.find(block)?.groupValues?.get(1)?.let(::unescape)?.trim(),
        )
    }.toList()
}

/** The listing line for [f], if the listing has it: same evening, both clubs named. */
fun List<TvListing>.forFixture(f: Fixture): TvListing? = firstOrNull { l ->
    kotlin.math.abs(l.kickoff - f.kickoff) <= 30 * 60_000L && plain(l.teams).let { mentions(it, f.home.name) && mentions(it, f.away.name) }
}

private val BRACKETS = Regex("\\([^)]*\\)")
private val NOT_NAME = Regex("[^a-z0-9+]+")
private val QUALITY_WORDS = setOf("low", "sd", "hd", "fhd", "fhd+", "fhd++", "uhd", "4k", "hevc", "h265", "hdr", "bkp", "raw", "vip", "60fps", "50fps")
private val FILLER = setOf("la", "le", "chaine", "tv")

/**
 * The label many providers put in front of every name: a country, a package, a tier ("FR: ", "VIP: ",
 * "PRIME: ", "|FR| ", "TR VIP: "). Short, and closed by a colon or a bar.
 */
private val PROVIDER_TAG = Regex("""^\s*\|?\s*[\p{L}\p{N}+&/ ]{1,8}?\s*[:|]\s*(?=\S)""")

/**
 * Lower-case words of a channel or broadcaster name, accents gone, "+" kept ("Ligue 1+" is not "Ligue 1").
 * Small raised letters are read as the letters they are: "ᴿᴬᵂ" is "raw", "ᴴᴰ" is "hd".
 */
fun tokens(name: String): List<String> =
    NOT_NAME.replace(MARKS.replace(Normalizer.normalize(BRACKETS.replace(name, " "), Normalizer.Form.NFKD), "").lowercase(), " ").trim().split(' ').filter { it.isNotEmpty() }

/**
 * What is left of a name once the provider's label, quality marks and filler are gone: "LIGUE 1+ LA CHAINE FHD",
 * "VIP: LIGUE 1+ ᴿᴬᵂ", "FR: LIGUE1+ HD" and "Ligue 1+" all give "ligue 1+".
 */
fun station(name: String): String =
    tokens(PROVIDER_TAG.replace(name, "")).filter { it !in QUALITY_WORDS && it !in FILLER }.joinToString(" ").replace("ligue1+", "ligue 1+")

private val EXTRA_FEED = Regex("^ligue 1\\+ add (\\d+)$")
private val COMPETITION_WORDS = listOf("liga" to listOf("laliga", "liga"), "serie a" to listOf("serie"), "bundesliga" to listOf("bundesliga"), "premier" to listOf("premier"), "ligue 1" to listOf("ligue"))

/** A line some providers put at the top of a folder as its title, in the shape of a channel: "##### LIGUE 1+ #####". */
fun isSeparator(name: String): Boolean = name.trimStart().startsWith("##")

/**
 * The channels of [pool] (the user's own-country channels, with their folder name) that a listing means by
 * [broadcaster]. Exact station names first ("beIN SPORTS 3", "Canal+ Foot", "Ligue 1+"), then names that
 * end with it (a label the provider put in front without a colon: "FR BEIN SPORTS 3"). Two announcements
 * don't name a channel and get the likely candidates instead: the extra Ligue 1+ feeds ("add. 3" → the
 * "MATCH 3" event channel of the Ligue 1 folder, or the numbered "LIGUE 1+ 4") and plain "DAZN" (the DAZN
 * event channels of that competition).
 */
fun channelsFor(
    broadcaster: String,
    competition: String?,
    pool: List<Pair<Channel, String>>,
    // The pool's names through [station]: four regex passes a name, worked out once for every match of the day.
    stations: List<Pair<Channel, String>> = pool.map { it.first to station(it.first.name) },
): List<Channel> {
    val wanted = station(broadcaster)
    if (wanted.isEmpty()) return emptyList()
    fun named(vararg names: String) = names.flatMap { n -> stations.filter { it.second == n }.map { it.first }.sortedBy { quality(it.name) } }
    // Where the Ligue 1+ channels are numbered, the first one is the main channel.
    val exact = if (wanted == "ligue 1+") named(wanted, "ligue 1+ 1") else named(wanted)
    if (exact.isNotEmpty()) return exact
    EXTRA_FEED.find(wanted)?.let { m ->
        val n = m.groupValues[1].toInt()
        val feeds = pool.filter { "ligue 1" in plain(it.second) }
        val events = listOf(n, n - 1).flatMap { k -> feeds.filter { station(it.first.name) == "match $k" }.map { it.first }.sortedBy { quality(it.name) } }
        return events.ifEmpty { named("ligue 1+ ${n + 1}", "ligue 1+ $n") }
    }
    if (wanted == "dazn") {
        val words = COMPETITION_WORDS.firstOrNull { plain(competition.orEmpty()).contains(it.first) }?.second ?: return emptyList()
        // A name that gives no competition takes its folder's ("DAZN 1" in "DAZN LA LIGA"). A channel put up
        // for one match ("… Séville vs. Málaga … DAZN 2") is not a candidate: this match's is found by its clubs.
        val anyCompetition = COMPETITION_WORDS.flatMap { it.second }
        return pool.filter { (c, folder) ->
            val t = tokens(c.name)
            "dazn" in t && "vs" !in t && (words.any { it in t } || (anyCompetition.none { it in t } && words.any { it in tokens(folder) }))
        }.map { it.first }.sortedBy { quality(it.name) }.take(6)
    }
    // "FR BEIN SPORTS 3": one or two words in front, and the station's name whole at the end.
    return stations.filter { (_, s) -> s.endsWith(" $wanted") && s.length - wanted.length <= 12 }.map { it.first }.sortedBy { quality(it.name) }
}

/**
 * The event channels of [pool] put up for this very match: the ones whose own name gives both clubs
 * ("Live | FC Séville vs. Málaga | LALIGA | FR: DAZN PPV 2"). [plainNames] are the pool's names through [plain].
 */
fun eventChannels(home: String, away: String, pool: List<Pair<Channel, String>>, plainNames: List<String>): List<Channel> {
    val h = TeamTerms(home)
    val a = TeamTerms(away)
    return pool.indices.filter { h.inText(plainNames[it]) && a.inText(plainNames[it]) }.map { pool[it].first }.sortedBy { quality(it.name) }
}

/**
 * Runs [block] (work that doesn't suspend: reading the guide, going through the channels) at background
 * priority, so that the picture and the menus keep the CPU of a weak TV; the thread gets its priority back after.
 */
private inline fun <T> gently(block: () -> T): T {
    val tid = android.os.Process.myTid()
    val was = android.os.Process.getThreadPriority(tid)
    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
    try {
        return block()
    } finally {
        android.os.Process.setThreadPriority(was)
    }
}

/** What the guide said of the day's matches (see [Football.scanGuide]), kept on disk between launches with the copy of the guide it was read from. */
@Serializable
private class SavedScan(val stamp: Long, val at: Long, val ids: List<Int>, val found: Map<Int, List<String>>)

// ------------------------------------------------------------------ the hub

/**
 * Football: today's and tomorrow's matches in the followed competitions (from API-Football, with the
 * user's own free key), which of the user's channels shows each one (from the provider's guide), and
 * the details of a match while it is watched.
 *
 * The free plan allows 100 calls a day, so everything is cached and nothing polls faster than it must:
 * a day's fixtures are one call, a match's events + statistics + line-ups are one call.
 */
class Football(private val repo: Repo, private val scope: CoroutineScope, private val cacheDir: File, private val guide: ProviderGuide) {
    var fixtures by mutableStateOf(emptyList<Fixture>())
        private set

    /** Fixture id → the user's channels showing it, best first. */
    var channels by mutableStateOf(emptyMap<Int, List<Channel>>())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Calls left today, as last reported by the API. */
    var remaining by mutableStateOf<Int?>(null)
        private set

    /** Fixture id → the broadcasters a TV listing announces for it ("Ligue 1+", "DAZN"…), channel or not. */
    var announced by mutableStateOf(emptyMap<Int, List<String>>())
        private set

    /** What the guide scan is doing, for the hub's header. */
    var guideNote by mutableStateOf("")
        private set

    /** League tables and top scorers by competition code, from football-data.org. */
    val tables = mutableStateMapOf<String, List<TableRow>>()
    val scorers = mutableStateMapOf<String, List<ScorerRow>>()
    var tablesError by mutableStateOf<String?>(null)
        private set
    private val tablesLoadedAt = HashMap<String, Long>()
    val hasTablesKey get() = repo.prefs.footballDataKey.isNotBlank()

    /** Bumped whenever new match details arrive, so the screens reading [detail] redraw. */
    var detailVersion by mutableIntStateOf(0)
        private set

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    /** Called when a followed match's score goes up between two readings of the list: the fixture, and whether the home side scored. */
    var onGoal: ((Fixture, Boolean) -> Unit)? = null

    private val previews = HashMap<Int, Preview>()
    private val previewAsked = HashSet<Int>()
    private val snapshots = HashMap<Int, ArrayDeque<Pair<Long, MatchDetail>>>()
    private val detailAsked = HashMap<Int, Long>()
    private val detailBusy = HashSet<Int>()

    /** When a match's statistics were last read in full (from the service, or from disk for a finished one). */
    private val fullAt = HashMap<Int, Long>()

    /**
     * A day's fixtures as held in memory; [at] is when the service was last asked for that day.
     * [fromScores]: made from the scores service because API-Football couldn't be asked; replaced as soon as it can.
     */
    private class DayList(val at: Long, var list: List<Fixture>, val fromScores: Boolean = false)
    private val days = HashMap<String, DayList>()
    private val dayAsked = HashMap<String, Long>()
    private val dayError = HashMap<String, String>()
    private var shownDays = emptyList<String>()

    /** Matches that left the list of matches in play, and when: over, with a result still to confirm. */
    private val ended = HashMap<Int, Long>()
    private var liveAt = 0L
    private var liveJob: Job? = null
    private var listingsTried = 0L

    /** When API-Football last gave a reading of each match: for a while, it knows better than the scores service. */
    private val apiAt = HashMap<Int, Long>()

    /** The matches API-Football itself has reported in play: only those can be told over by its live list. */
    private val apiLive = HashSet<Int>()
    private val marks = mutableStateMapOf<Int, ClockMark>()

    /** The time the clocks on screen are worked out for; moved on by [tick]. */
    private var clockNow by mutableStateOf(System.currentTimeMillis())
    fun tick(now: Long) { clockNow = now }

    /**
     * The clock of [f] as it stands now, in the language of the interface: its minute keeps running between two
     * readings (see [runningClock]), and "HT", "FT", "Live"… are translated here, where every screen reads them.
     */
    fun clock(f: Fixture): String = tr(if (f.status in RUNNING_CODES) runningClock(f, marks[f.id], clockNow) else f.clock)

    /** Notes a reading of [f] that API-Football just gave. */
    private fun mark(f: Fixture, at: Long) {
        apiAt[f.id] = at
        if (f.live) apiLive += f.id
        val minute = f.elapsed
        if (f.status in RUNNING_CODES && minute != null) marks[f.id] = ClockMark(f.status, minute, at) else marks.remove(f.id)
    }

    /** In play with no reading of the clock for the period being played. */
    private fun clockMissing(f: Fixture) = f.status in RUNNING_CODES && marks[f.id]?.status != f.status

    /** The matches the scores service (football-data.org) follows too: their scores cost no API-Football call. */
    private var scoreCovered = emptySet<Int>()
    private var scoresAt = 0L
    private var lines = emptyList<ScoreLine>()

    /** A stand-in fixture's id → the real one, once API-Football has given the day's list. */
    private val aliases = HashMap<Int, Int>()

    /** The id API-Football knows a match by: [id] itself, unless it was a stand-in that has since been replaced. */
    private fun real(id: Int): Int = if (id < 0) aliases[id] ?: id else id

    /** True when today's API-Football allowance is used up: until it comes back, only scores are known. */
    val exhausted: Boolean
        get() {
            remaining // read: recompose when the count moves
            return hasKey && budgetLeft() <= 0
        }

    /** Sets [error], except for "the allowance is used up": that is not a fault, the screens say it their own way. */
    private fun report(e: Exception) {
        error = if (budgetLeft() <= 0) null else e.message ?: e.javaClass.simpleName
    }
    private var scheduleAt = 0L
    private var scoresJob: Job? = null
    private var scanTried = 0L
    private var matchedFor: Any? = null
    private var byGuideId = emptyMap<String, List<Int>>()

    /** Fixture id → guide ids of the channels listing it, from the last scan of the guide. */
    private var found = emptyMap<Int, Set<String>>()
    private var scannedFor = emptySet<Int>()
    private var scannedAt = 0L
    private var listings = emptyList<TvListing>()
    private var listingsAt = 0L
    private var byChannel = emptyMap<String, List<Int>>()
    private var job: Job? = null

    val hasKey get() = repo.prefs.footballKey.isNotBlank()

    private val budgetLock = Any()

    /** The clubs the viewer follows: their matches come first, and are reminded of. */
    var favourites by mutableStateOf(emptyList<FavouriteTeam>())
        private set

    init {
        // What is left of today's allowance is known without asking: Tuner counts its own calls.
        scope.launch {
            val (left, clubs) = withContext(Dispatchers.IO) { budgetLeft() to decodeFavourites(repo.prefs.favouriteTeams) }
            remaining = left
            favourites = clubs
        }
    }

    fun isFavourite(t: Team): Boolean = favourites.any { isTeam(it, t) }

    /** True when one of the followed clubs plays in [f]. */
    fun ours(f: Fixture): Boolean = favourites.isNotEmpty() && (isFavourite(f.home) || isFavourite(f.away))

    /** Follows [t], or stops following it ([national]: a national team, picked from one of its matches). True when it is followed from now on. */
    fun toggleFavourite(t: Team, national: Boolean = false): Boolean {
        val had = favourites.filter { isTeam(it, t) }
        keepFavourites(if (had.isNotEmpty()) favourites - had.toSet() else favourites + FavouriteTeam(t.id, t.name, t.logo, national = national))
        if (had.isEmpty() && national) aheadAt = 0
        return had.isEmpty()
    }

    fun unfollow(fav: FavouriteTeam) = keepFavourites(favourites - fav)

    /** True when the club of a league table's line is followed. The tables come from the scores service, which numbers clubs its own way: names decide. */
    fun follows(row: TableRow): Boolean = favourites.any { namedLike(it, row.team.name) || namedLike(it, row.fullName) }

    /**
     * Follows the club of a table's line, or stops following it: the way to pick a club on a day it doesn't
     * play. It is kept under both its names, so that its matches are recognised whichever service lists them.
     */
    fun toggleFavourite(row: TableRow): Boolean {
        val had = favourites.filter { namedLike(it, row.team.name) || namedLike(it, row.fullName) }
        val picked = if (row.espn) FavouriteTeam(0, row.team.name, row.team.logo, national = true, espn = row.team.id)
            else FavouriteTeam(0, row.team.name, row.team.logo, alias = row.fullName, fd = row.team.id)
        keepFavourites(if (had.isNotEmpty()) favourites - had.toSet() else favourites + picked)
        if (had.isEmpty()) aheadAt = 0 // its coming matches are worth a look now
        return had.isEmpty()
    }

    /** True when a followed club plays in [s], under any of the names the scores service gives its two sides. */
    private fun oursLine(s: ScoreLine): Boolean = favourites.any { fav ->
        (fav.fd > 0 && (s.homeId == fav.fd || s.awayId == fav.fd)) || namedLike(fav, s.homeName) || namedLike(fav, s.home.removeSuffix(s.homeName).trim()) || namedLike(fav, s.awayName) || namedLike(fav, s.away.removeSuffix(s.awayName).trim())
    }

    // ---------------------------------------------------------------- a followed club's own page

    /** A followed club's matches of the last and the coming six weeks as the scores service lists them, oldest first, by the service's number for the club. */
    val clubMatches = mutableStateMapOf<Int, List<ScoreLine>>()
    var clubError by mutableStateOf<String?>(null)
        private set
    private val clubLoadedAt = HashMap<Int, Long>()

    /**
     * The scores service's number for [fav], 0 when it can't be told: the one kept with it, else found by
     * name in the tables and the matches in hand (a club followed from a match only has API-Football's number
     * until the scores service lists one of its matches too).
     */
    fun scoresId(fav: FavouriteTeam): Int {
        if (fav.fd > 0) return fav.fd
        val rows = tables.values.flatten()
        rows.firstOrNull { namedLike(fav, it.team.name) || namedLike(fav, it.fullName) }?.let { return it.team.id }
        // The two services don't always name a club alike ("Lyon", "Olympique Lyonnais"): when the name points
        // at one club only among those of the tables, that is the one. (Two: "Paris" fits PSG and Paris FC, so neither.)
        rows.filter { mentions(plain(it.team.name + " " + it.fullName), fav.name) }.map { it.team.id }.distinct().singleOrNull()?.let { return it }
        for (l in lines.asSequence() + ahead.asSequence()) {
            if (namedLike(fav, l.homeName) || namedLike(fav, l.home.removeSuffix(l.homeName).trim())) return l.homeId
            if (namedLike(fav, l.awayName) || namedLike(fav, l.away.removeSuffix(l.awayName).trim())) return l.awayId
        }
        return 0
    }

    /** ESPN's number for the national team [fav], 0 until it is known: the one kept with it, else found by name in ESPN's list of national teams. */
    fun espnId(fav: FavouriteTeam): Int {
        if (fav.espn > 0) return fav.espn
        espnTeams.firstOrNull { sameClub(it.name, fav.name) || (fav.alias.isNotEmpty() && sameClub(it.name, fav.alias)) }?.let { return it.id }
        return 0
    }

    /**
     * The key of [fav]'s page in [clubMatches]: the scores service's number for a club, minus ESPN's for a
     * national team (the two services' numbers would otherwise meet); 0 while it isn't known.
     */
    fun pageId(fav: FavouriteTeam): Int = if (fav.national) -espnId(fav) else scoresId(fav)

    /** The club's line in its league's table, with the league's code, among the tables read so far; a national team's, in its group. */
    fun standing(fav: FavouriteTeam): Pair<String, TableRow>? {
        if (fav.national) {
            val id = espnId(fav)
            if (id <= 0) return null
            // Its group in the competition of its next match when that one has tables, else the first that has it.
            val next = clubMatches[-id]?.firstOrNull { it.status == "NS" && it.kickoff > System.currentTimeMillis() }?.code
            return NATIONAL_TABLES.map { it.first }.sortedBy { if (it == next) 0 else 1 }
                .firstNotNullOfOrNull { code -> tables[code]?.firstOrNull { it.espn && it.team.id == id }?.let { code to it } }
        }
        val id = scoresId(fav)
        if (id <= 0) return null
        // Its own league rather than the Champions League's table, when both are in hand.
        return tables.entries.sortedBy { if (it.key == "CL") 1 else 0 }.firstNotNullOfOrNull { (code, rows) -> rows.firstOrNull { it.team.id == id }?.let { code to it } }
    }

    /**
     * Reads a followed club's results and coming matches: one request to the scores service (no daily
     * limit), kept for half an hour in memory and on disk. Its league's table is asked for too, for its place in it.
     */
    fun loadClub(fav: FavouriteTeam) {
        if (fav.national) return loadNational(fav)
        val id = scoresId(fav)
        if (!hasTablesKey) return
        if (id <= 0) {
            // Its number is found by name in the league tables: they are read (five requests, kept a quarter of an hour), and the page asks again when they are in.
            val read = TABLE_COMPETITIONS.count { tables[it.first] != null }
            TABLE_COMPETITIONS.forEach { loadTable(it.first) }
            clubError = if (read < TABLE_COMPETITIONS.size) tr("Looking for %s in the league tables…", teamName(fav.name)) else tr("%s is in none of the leagues the scores service follows, so it has no page here.", teamName(fav.name))
            return
        }
        // Found by name: kept with the club from now on.
        if (fav.fd != id) keepFavourites(favourites.map { if (it == fav) it.copy(fd = id) else it })
        val now = System.currentTimeMillis()
        if (now - (clubLoadedAt[id] ?: 0) < 30 * MINUTE) return
        clubLoadedAt[id] = now
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) {
                    val file = File(cacheDir, "football-fd-team-$id.json")
                    val text = if (file.exists() && now - file.lastModified() < 30 * MINUTE) file.readText() else {
                        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                        val url = "https://api.football-data.org/v4/teams/$id/matches?dateFrom=${day.format(Date(now - 45 * DAY))}&dateTo=${day.format(Date(now + 45 * DAY))}"
                        repo.http.newCall(Request.Builder().url(url).header("X-Auth-Token", repo.prefs.footballDataKey).build()).execute().use { res ->
                            if (!res.isSuccessful) throw ProviderException(if (res.code == 429) tr("Too many requests in a minute; try again shortly") else tr("football-data.org answered HTTP %d", res.code))
                            res.body?.string().orEmpty().also { file.writeText(it) }
                        }
                    }
                    parseScoreLines(json.parseToJsonElement(text) as JsonObject).sortedBy { it.kickoff }
                }
                clubMatches[id] = list
                clubError = null
                // Its league: the competition most of its matches are in, the Champions League aside.
                list.filter { it.code.isNotEmpty() && it.code != "CL" }.groupingBy { it.code }.eachCount().maxByOrNull { it.value }?.key?.let { loadTable(it) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                clubLoadedAt.remove(id)
                clubError = e.message ?: e.javaClass.simpleName
            }
        }
    }

    /** The scores service's matches of the ten days to come, read a few times a day for the followed clubs' next match. */
    private var ahead by mutableStateOf(emptyList<ScoreLine>())
    private var aheadAt = 0L

    /**
     * Looks ten days ahead for the followed clubs' next match: one request to the scores service (no daily
     * limit), kept on disk and made again every six hours at most. Without it Home only knows of a match
     * three days before it is played.
     */
    private suspend fun lookAhead() {
        val now = System.currentTimeMillis()
        if (favourites.isEmpty() || now - aheadAt < 6 * HOUR) return
        aheadAt = now
        nationalAhead(now)
        if (!hasTablesKey) return
        try {
            ahead = withContext(Dispatchers.IO) {
                val file = File(cacheDir, "football-ahead.json")
                val text = if (file.exists() && now - file.lastModified() < 6 * HOUR) file.readText() else {
                    val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                    val url = "https://api.football-data.org/v4/matches?dateFrom=${day.format(Date(now))}&dateTo=${day.format(Date(now + 10 * DAY))}"
                    repo.http.newCall(Request.Builder().url(url).header("X-Auth-Token", repo.prefs.footballDataKey).build()).execute().use { res ->
                        if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                        res.body?.string().orEmpty().also { file.writeText(it) }
                    }
                }
                parseScoreLines(json.parseToJsonElement(text) as JsonObject)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            aheadAt = now - 6 * HOUR + 10 * MINUTE // a bonus: tried again in ten minutes, and nothing else waits for it
        }
    }

    private fun keepFavourites(list: List<FavouriteTeam>) {
        favourites = list
        repo.prefs.favouriteTeams = encodeFavourites(list)
        // A followed team's friendlies are shown, the others' aren't.
        publish()
    }

    // ---------------------------------------------------------------- national teams (ESPN's public feed)

    /** ESPN's national teams (number, name, flag): one request, kept a month. */
    private var espnTeams by mutableStateOf(emptyList<Team>())
    private var espnTeamsAt = 0L

    /** The followed national teams' coming matches, as ESPN lists them: Home learns of the next one weeks ahead. */
    private var aheadNational by mutableStateOf(emptyList<ScoreLine>())

    /** An answer of ESPN's feed: from disk while younger than [life], else asked (no key, no daily limit) and kept. */
    private fun espn(path: String, file: String, life: Long): JsonObject {
        val f = File(cacheDir, file)
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < life) runCatching { return json.parseToJsonElement(f.readText()) as JsonObject }
        val request = Request.Builder().url("https://site.api.espn.com/apis/$path").header("User-Agent", "Mozilla/5.0 (Linux; Android TV) Tuner").build()
        return try {
            repo.http.newCall(request).execute().use { res ->
                if (!res.isSuccessful) throw ProviderException(tr("ESPN answered HTTP %d", res.code))
                val text = res.body?.string().orEmpty()
                (json.parseToJsonElement(text) as JsonObject).also { f.writeText(text) }
            }
        } catch (e: IOException) {
            // Out of reach: an old answer beats none.
            if (f.exists()) json.parseToJsonElement(f.readText()) as JsonObject else throw ProviderException(tr("Can't reach ESPN"))
        }
    }

    /** Reads ESPN's list of national teams, unless it is in hand: the friendlies' list holds them all. */
    private suspend fun loadEspnTeams() {
        val now = System.currentTimeMillis()
        if (espnTeams.isNotEmpty() || now - espnTeamsAt < 10 * MINUTE) return
        espnTeamsAt = now
        val teams = withContext(Dispatchers.IO) { runCatching { parseEspnTeams(espn("site/v2/sports/soccer/fifa.friendly/teams?limit=400", "football-espn-teams.json", 30 * DAY)) }.getOrNull() }
        if (!teams.isNullOrEmpty()) espnTeams = teams
    }

    /** ESPN's numbers for the followed national teams, learnt and kept once found. */
    private suspend fun nationalIds(): List<Int> {
        if (favourites.none { it.national }) return emptyList()
        if (favourites.any { it.national && it.espn <= 0 }) {
            loadEspnTeams()
            val known = favourites.map { if (it.national && it.espn <= 0) it.copy(espn = espnId(it)) else it }
            if (known != favourites) keepFavourites(known)
        }
        return favourites.filter { it.national && it.espn > 0 }.map { it.espn }
    }

    /** The followed national teams' coming matches: one request each to ESPN, kept six hours, made with [lookAhead]. */
    private suspend fun nationalAhead(now: Long) {
        val ids = nationalIds()
        aheadNational = withContext(Dispatchers.IO) {
            ids.flatMap { id ->
                runCatching { parseEspnSchedule(espn("site/v2/sports/soccer/all/teams/$id/schedule?fixture=true", "football-espn-next-$id.json", 6 * HOUR)) }.getOrDefault(emptyList())
            }.filter { it.kickoff > now - 3 * HOUR }.distinctBy { it.id }
        }
    }

    /**
     * A followed national team's page: its season's results and its coming matches (two requests to ESPN,
     * kept half an hour), and the group tables it may be in, for its place.
     */
    private fun loadNational(fav: FavouriteTeam) {
        scope.launch {
            if (fav.espn <= 0 && espnId(fav) <= 0) loadEspnTeams()
            val id = espnId(fav)
            if (id <= 0) {
                clubError = if (espnTeams.isEmpty()) tr("Can't reach ESPN") else tr("%s isn't in ESPN's list of national teams, so it has no page here.", teamName(fav.name))
                return@launch
            }
            if (fav.espn != id) keepFavourites(favourites.map { if (it == fav) it.copy(espn = id) else it })
            NATIONAL_TABLES.forEach { loadTable(it.first) }
            val now = System.currentTimeMillis()
            if (now - (clubLoadedAt[-id] ?: 0) < 30 * MINUTE) return@launch
            clubLoadedAt[-id] = now
            try {
                clubMatches[-id] = withContext(Dispatchers.IO) {
                    val played = parseEspnSchedule(espn("site/v2/sports/soccer/all/teams/$id/schedule", "football-espn-team-$id.json", 30 * MINUTE))
                    val coming = parseEspnSchedule(espn("site/v2/sports/soccer/all/teams/$id/schedule?fixture=true", "football-espn-next-$id.json", 30 * MINUTE))
                    (played + coming).distinctBy { it.id }.sortedBy { it.kickoff }
                }
                clubError = null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                clubLoadedAt.remove(-id)
                clubError = e.message ?: e.javaClass.simpleName
            }
        }
    }

    /** Ties a followed club's two identities together, once both services list one of its matches ([f] and [line] are the same match). */
    private fun learn(f: Fixture, line: ScoreLine) {
        if (favourites.isEmpty() || f.id < 0) return
        var changed = false
        val next = favourites.map { fav ->
            val home = isTeam(fav, f.home) || (fav.id <= 0 && sameClub(fav.name, line.homeName))
            if (!home && !(isTeam(fav, f.away) || (fav.id <= 0 && sameClub(fav.name, line.awayName)))) return@map fav
            val team = if (home) f.home else f.away
            val alias = if (home) line.homeName else line.awayName
            val fd = (if (home) line.homeId else line.awayId).takeIf { it > 0 } ?: fav.fd
            if (fav.id == team.id && fav.alias == alias && fav.fd == fd) fav
            else { changed = true; fav.copy(id = team.id, name = team.name, logo = team.logo ?: fav.logo, alias = alias, fd = fd) }
        }
        // A club followed once from a match and once from a table is one club.
        if (changed) keepFavourites(next.distinctBy { if (it.id > 0) it.id.toString() else it.name })
    }

    /**
     * The followed clubs' match to put forward: the one being played, else the next one to come, as far
     * ahead as either service has listed (a match the scores service alone knows of has a negative number).
     */
    fun nextOurs(now: Long): Fixture? {
        val favs = favourites
        if (favs.isEmpty()) return null
        // Home asks several times for every redraw (its colours, its picture, its button), and the answer
        // costs hundreds of name comparisons: it is kept until the lists, the clubs or the minute change.
        val minute = now / MINUTE
        val list = fixtures
        val more = ahead
        val national = aheadNational
        oursMemo?.let { m -> if (m.favs === favs && m.fixtures === list && m.lines === lines && m.ahead === more && m.national === national && m.minute == minute) return m.result }
        return findOurs(now, list, more, national).also { oursMemo = OursMemo(favs, list, lines, more, national, minute, it) }
    }

    private class OursMemo(
        val favs: List<FavouriteTeam>, val fixtures: List<Fixture>, val lines: List<ScoreLine>, val ahead: List<ScoreLine>, val national: List<ScoreLine>,
        val minute: Long, val result: Fixture?,
    )
    private var oursMemo: OursMemo? = null

    private fun findOurs(now: Long, list: List<Fixture>, more: List<ScoreLine>, nationalLines: List<ScoreLine>): Fixture? {
        val known = list.filter { !it.settled && now < it.kickoff + 200 * MINUTE && ours(it) }
        known.filter { inPlay(it, now) }.minByOrNull { it.kickoff }?.let { return it }
        known.minByOrNull { it.kickoff }?.let { return it }
        val followed = favourites.filter { it.national && it.espn > 0 }.mapTo(HashSet()) { it.espn }
        val national = nationalLines.asSequence().filter { it.status == "NS" && it.kickoff > now && (it.homeId in followed || it.awayId in followed) }
        // The cheap test first: most of the lines are results, which no name comparison need be spent on.
        return (lines.asSequence() + more.asSequence()).filter { it.status == "NS" && it.kickoff > now && oursLine(it) }.plus(national)
            .minByOrNull { it.kickoff }?.let(::fixtureOf)
    }

    private fun utcDay(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

    /** Calls Tuner may still make today. The service counts by UTC day, and so does this. */
    private fun budgetLeft(): Int = synchronized(budgetLock) {
        if (repo.prefs.footballCallsDay != utcDay()) DAILY_CAP else (DAILY_CAP - repo.prefs.footballCalls).coerceAtLeast(0)
    }

    /**
     * Takes one call out of today's allowance, or refuses. This is the guarantee that the free plan's 100 a
     * day is never exceeded: every request to the service goes through here first, the count survives
     * restarts, and the cap sits a few below 100 in case the key is also used somewhere else.
     */
    private fun spend(kind: String): Boolean = synchronized(budgetLock) {
        val today = utcDay()
        if (repo.prefs.footballCallsDay != today) { repo.prefs.footballCallsDay = today; repo.prefs.footballCalls = 0; repo.prefs.footballCallKinds = "" }
        if (repo.prefs.footballCalls >= DAILY_CAP) return false
        repo.prefs.footballCalls = repo.prefs.footballCalls + 1
        // What each call was for is kept too, so that "where did they go?" has an answer (Settings › Football).
        val kinds = kindsOf(repo.prefs.footballCallKinds)
        kinds[kind] = (kinds[kind] ?: 0) + 1
        repo.prefs.footballCallKinds = kinds.entries.joinToString(",") { "${it.key}=${it.value}" }
        true
    }

    private fun kindsOf(text: String): LinkedHashMap<String, Int> =
        text.split(',').mapNotNull { p -> p.split('=').takeIf { it.size == 2 }?.let { it[0] to (it[1].toIntOrNull() ?: 0) } }.toMap(LinkedHashMap())

    /** Tuner's own calls today, by what they were for: "2 day lists · 3 live scores · 9 match readings · 1 form guide". */
    fun callsToday(): String {
        remaining // read: recompose after each call
        if (repo.prefs.footballCallsDay != utcDay()) return ""
        val kinds = kindsOf(repo.prefs.footballCallKinds)
        fun n(key: String) = kinds[key]?.takeIf { it > 0 }
        return listOfNotNull(
            n("lists")?.let { plural(it, "%d day list", "%d day lists") }, n("live")?.let { plural(it, "%d look at the live scores", "%d looks at the live scores") },
            n("match")?.let { plural(it, "%d match reading", "%d match readings") }, n("form")?.let { plural(it, "%d form guide", "%d form guides") },
        ).joinToString(" · ")
    }

    /**
     * Brings the fixtures, the TV listing and the guide scan up to date. Cheap to call often: everything is
     * held in memory and on disk, and the service is only asked when [needsCall] finds a reason to.
     * [results] is true when somebody is looking at scores (the hub): only then are results worth a call.
     */
    fun refresh(results: Boolean = true) {
        if (!hasKey || job?.isActive == true) return
        job = scope.launch {
            loading = fixtures.isEmpty()
            // How long each stage took, in the log when the whole is slow (a weak TV, a big guide).
            val t0 = android.os.SystemClock.elapsedRealtime()
            val marks = StringBuilder()
            fun mark(stage: String) { marks.append(stage).append(' ').append(android.os.SystemClock.elapsedRealtime() - t0).append(" ms, ") }
            try {
                val now = System.currentTimeMillis()
                // Today, tomorrow, and last night's results.
                val dates = listOf(day(now), day(now + DAY), day(now - DAY))
                // What is held first, then what the scores service (no daily limit) can add to it; only then is it
                // decided whether a day's list is worth one of API-Football's calls.
                dates.forEach { held(it) }
                shownDays = dates
                publish()
                mark("held")
                // A schedule grown old is checked there too, a few times a day at most.
                val stale = dates.any { d -> days[d]?.let { h -> now - h.at > 12 * HOUR && h.list.any { !it.settled && it.kickoff > now } } == true }
                if (stale && now - scheduleAt > 4 * HOUR) { scheduleAt = now; syncScores(5 * MINUTE, always = true) } else if (results) syncScores(MINUTE)
                mark("scores")
                var failure: IOException? = null
                for ((i, d) in dates.withIndex()) {
                    try { dayList(d, results) } catch (e: IOException) { if (i == 0) failure = e }
                }
                // What API-Football couldn't give (allowance used up, or unreachable), the scores service does:
                // the matches, their state and their score, without statistics.
                if (hasTablesKey && dates.any { days[it]?.fromScores != false }) {
                    syncScores(2 * MINUTE, always = true)
                    standIn(dates)
                }
                publish()
                mark("days")
                lookAhead()
                mark("ahead")
                failure?.let { if (days[dates[0]] == null) throw it }
                error = null
                // Who shows what: a French TV listing first (it knows the channel even when the guide doesn't)…
                if (now - listingsAt > 3 * HOUR && now - listingsTried > 10 * MINUTE) {
                    listingsTried = now
                    withContext(Dispatchers.IO) { runCatching { loadListings() } }.onSuccess { listings = it; listingsAt = System.currentTimeMillis() }
                }
                mark("listings")
                val ids = fixtures.mapTo(HashSet()) { it.id }
                // Just after launch, what an earlier launch found in the same copy of the guide for the same
                // matches still holds: the channels come at once, and the guide isn't read again.
                if (ids.isNotEmpty() && ids != scannedFor) withContext(Dispatchers.IO) { savedScan(ids) }?.let { saved ->
                    found = saved.found.mapValues { it.value.toSet() }; scannedFor = ids; scannedAt = saved.at
                    mark("saved guide")
                }
                rematch(ids)
                mark("match")
                // …then the guide, read again when the fixtures change (a new day) or it has grown old.
                if (ids.isNotEmpty() && (ids != scannedFor || now - scannedAt > 6 * HOUR) && now - scanTried > 10 * MINUTE) {
                    scanTried = now
                    guideNote = tr("Reading your guide to find the channels…")
                    val list = fixtures
                    val scan = withContext(Dispatchers.IO) { runCatching { scanGuide(list) } }
                    scan.onSuccess {
                        found = it; scannedFor = ids; scannedAt = System.currentTimeMillis(); guideNote = ""
                        withContext(Dispatchers.IO) { saveScan(ids, scannedAt, it) }
                    }
                        .onFailure { guideNote = tr("Your guide couldn't be read (%s)", it.message ?: it.javaClass.simpleName) }
                    mark("guide")
                    rematch(ids)
                    mark("match again")
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // With the allowance used up and the scores service filling in, there is nothing wrong to report.
                error = if (budgetLeft() <= 0 && fixtures.isNotEmpty()) null else e.message ?: e.javaClass.simpleName
            } finally {
                loading = false
                val total = android.os.SystemClock.elapsedRealtime() - t0
                if (total > 1000) android.util.Log.i("TunerFootball", "refresh: ${marks}total $total ms (${fixtures.size} matches)")
            }
        }
    }

    /** Works out the channels again, but only when something it depends on has changed. */
    private suspend fun rematch(ids: Set<Int>) {
        val key = listOf(ids, listingsAt, scannedAt, System.identityHashCode(repo.library))
        if (key == matchedFor) return
        match()
        matchedFor = key
        matched = true
    }

    /**
     * True once it has been worked out which channel shows which match. Until then (the first seconds after
     * launch) nobody can tell whether the channel on screen is showing one of the day's matches.
     */
    var matched by mutableStateOf(false)
        private set

    private fun day(millis: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

    /** One day's fixtures: from memory, else from disk, else (or when [needsCall] says so) from the service, one call. */
    private suspend fun held(date: String): DayList? = days[date] ?: withContext(Dispatchers.IO) {
        val file = File(cacheDir, dayFile(date))
        if (file.exists()) runCatching { DayList(file.lastModified(), json.decodeFromString<List<Fixture>>(file.readText())) }.getOrNull() else null
    }?.also { days[date] = it }

    /** Fills the days API-Football gave nothing for with what the scores service last said. */
    private fun standIn(dates: List<String>) {
        if (scoresAt == 0L) return
        for (date in dates) {
            if (days[date]?.fromScores == false) continue
            val list = lines.filter { day(it.kickoff) == date }.map(::fixtureOf)
                .sortedWith(compareBy({ it.kickoff }, { COMPETITIONS.keys.indexOf(it.leagueId) }))
            days[date] = DayList(0, list, fromScores = true)
        }
    }

    private suspend fun dayList(date: String, results: Boolean): List<Fixture> {
        val file = File(cacheDir, dayFile(date))
        val held = held(date)
        val now = System.currentTimeMillis()
        if (held != null && !held.fromScores && !dayListDue(held.list, held.at, now, results, ended, scoreCovered)) return held.list
        // A stand-in list is replaced as soon as API-Football can be asked again, and not before.
        if (held?.fromScores == true && budgetLeft() <= 0) return held.list
        if (held == null && budgetLeft() <= 0) throw ProviderException(tr("Today's free calls to API-Football are used up. They come back at %s.", resetTime()))
        // Whatever the reason, never twice in ten minutes for the same day.
        if (now - (dayAsked[date] ?: 0) < 10 * MINUTE) return held?.list ?: throw ProviderException(dayError[date] ?: tr("Fixtures couldn't be loaded"))
        dayAsked[date] = now
        val favs = favourites
        return try {
            val list = withContext(Dispatchers.IO) {
                // Friendlies: dozens in each international break, kept only for a followed team (nor do the others ask for their results).
                parseFixtures(call("fixtures", "date" to date, "timezone" to TimeZone.getDefault().id)).filter { keeps(it, favs) }.also { list ->
                    file.writeText(json.encodeToString(list))
                    cacheDir.listFiles { f -> OLD_FILES.any { f.name.startsWith(it) } && f.lastModified() < System.currentTimeMillis() - 3 * DAY }?.forEach { it.delete() }
                }
            }
            val before = held?.list.orEmpty().associateBy { it.id }
            val read = System.currentTimeMillis()
            list.forEach { f -> before[f.id]?.let { goals(it, f) }; ended.remove(f.id); mark(f, read) }
            // Whatever was open on a stand-in fixture carries on with the real one.
            if (held?.fromScores == true) list.forEach { f -> scoreFor(f, lines)?.let { aliases[-it.id] = f.id } }
            days[date] = DayList(System.currentTimeMillis(), list)
            list
        } catch (e: IOException) {
            dayError[date] = e.message ?: tr("Fixtures couldn't be loaded")
            held?.list ?: throw e // yesterday's news beats none
        }
    }

    /** Puts the days on screen together, in kick-off order. */
    private fun publish() {
        val favs = favourites
        fixtures = shownDays.flatMap { days[it]?.list.orEmpty() }.filter { keeps(it, favs) }.distinctBy { it.id }.sortedBy { it.kickoff }
    }

    /** Every match of the followed competitions is shown, except the friendlies of teams nobody follows. */
    private fun keeps(f: Fixture, favs: List<FavouriteTeam>): Boolean =
        f.leagueId != FRIENDLIES || favs.any { isTeam(it, f.home) || isTeam(it, f.away) }

    /** Takes a fresher reading of some matches into the lists on screen. Returns the days that changed. */
    private fun absorb(fresh: List<Fixture>): List<String> {
        if (fresh.isEmpty()) return emptyList()
        val byId = fresh.associateBy { it.id }
        val changed = ArrayList<String>()
        for ((date, d) in days) {
            if (d.list.none { it.id in byId }) continue
            d.list = d.list.map { old -> byId[old.id]?.also { goals(old, it) } ?: old }
            changed += date
        }
        publish()
        return changed
    }

    /**
     * Scores and results from football-data.org, unless that was done less than [maxAge] ms ago: it has no
     * daily limit (ten requests a minute), so whatever it can say is not asked of API-Football. One request
     * covers every competition it shares with the hub, three days of them.
     */
    fun refreshScores(maxAge: Long) {
        if (scoresJob?.isActive == true || job?.isActive == true) return
        scoresJob = scope.launch { syncScores(maxAge) }
    }

    /**
     * ESPN's scoreboard for the followed competitions football-data.org lacks ([ESPN_SCORES]), for the days with one
     * of their matches in play or just over: a request per competition and day, free, and none at all while none
     * is on. Kept 45 s, so that the screens asking at once share it. One that fails is left out, and its matches
     * fall back on API-Football as before.
     */
    private fun espnScores(now: Long): List<ScoreLine> {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val wanted = fixtures.filter { it.leagueId in ESPN_SCORES && ((!it.settled && now >= it.kickoff) || it.id in ended) }
            .mapTo(LinkedHashSet()) { it.leagueId to day.format(Date(it.kickoff)) }
        return wanted.flatMap { (league, date) ->
            val slug = ESPN_SCORES.getValue(league)
            runCatching { parseEspnBoard(espn("site/v2/sports/soccer/$slug/scoreboard?dates=$date", "football-board-$slug-$date.json", 45_000L), slug, league) }
                .getOrDefault(emptyList())
        }
    }

    private suspend fun syncScores(maxAge: Long, always: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!hasTablesKey || now - scoresAt < maxAge) return
        // Nothing to learn while every match is either over and settled or still to come ([always]: except its kick-off time).
        if (!always && fixtures.none { (!it.settled && now >= it.kickoff) || it.id in ended }) return
        scoresAt = now
        try {
            val lines = withContext(Dispatchers.IO) {
                val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                val url = "https://api.football-data.org/v4/matches?dateFrom=${day.format(Date(now - 2 * DAY))}&dateTo=${day.format(Date(now + 3 * DAY))}"
                repo.http.newCall(Request.Builder().url(url).header("X-Auth-Token", repo.prefs.footballDataKey).build()).execute().use { res ->
                    if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                    parseScoreLines(json.parseToJsonElement(res.body?.string().orEmpty()) as JsonObject)
                }
            }
            // The Europa League and the cups, from ESPN. Kept apart from football-data.org's lines: its clubs' numbers
            // are another service's, which nothing else here must take for that one's.
            val board = withContext(Dispatchers.IO) { espnScores(now) }
            val at = System.currentTimeMillis()
            this.lines = lines
            standIn(shownDays.filter { days[it]?.fromScores == true })
            val covered = HashSet<Int>()
            val fresh = fixtures.mapNotNull { f ->
                val espn = f.leagueId in ESPN_SCORES
                val line = scoreFor(f, if (espn) board else lines) ?: return@mapNotNull null
                covered += f.id
                if (!espn) learn(f, line)
                mergeScore(f, line, apiFresh = at - (apiAt[f.id] ?: 0) < 3 * MINUTE, provisional = f.id in ended)
            }
            scoreCovered = covered
            fresh.filter { it.settled }.forEach { ended.remove(it.id) }
            val changed = absorb(fresh)
            // Kept on disk too (with the date of the last real list), so that a restart doesn't ask API-Football for results already known.
            if (changed.isNotEmpty()) withContext(Dispatchers.IO) {
                for (date in changed) runCatching {
                    val d = days[date]?.takeIf { !it.fromScores } ?: return@runCatching
                    val file = File(cacheDir, dayFile(date))
                    file.writeText(json.encodeToString(d.list))
                    file.setLastModified(d.at)
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // The scores service is a bonus: without it, API-Football is asked as before.
            scoreCovered = emptySet()
        }
    }

    /** Reports the goals a new reading reveals, for a match in play (an old result catching up is no news). */
    private fun goals(old: Fixture, new: Fixture) {
        if (!new.live) return
        if ((new.homeGoals ?: 0) > (old.homeGoals ?: 0)) onGoal?.invoke(new, true)
        if ((new.awayGoals ?: 0) > (old.awayGoals ?: 0)) onGoal?.invoke(new, false)
    }

    /** True while [f] can be on the pitch: from kick-off until well past any extra time, unless known to be over. */
    fun inPlay(f: Fixture, now: Long = System.currentTimeMillis()): Boolean = !f.settled && now in f.kickoff..f.kickoff + 200 * MINUTE

    /**
     * Scores, clocks and events of every match in play, in ONE call whatever their number; skipped when that
     * was done less than [maxAge] ago or when no followed match can be on. It feeds the hub, the summary of
     * every match panel and the goal alerts at once.
     */
    fun refreshLive(maxAge: Long, clock: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!hasKey || liveJob?.isActive == true || fixtures.none { inPlay(it, now) }) return
        // When the scores service follows every match in play, there is nothing left to ask here, except
        // ([clock]) the minute of a half whose clock hasn't been read yet: once read, it runs on its own.
        if (SCORES_ARE_LIVE && hasTablesKey && fixtures.none { inPlay(it, now) && (it.id !in scoreCovered || (clock && clockMissing(it))) }) return
        val left = budgetLeft()
        // Further apart as the day's allowance runs down; with little left it is kept for what the viewer opens.
        val pace = if (left > 50) maxAge else if (left > 30) maxAge * 2 else if (left > 15) maxAge * 4 else return
        if (now - liveAt < pace) return
        liveAt = now
        liveJob = scope.launch {
            try {
                val live = withContext(Dispatchers.IO) { parseLive(call("fixtures", "live" to "all", "timezone" to TimeZone.getDefault().id)) }
                val at = System.currentTimeMillis()
                val seen = live.mapTo(HashSet()) { it.fixture.id }
                // A match that was in play and no longer is has ended. The day's list confirms the result later.
                // (Only for those this service had in play: the scores service may start a match a little early.)
                val gone = fixtures.filter { it.live && it.id !in seen && it.id in apiLive }.map { it.copy(status = "FT") }
                gone.forEach { ended[it.id] = at }
                live.forEach { mark(it.fixture, at) }
                absorb(live.map { it.fixture } + gone)
                // What is already known of a match (statistics, line-ups) stays; its score and events move on.
                for (d in live) keep(d.fixture.id, snapshots[d.fixture.id]?.lastOrNull()?.second?.copy(fixture = d.fixture, events = d.events) ?: d, at)
                for (f in gone) snapshots[f.id]?.lastOrNull()?.second?.let { keep(f.id, it.copy(fixture = f), at) }
                detailVersion++
                error = null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                report(e)
            }
        }
    }

    private fun keep(id: Int, detail: MatchDetail, at: Long) {
        val list = snapshots.getOrPut(id) { ArrayDeque() }
        list.addLast(at to detail)
        while (list.size > 8) list.removeFirst()
    }

    private fun call(path: String, vararg query: Pair<String, String>): JsonObject {
        val base = repo.prefs.footballBase.ifBlank { "https://v3.football.api-sports.io" }.trimEnd('/')
        val url = "$base/$path".toHttpUrlOrNull()?.newBuilder()?.apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }?.build()
            ?: throw ProviderException(tr("The football data address isn't valid"))
        val request = Request.Builder().url(url).header("x-apisports-key", repo.prefs.footballKey).build()
        val kind = when { path == "predictions" -> "form"; query.any { it.first == "live" } -> "live"; query.any { it.first == "id" } -> "match"; else -> "lists" }
        if (!spend(kind)) {
            scope.launch { remaining = 0 }
            throw ProviderException(tr("Today's free calls to API-Football are used up. They come back at %s.", resetTime()))
        }
        val response = try {
            repo.http.newCall(request).execute()
        } catch (e: IOException) {
            throw ProviderException(tr("Can't reach the football data service"))
        }
        response.use { res ->
            // The service's own count wins when it is lower than ours (the key may be used elsewhere too).
            val theirs = res.header("x-ratelimit-requests-remaining")?.toIntOrNull()
            // It counts every use of the key, Tuner's or not: adopt its figure whenever it has seen more calls than we have.
            if (theirs != null) synchronized(budgetLock) { repo.prefs.footballCalls = maxOf(repo.prefs.footballCalls, 100 - theirs) }
            val left = minOf(budgetLeft(), theirs ?: Int.MAX_VALUE)
            scope.launch { remaining = left }
            val root = runCatching { json.parseToJsonElement(res.body?.string().orEmpty()) as? JsonObject }.getOrNull()
                ?: throw ProviderException(tr("The football data service sent something unreadable (HTTP %d)", res.code))
            footballError(root)?.let {
                // The service itself says the day's allowance is gone (the key is used elsewhere too): take its word.
                if (it.contains("request limit", true)) {
                    synchronized(budgetLock) { repo.prefs.footballCalls = maxOf(repo.prefs.footballCalls, DAILY_CAP) }
                    scope.launch { remaining = 0 }
                }
                throw ProviderException(it)
            }
            return root
        }
    }

    /** Local time at which the service's day (UTC) starts again. */
    fun resetTime(): String {
        val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            add(java.util.Calendar.DAY_OF_YEAR, 1); set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
        }
        return SimpleDateFormat("HH:mm", Locale.US).format(cal.time)
    }

    // ---------------------------------------------------------------- tables and scorers (football-data.org)

    fun loadTable(code: String) = if (isEspnCode(code)) loadEspnTable(code) else loadFromFootballData(code, scorers = false)
    fun loadScorers(code: String) { if (!isEspnCode(code)) loadFromFootballData(code, scorers = true) }

    /** A national teams' competition's group tables, from ESPN (no key, no daily limit): kept half an hour. */
    private fun loadEspnTable(slug: String) {
        val key = "espn-$slug"
        val now = System.currentTimeMillis()
        if (now - (tablesLoadedAt[key] ?: 0) < 30 * MINUTE) return
        tablesLoadedAt[key] = now
        scope.launch {
            try {
                tables[slug] = withContext(Dispatchers.IO) { parseEspnStandings(espn("v2/sports/soccer/$slug/standings", "football-espn-standings-$slug.json", 30 * MINUTE)) }
                tablesError = null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                tablesLoadedAt.remove(key)
                tablesError = e.message ?: e.javaClass.simpleName
            }
        }
    }

    /** No daily limit here (ten requests a minute), but tables only change after matches: kept on disk for hours. */
    private fun loadFromFootballData(code: String, scorers: Boolean) {
        val what = if (scorers) "scorers" else "standings"
        val key = "$what-$code"
        val now = System.currentTimeMillis()
        // No daily limit on this service: fresh enough to show a table moved by the afternoon's matches.
        val life = if (scorers) HOUR else 15 * MINUTE
        if (!hasTablesKey || now - (tablesLoadedAt[key] ?: 0) < life) return
        tablesLoadedAt[key] = now
        scope.launch {
            try {
                val root = withContext(Dispatchers.IO) {
                    val file = File(cacheDir, "football-fd-$key.json")
                    if (file.exists() && System.currentTimeMillis() - file.lastModified() < life) return@withContext json.parseToJsonElement(file.readText()) as JsonObject
                    val request = Request.Builder().url("https://api.football-data.org/v4/competitions/$code/$what" + if (scorers) "?limit=30" else "")
                        .header("X-Auth-Token", repo.prefs.footballDataKey).build()
                    val text = repo.http.newCall(request).execute().use { res ->
                        val body = res.body?.string().orEmpty()
                        if (!res.isSuccessful) {
                            val said = runCatching { (json.parseToJsonElement(body) as JsonObject).str("message") }.getOrNull()
                            throw ProviderException(if (res.code == 429) tr("Too many requests in a minute; try again shortly") else said ?: tr("football-data.org answered HTTP %d", res.code))
                        }
                        body
                    }
                    file.writeText(text)
                    json.parseToJsonElement(text) as JsonObject
                }
                if (scorers) this@Football.scorers[code] = parseScorers(root) else tables[code] = parseStandings(root)
                tablesError = null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                tablesLoadedAt.remove(key)
                tablesError = e.message ?: e.javaClass.simpleName
            }
        }
    }

    /**
     * Reads the provider's whole guide (tens of MB, one download kept for six hours) and notes, for each
     * fixture, the channels with a programme around kick-off that names both clubs. Matches are often
     * only listed on a foreign sports channel, so every visible channel is looked at; nothing but the
     * hits is kept in memory.
     */
    private suspend fun scanGuide(list: List<Fixture>): Map<Int, Set<String>> {
        if (providerGuideUrl(repo.playlist) == null) return emptyMap()
        // The same copy of the guide the Guide and Search read (see [ProviderGuide]): one download for all of them.
        val file = guide.get() ?: throw IOException(tr("the provider didn't send it"))
        val wanted = repo.library.visibleChannels.mapNotNullTo(HashSet()) { it.epgId?.takeIf(String::isNotBlank) }
        val from = list.minOf { it.kickoff } - 3 * HOUR
        val to = list.maxOf { it.kickoff } + HOUR
        val out = HashMap<Int, HashSet<String>>()
        // The same test as [broadcasts], with each club's terms worked out once rather than for every programme.
        val terms = list.associate { it.id to (TeamTerms(it.home.name) to TeamTerms(it.away.name)) }
        // The fast reader the Guide and Search use: a programme's texts are only built when it is on during a match.
        gently {
            file.inputStream().let(::maybeGunzip).use { input ->
                scanProgrammes(input, from, to, { it in wanted }) { b ->
                    val on = list.filter { spansMatch(b.start, b.end, it.kickoff) }
                    if (on.isEmpty()) return@scanProgrammes
                    val text = plain(b.title().orEmpty() + " " + b.desc().orEmpty())
                    for (f in on) {
                        val (home, away) = terms.getValue(f.id)
                        if (home.inText(text) && away.inText(text)) out.getOrPut(f.id) { HashSet() } += b.channel
                    }
                }
            }
        }
        return out
    }

    private val scanFile get() = File(cacheDir, "football-guide-scan.json")

    /** The guide's findings saved at an earlier launch, when they are for these matches and this copy of the guide. */
    private fun savedScan(ids: Set<Int>): SavedScan? = runCatching {
        json.decodeFromString<SavedScan>(scanFile.readText()).takeIf { it.ids.toSet() == ids && it.stamp == guide.stamp() && it.stamp > 0 }
    }.getOrNull()

    private fun saveScan(ids: Set<Int>, at: Long, found: Map<Int, Set<String>>) {
        runCatching { scanFile.writeText(json.encodeToString(SavedScan(guide.stamp(), at, ids.toList(), found.mapValues { it.value.toList() }))) }
    }

    /** The football TV listing, fetched at most every three hours and kept on disk between launches. */
    private fun loadListings(): List<TvListing> {
        val file = File(cacheDir, "football-listing.html")
        if (!file.exists() || System.currentTimeMillis() - file.lastModified() > 3 * HOUR) {
            try {
                val request = Request.Builder().url(LISTING_URL).header("User-Agent", "Mozilla/5.0 (Linux; Android TV) Tuner").build()
                repo.http.newCall(request).execute().use { res ->
                    if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                    file.writeText(res.body?.string().orEmpty())
                }
            } catch (e: Exception) {
                if (!file.exists()) throw e
            }
        }
        return parseFootao(file.readText())
    }

    /** True for a folder of [country]'s channels: "FR SPORTS", "FR| SPORT HD/4K", "LIGUE 1+ FRANCE…" for FR. */
    private fun folderOf(country: String, name: String): Boolean {
        val text = plain(name)
        return country.lowercase() in text.split(' ') || plain(Locale("", country).getDisplayCountry(Locale.ENGLISH)) in text ||
            plain(Locale("", country).displayCountry) in text
    }

    /**
     * True for the folders to look in first: those of the country the TV listing is written for (its
     * broadcasters are that country's channels, whatever language the device is set to) and those of the
     * device's own country.
     */
    private fun homeFolder(name: String): Boolean =
        folderOf(LISTING_COUNTRY, name) || Locale.getDefault().country.let { it.isNotBlank() && it != LISTING_COUNTRY && folderOf(it, name) }

    /**
     * Puts together, for each fixture, the user's channels to offer and in which order: first the
     * channels the TV listing names (own-country broadcasters, found by name: they are suggested even
     * when the guide says nothing), then the channels whose guide lists the match, own country first.
     */
    /**
     * What [match] needs of each channel, worked out once per channel list rather than for every match: the
     * channels of the listing's country (by folder: a few dozen tests, not thousands), their station names and
     * plain names, and the channels by guide id.
     */
    private class Pool(
        val lib: Library,
        val pool: List<Pair<Channel, String>>,
        val homeKeys: Set<String>,
        val firstKeys: Set<String>,
        val byId: Map<String, List<Channel>>,
        val stations: List<Pair<Channel, String>>,
        val plainNames: List<String>,
    )

    @Volatile private var pooled: Pool? = null

    private fun poolOf(lib: Library): Pool {
        pooled?.takeIf { it.lib === lib }?.let { return it }
        val visible = lib.visibleChannels.filter { !isSeparator(it.name) }
        fun folder(c: Channel) = lib.categoryByKey[c.categoryKey]?.name.orEmpty()
        val homeFolders = HashMap<String, Boolean>()
        val home = visible.filter { c -> homeFolders.getOrPut(c.categoryKey) { homeFolder(folder(c)) } }.map { it to folder(it) }
        val pool = home.ifEmpty { visible.map { it to folder(it) } }
        // The listing's country comes first in every list: with a provider that has the whole world's
        // channels, the French ones are the ones a French listing is about.
        val firstFolders = HashMap<String, Boolean>()
        val firstKeys = home.filter { (c, name) -> firstFolders.getOrPut(c.categoryKey) { folderOf(LISTING_COUNTRY, name) } }.mapTo(HashSet()) { it.first.key }
        return Pool(
            lib, pool, home.mapTo(HashSet()) { it.first.key }, firstKeys,
            visible.filter { !it.epgId.isNullOrBlank() }.groupBy { it.epgId!! },
            pool.map { it.first to station(it.first.name) }, pool.map { plain(it.first.name) },
        ).also { pooled = it }
    }

    private suspend fun match() {
        val list = fixtures
        if (list.isEmpty()) return
        val hits = found
        val tv = listings
        val lib = repo.library
        val result = withContext(Dispatchers.Default) { gently {
            val p = poolOf(lib)
            val pool = p.pool
            val homeKeys = p.homeKeys
            val firstKeys = p.firstKeys
            val byId = p.byId
            val byFixture = HashMap<Int, List<Channel>>()
            val names = HashMap<Int, List<String>>()
            val guideIndex = HashMap<String, ArrayList<Int>>()
            val channelIndex = HashMap<String, ArrayList<Int>>()
            val poolNames = p.plainNames
            for (f in list) {
                val line = tv.forFixture(f)
                if (line != null && line.broadcasters.isNotEmpty()) names[f.id] = line.broadcasters
                // One station often comes in several versions (SD, HD, FHD…): the best of each first, the rest after.
                // The stations the listing names, then the event channels put up for this very match, then
                // the guesses (plain "DAZN" names no channel: its channels for that competition are tried).
                val (guessed, sure) = line?.broadcasters.orEmpty().partition { station(it) == "dazn" }
                val named = (sure.map { channelsFor(it, line?.competition ?: f.league, pool, p.stations) } +
                    listOf(eventChannels(f.home.name, f.away.name, pool, poolNames)) +
                    guessed.map { channelsFor(it, line?.competition ?: f.league, pool, p.stations) }).filter { it.isNotEmpty() }
                val ids = hits[f.id].orEmpty()
                ids.forEach { guideIndex.getOrPut(it) { ArrayList() } += f.id }
                val listed = ids.mapNotNull { byId[it] }.map { g -> g.sortedBy { quality(it.name) } }
                    .sortedWith(compareBy({ g -> if (g.any { it.key in homeKeys }) 0 else 1 }, { g -> g.minOf { it.sort } }))
                val groups = named + listed
                val ordered = (groups.map { it.first() } + groups.flatMap { it.drop(1) }).distinctBy { it.key }
                    .sortedBy { if (it.key in firstKeys) 0 else 1 }
                if (ordered.isNotEmpty()) byFixture[f.id] = ordered
                ordered.forEach { channelIndex.getOrPut(it.key) { ArrayList() } += f.id }
            }
            listOf(byFixture, names, guideIndex, channelIndex)
        } }
        @Suppress("UNCHECKED_CAST")
        run {
            channels = result[0] as Map<Int, List<Channel>>
            announced = result[1] as Map<Int, List<String>>
            byGuideId = result[2] as Map<String, List<Int>>
            byChannel = result[3] as Map<String, List<Int>>
        }
    }

    /** The match on [ch] around [now], if it is one of the fixtures we follow. */
    fun fixtureOn(ch: Channel, now: Long): Fixture? {
        val ids = byChannel[ch.key] ?: ch.epgId?.let { byGuideId[it] } ?: return null
        return fixtures.firstOrNull { it.id in ids && onAir(it, now) }
    }

    /** From a little before kick-off to the end of a long evening's broadcast: when a channel can be showing [f] live. */
    fun onAir(f: Fixture, now: Long): Boolean = now in f.kickoff - 20 * MINUTE..f.kickoff + 150 * MINUTE

    private var againFor: Pair<Prog, List<Fixture>>? = null
    private var againIs: Fixture? = null

    /**
     * The past match the programme [p] is showing again (see [showsAgain]): one of the hub's own, last night's
     * or today's. The player asks on every redraw, so the answer is kept until the programme or the list changes.
     */
    fun shownAgain(p: Prog?): Fixture? {
        if (p == null) return null
        val list = fixtures
        againFor?.let { (prog, of) -> if (prog == p && of === list) return againIs }
        return list.lastOrNull { showsAgain(p, it) }.also { againFor = p to list; againIs = it }
    }

    fun fixture(id: Int): Fixture? = fixtures.firstOrNull { it.id == id } ?: real(id).takeIf { it != id }?.let { r -> fixtures.firstOrNull { it.id == r } }

    /** What is known before kick-off, once [loadPreview] has fetched it. */
    fun preview(id: Int): Preview? {
        detailVersion
        return previews[real(id)]
    }

    /** One call per match, ever: the answer doesn't change before kick-off and is kept on disk. */
    fun loadPreview(of: Int) {
        val id = real(of)
        // A stand-in fixture has no number API-Football knows; with the allowance used up there is nobody to ask.
        if (id < 0 || !hasKey || id in previews) return
        if (budgetLeft() <= 0 && !File(cacheDir, "football-preview-$id.json").exists()) return
        if (!previewAsked.add(id)) return
        scope.launch {
            try {
                val file = File(cacheDir, "football-preview-$id.json")
                val preview = withContext(Dispatchers.IO) {
                    val root = if (file.exists()) json.parseToJsonElement(file.readText()) as JsonObject
                    else call("predictions", "fixture" to id.toString()).also { file.writeText(it.toString()) }
                    parsePreview(root)
                } ?: return@launch
                previews[id] = preview
                detailVersion++
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                previewAsked.remove(id)
                report(e)
            }
        }
    }

    /**
     * The details of a match for a viewer whose stream runs [delay] ms behind the stadium: data that doesn't
     * wait would announce every goal before the picture shows it. The newest reading is given when it gives
     * nothing away (see [revealsNothing]: no goal in the last minutes), else the newest one that is old enough.
     */
    fun detail(id: Int, delay: Long): MatchDetail? {
        detailVersion // read: recompose when new data lands
        val list = snapshots[real(id)] ?: return null
        val asOf = System.currentTimeMillis() - delay
        return list.lastOrNull { it.first <= asOf || revealsNothing(it.second, delay) }?.second
    }

    /** True once something has been read about [id], shown yet or not. */
    fun hasReading(id: Int): Boolean {
        detailVersion
        return snapshots[real(id)]?.isNotEmpty() == true
    }

    /** Seconds until [detail] has something to show for a live match just opened. */
    fun waitFor(id: Int, delay: Long): Int {
        detailVersion
        val first = snapshots[real(id)]?.firstOrNull()?.first ?: return (delay / 1000).toInt()
        return ((first + delay - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0)
    }

    /** True once the line-ups of [id] are in: before kick-off there is nothing else to wait for. */
    fun lineupsKnown(id: Int): Boolean = snapshots[real(id)]?.lastOrNull()?.second?.let { it.home != null || it.away != null } == true

    /**
     * Statistics, line-ups and player ratings of one match (one call), unless that was done less than
     * [minInterval] ms ago. A finished match is read once and then kept on disk. [background] marks the looks
     * nobody asked for (a match merely being watched): they are the first to go when the allowance runs low.
     */
    fun refreshDetail(of: Int, minInterval: Long, background: Boolean = false) {
        val id = real(of)
        if (id < 0 || !hasKey || !detailBusy.add(id)) return
        scope.launch {
            try {
                val file = File(cacheDir, "football-detail-$id.json")
                if (snapshots[id]?.lastOrNull()?.second?.full != true) {
                    // A finished match read in an earlier session costs nothing.
                    val stored = withContext(Dispatchers.IO) {
                        if (file.exists()) runCatching { parseMatchDetail(json.parseToJsonElement(file.readText()) as JsonObject)?.let { it to file.lastModified() } }.getOrNull() else null
                    }
                    if (stored != null) {
                        keep(id, stored.first, stored.second)
                        fullAt[id] = stored.second
                        absorb(listOf(stored.first.fixture))
                        detailVersion++
                    }
                }
                val last = snapshots[id]?.lastOrNull()?.second
                val now = System.currentTimeMillis()
                if (budgetLeft() <= 0) return@launch // nobody to ask until the allowance comes back
                if (last?.full == true && last.fixture.settled) {
                    // Over and read in full. Ratings are still corrected for a while after the whistle: one last look, later.
                    val due = last.fixture.kickoff + 150 * MINUTE
                    if (now < due || (fullAt[id] ?: 0) >= due) return@launch
                } else {
                    val asked = detailAsked[id]
                    val left = budgetLeft()
                    if (background && left <= 30) return@launch
                    if (asked != null) {
                        val base = minInterval.coerceAtMost(DAY)
                        // Further apart as the day's allowance runs down; near the end, only the first look at a match.
                        var pace = if (left > 50) base else if (left > 30) base * 2 else if (left > 15) maxOf(base * 3, 6 * MINUTE) else return@launch
                        // Nothing moves during the break.
                        if (last?.fixture?.status == "HT") pace = maxOf(pace, 5 * MINUTE)
                        if (now - asked < pace) return@launch
                    }
                }
                detailAsked[id] = now
                val (detail, text) = withContext(Dispatchers.IO) {
                    val root = call("fixtures", "id" to id.toString(), "timezone" to TimeZone.getDefault().id)
                    parseMatchDetail(root) to root.toString()
                }
                detail ?: return@launch
                val at = System.currentTimeMillis()
                keep(id, detail, at)
                fullAt[id] = at
                mark(detail.fixture, at)
                ended.remove(id)
                absorb(listOf(detail.fixture))
                if (detail.fixture.finished) withContext(Dispatchers.IO) { runCatching { file.writeText(text) } }
                detailVersion++
                error = null
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                report(e)
            } finally {
                detailBusy.remove(id)
            }
        }
    }

    /** New key or new playlist: start again. */
    fun reset() {
        job?.cancel()
        clubMatches.clear(); clubLoadedAt.clear(); clubError = null
        fixtures = emptyList(); channels = emptyMap(); announced = emptyMap(); byGuideId = emptyMap(); byChannel = emptyMap()
        found = emptyMap(); scannedFor = emptySet(); scannedAt = 0; listings = emptyList(); listingsAt = 0
        snapshots.clear(); detailAsked.clear(); fullAt.clear(); previews.clear(); previewAsked.clear(); error = null; remaining = null
        days.clear(); dayAsked.clear(); dayError.clear(); apiAt.clear(); apiLive.clear(); marks.clear(); scoreCovered = emptySet(); scoresAt = 0; scheduleAt = 0; lines = emptyList(); ahead = emptyList(); aheadAt = 0; aheadNational = emptyList(); aliases.clear(); shownDays = emptyList(); ended.clear(); liveAt = 0; matchedFor = null; matched = false; listingsTried = 0; scanTried = 0
        cacheDir.listFiles { f -> f.name.startsWith("football-") }?.forEach { it.delete() }
    }

    private companion object {
        /** The free plan allows 100 calls a day; Tuner stops at 95. */
        const val DAILY_CAP = 95

        /** A French listing of football on TV, used only to learn which broadcaster has which match. */
        const val LISTING_URL = "https://www.footao.tv/"

        /** The listing is the French one: the broadcasters it names are French channels. */
        const val LISTING_COUNTRY = "FR"
        /**
         * football-data.org's scores replace API-Football's shared "matches in play" call for the competitions
         * both follow, and ESPN's scoreboard for the Europa League and the cups ([ESPN_SCORES]): the viewer would
         * rather have a score a little late than spend the day's calls on it. API-Football is still asked
         * whenever neither service answers.
         */
        const val SCORES_ARE_LIVE = true

        /**
         * A day's list, as kept on disk: only the followed competitions' matches. Named anew when the hub
         * follows more competitions (the cups, in 0.8.4), so that the first list asked for brings them in
         * rather than the day kept without them. The old files go with the others below, three days on.
         */
        fun dayFile(date: String) = "football-day-$date.json"

        /** Kept for three days, then deleted (the days' lists under their former name start "football-2"). */
        val OLD_FILES = listOf("football-2", "football-day-", "football-board-", "football-preview-", "football-detail-")
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val DAY = 24 * HOUR
    }
}
