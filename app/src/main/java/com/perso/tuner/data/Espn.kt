package com.perso.tuner.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/*
 * National teams. Their matches come in API-Football's daily list like any other (no extra call), but
 * the rest is out of reach on the free plans: API-Football refuses the current season (so no group tables,
 * no team's coming matches), and football-data.org only has the World Cup and the Euro finals. ESPN's
 * public feed has all of it, with no key and no daily limit: the groups of every qualifying competition,
 * and each national team's results and coming matches. It is not a documented service and may change
 * without warning, so it is only asked for what nothing else gives, and everything it says is kept on disk.
 */

/**
 * A national teams' competition: ESPN's code for it ([slug]), API-Football's number ([api]), the name the
 * screens show (short, and translated where it is drawn), and whether it has a pill in Tables ([table]:
 * group tables worth reading this season).
 */
data class NationalCompetition(val slug: String, val api: Int, val name: String, val table: Boolean = false)

/** The national teams' competitions the hub follows, in display order. */
val NATIONAL = listOf(
    NationalCompetition("uefa.nations", 5, "Nations League", table = true),
    NationalCompetition("uefa.euroq", 960, "Euro qualifiers", table = true),
    NationalCompetition("caf.nations_qual", 36, "AFCON qualifiers", table = true),
    NationalCompetition("fifa.worldq.uefa", 32, "World Cup qualifiers · Europe"),
    NationalCompetition("fifa.worldq.caf", 29, "World Cup qualifiers · Africa"),
    NationalCompetition("fifa.world", 1, "World Cup"),
    NationalCompetition("uefa.euro", 4, "Euro"),
    NationalCompetition("caf.nations", 6, "AFCON"),
    NationalCompetition("fifa.friendly", 10, "Friendly"),
)

/**
 * A national cup the hub follows: ESPN's code, API-Football's number and the name the screens show (translated
 * where it is drawn). Their matches come in API-Football's daily list like the leagues' (no extra call).
 * France's League Cup isn't here: it was played for the last time in 2020.
 */
data class Cup(val slug: String, val api: Int, val name: String)

val CUPS = listOf(
    Cup("fra.coupe_de_france", 66, "Coupe de France"),
    Cup("esp.copa_del_rey", 143, "Copa del Rey"),
    Cup("eng.fa", 45, "FA Cup"),
    // The League Cup, under its sponsor's name, as broadcasters call it.
    Cup("eng.league_cup", 48, "Carabao Cup"),
    Cup("ger.dfb_pokal", 81, "DFB-Pokal"),
    Cup("ita.coppa_italia", 137, "Coppa Italia"),
)

/**
 * The followed competitions football-data.org's free tier doesn't have (the Europa League and the cups), by
 * API-Football's number, with ESPN's code: their scores in play are read from ESPN's scoreboard, free and
 * without a daily limit, instead of spending the day's API-Football calls on them.
 */
val ESPN_SCORES: Map<Int, String> = mapOf(3 to "uefa.europa") + CUPS.associate { it.api to it.slug }

/** A competition's matches of one day from ESPN's scoreboard, under API-Football's number for the competition ([api]). */
fun parseEspnBoard(root: JsonObject, slug: String, api: Int): List<ScoreLine> =
    parseEspnSchedule(root).map { it.copy(leagueId = api, code = slug) }

/** API-Football's number for friendlies: there are dozens of them in each international break, so only a followed team's are kept. */
const val FRIENDLIES = 10

val NATIONAL_IDS: Set<Int> = NATIONAL.mapTo(HashSet()) { it.api }

/** The competitions with group tables, as the Tables tab lists them after the leagues: ESPN's code and the name shown. */
val NATIONAL_TABLES: List<Pair<String, String>> = NATIONAL.filter { it.table }.map { it.slug to it.name }

/** True for a table read from ESPN: its code is ESPN's ("uefa.nations"), not football-data.org's ("FL1"). */
fun isEspnCode(code: String) = '.' in code

private fun JsonObject.obj(key: String) = this[key] as? JsonObject
private fun JsonObject.arr(key: String) = (this[key] as? JsonArray).orEmpty()
private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
private fun JsonObject.number(key: String) = text(key)?.toDoubleOrNull()

private fun crest(team: JsonObject): String? =
    (team.arr("logos").firstOrNull() as? JsonObject)?.text("href") ?: team.text("logo")

/** "Group F" → "F", "Group A1" → "A1", "2026 FIFA World Cup CAF Qualifying - Group A" → "A". */
fun groupName(name: String): String = if ("Group " in name) name.substringAfterLast("Group ").trim() else name.trim()

/**
 * A competition's tables as ESPN gives them: every group one after the other, each in its order, with
 * the group's short name on each line. A competition with a single table has no group.
 */
fun parseEspnStandings(root: JsonObject): List<TableRow> {
    val blocks = root.arr("children").mapNotNull { it as? JsonObject }.ifEmpty { listOf(root) }
    return blocks.flatMap { block ->
        val group = if (block === root) "" else groupName(block.text("name").orEmpty())
        block.obj("standings")?.arr("entries").orEmpty().mapNotNull { el ->
            val e = el as? JsonObject ?: return@mapNotNull null
            val t = e.obj("team") ?: return@mapNotNull null
            val stats = e.arr("stats").mapNotNull { it as? JsonObject }.associate { it.text("name").orEmpty() to (it.number("value") ?: it.text("displayValue")?.removePrefix("+")?.toDoubleOrNull() ?: 0.0) }
            fun n(key: String) = stats[key]?.toInt() ?: 0
            val name = t.text("displayName") ?: t.text("name") ?: return@mapNotNull null
            TableRow(
                n("rank"), Team(t.text("id")?.toIntOrNull() ?: 0, name, crest(t)), n("gamesPlayed"), n("wins"), n("ties"), n("losses"),
                n("pointsFor"), n("pointsAgainst"), n("points"), fullName = name, group = group, espn = true,
            )
        }.sortedBy { if (it.position > 0) it.position else Int.MAX_VALUE }
    }
}

/** ESPN's national teams: the list of a competition's teams (that of friendlies holds them all). */
fun parseEspnTeams(root: JsonObject): List<Team> =
    root.arr("sports").flatMap { (it as? JsonObject)?.arr("leagues").orEmpty() }.flatMap { (it as? JsonObject)?.arr("teams").orEmpty() }
        .mapNotNull { (it as? JsonObject)?.obj("team") }
        .mapNotNull { t -> Team(t.text("id")?.toIntOrNull() ?: return@mapNotNull null, t.text("displayName") ?: return@mapNotNull null, crest(t)) }

private val ESPN_TIMES = listOf("yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'")

/** "2027-03-24T18:00Z" (no seconds, as ESPN writes it), in milliseconds. */
fun espnTime(text: String): Long? = ESPN_TIMES.firstNotNullOfOrNull { pattern ->
    runCatching { SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }.parse(text)?.time }.getOrNull()
}

private val MINUTE_SHOWN = Regex("""^(\d+)'""")

/** Where a match stands, in API-Football's codes (which the screens read): ESPN's own names for it, the half, and the state. */
fun espnStatus(status: JsonObject?): String {
    val type = status?.obj("type")
    val name = type?.text("name").orEmpty()
    val state = type?.text("state")
    val period = status?.number("period")?.toInt() ?: 0
    return when {
        name == "STATUS_POSTPONED" -> "PST"
        name == "STATUS_CANCELED" -> "CANC"
        name == "STATUS_ABANDONED" -> "ABD"
        name == "STATUS_SUSPENDED" || name == "STATUS_DELAYED" && state == "in" -> "SUSP"
        name == "STATUS_FINAL_AET" -> "AET"
        name == "STATUS_FINAL_PEN" -> "PEN"
        state == "post" -> "FT"
        state == "in" -> when {
            name == "STATUS_HALFTIME" -> "HT"
            name == "STATUS_SHOOTOUT" -> "P"
            period >= 3 -> "ET"
            period == 2 -> "2H"
            else -> "1H"
        }
        else -> "NS"
    }
}

/**
 * A national team's matches as ESPN's schedule lists them: the results of its season, or (asked with
 * `fixture=true`) the matches to come. The teams keep ESPN's numbers, and each match the code of its
 * competition and the competition's name, which may be one the hub doesn't follow (a regional cup).
 */
fun parseEspnSchedule(root: JsonObject): List<ScoreLine> = root.arr("events").mapNotNull { el ->
    val e = el as? JsonObject ?: return@mapNotNull null
    val kickoff = e.text("date")?.let(::espnTime) ?: return@mapNotNull null
    val c = e.arr("competitions").firstOrNull() as? JsonObject ?: return@mapNotNull null
    val sides = c.arr("competitors").mapNotNull { it as? JsonObject }
    val home = sides.firstOrNull { it.text("homeAway") == "home" } ?: sides.getOrNull(0) ?: return@mapNotNull null
    val away = sides.firstOrNull { it.text("homeAway") == "away" } ?: sides.getOrNull(1) ?: return@mapNotNull null
    val status = c.obj("status") ?: e.obj("status")
    val state = espnStatus(status)
    // In a team's schedule the score is an object; in a day's scoreboard, plain text.
    fun goals(side: JsonObject): Int? = when (val s = side["score"]) {
        is JsonObject -> s.number("value")?.toInt()
        is JsonPrimitive -> s.contentOrNull?.toDoubleOrNull()?.toInt()
        else -> null
    }.takeIf { state != "NS" }
    fun team(side: JsonObject) = side.obj("team")
    val league = e.obj("league")
    val slug = league?.text("slug").orEmpty()
    val homeName = team(home)?.text("displayName") ?: return@mapNotNull null
    val awayName = team(away)?.text("displayName") ?: return@mapNotNull null
    ScoreLine(
        leagueId = NATIONAL.firstOrNull { it.slug == slug }?.api ?: 0, kickoff = kickoff, status = state,
        minute = status?.text("displayClock")?.let { MINUTE_SHOWN.find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { state in setOf("1H", "2H", "ET") },
        home = homeName, away = awayName, homeGoals = goals(home), awayGoals = goals(away),
        id = e.text("id")?.toIntOrNull() ?: 0, homeName = homeName, awayName = awayName,
        homeCrest = team(home)?.let(::crest), awayCrest = team(away)?.let(::crest),
        homeId = team(home)?.text("id")?.toIntOrNull() ?: 0, awayId = team(away)?.text("id")?.toIntOrNull() ?: 0,
        code = slug, league = league?.text("shortName") ?: league?.text("name").orEmpty(),
    )
}

/** The name to show for the competition of a line of a team's page: the hub's own short one when it follows it, else the service's. */
fun competitionName(code: String, fallback: String = ""): String =
    TABLE_COMPETITIONS.firstOrNull { it.first == code }?.second ?: NATIONAL.firstOrNull { it.slug == code }?.name ?: fallback.ifEmpty { code }
