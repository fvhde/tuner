package com.perso.tuner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.perso.tuner.data.Fixture
import com.perso.tuner.data.Lineup
import com.perso.tuner.data.MatchDetail
import com.perso.tuner.data.MatchEvent
import com.perso.tuner.data.TABLE_COMPETITIONS
import androidx.compose.ui.graphics.vector.ImageVector
import com.perso.tuner.data.Team

private const val HUB_ROWS = 8
private const val SIDE_ROWS = 5
private val GOLD = Color(0xFFE8A90C)
private const val YELLOW = 0xFFF2C037
private const val RED = 0xFFD9473F

@Composable
internal fun Crest(team: Team, size: Int) {
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        if (!team.logo.isNullOrBlank()) AsyncImage(team.logo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

/** "2 – 1" once the match has started, the kick-off time before. */
private fun scoreOrTime(f: Fixture): String =
    if (f.started && f.homeGoals != null && f.awayGoals != null) "${f.homeGoals} – ${f.awayGoals}" else formatTime(f.kickoff)

// ------------------------------------------------------------------ the hub

@Composable
fun FootballScreen(app: AppState) {
    val st = app.foot
    val fb = app.football
    LaunchedEffect(Unit) { fb.refresh() }
    // The matches being played: one call for all of them, and only when a score or a half's clock isn't known another way.
    LaunchedEffect(fb.fixtures.isNotEmpty(), st.tab) { if (st.tab == 0) fb.refreshLive(5 * MINUTE, clock = true) }
    TopNav(app, if (st.z == "nav") st.nav else -1)
    if (!fb.hasKey) {
        Box(Modifier.fillMaxSize().padding(top = 60.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.width(720.dp).panel(28).padding(32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Ic(Icons.Football, 40)
                Tx("Football needs a data key", 26, 800)
                Tx(
                    "Fixtures, scores, line-ups and match statistics come from API-Football. Its free plan (100 requests a day) is enough for one viewer. " +
                        "Create an account on api-football.com, copy the key from your dashboard, and enter it in Settings › Football.",
                    17, color = text(.88f), maxLines = 6, lineHeight = 1.5f,
                )
                Tx("Tuner then finds, in your own guide, which of your channels shows each match.", 16, color = text(.8f), maxLines = 2)
            }
        }
        return
    }
    val lines = app.hubLines()
    val focused = (lines.getOrNull(st.i) as? HubLine.Match)?.fixture
    Row(Modifier.fillMaxSize().padding(start = 20.dp, top = 92.dp, end = 20.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().panel().padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Tx("Football", 22, 800, modifier = Modifier.padding(end = 10.dp))
                HUB_TABS.forEachIndexed { i, name ->
                    val on = st.z == "tabs" && st.tab == i
                    Box(Modifier.tap { app.tapHubTab(i) }.glow(on, 999).accentPill(st.tab == i, 999).round(999, fill(on, if (st.tab == i) white(.10f) else Color.Transparent)).padding(horizontal = 14.dp, vertical = 7.dp)) {
                        Tx(name, 16, 700, onFill(on, if (st.tab == i) T.Text else text(.85f)))
                    }
                }
                val note = if (st.tab == 0) fb.error ?: fb.guideNote.ifEmpty { if (fb.loading && lines.isEmpty()) "Loading fixtures…" else "" } else fb.tablesError.orEmpty()
                Tx(note, 15, color = T.Warn.takeIf { (st.tab == 0 && fb.error != null) || (st.tab != 0 && fb.tablesError != null) } ?: text(.8f), modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
            }
            if (st.tab != 0) {
                TablesTab(app, st)
                return@Column
            }
            SlidingList(
                lines.size, st.i, HUB_ROWS, 60, gap = 4, cursor = st.z == "list",
                onTap = { i -> if (lines.getOrNull(i) is HubLine.Match) app.touch(st.z == "list" && st.i == i) { app.aimHubLine(i) } },
                onDrag = { app.aimHubLine(it) },
            ) { i, isFocused ->
                when (val line = lines[i]) {
                    is HubLine.Head -> Box(Modifier.fillMaxSize().padding(start = 12.dp, bottom = 8.dp), contentAlignment = Alignment.BottomStart) {
                        Tx(line.title, 14, 800, text(.75f), spacing = .06f)
                    }
                    // While the focus is in the match's own menu, on the right, the match stays marked here.
                    is HubLine.Match -> Box(Modifier.fillMaxSize().round(14, if (st.z == "side" && i == st.i) white(.14f) else Color.Transparent)) {
                        val f = line.fixture
                        MatchRow(
                            f, fb.clock(f), isFocused, onTv = !fb.channels[f.id].isNullOrEmpty(),
                            bell = app.canRemind(f) && app.reminderOn(f), starHome = fb.isFavourite(f.home), starAway = fb.isFavourite(f.away),
                        )
                    }
                }
            }
            if (lines.isEmpty() && !fb.loading) {
                Tx(if (fb.error != null) "Fixtures couldn't be loaded." else "No match today or tomorrow in the competitions you follow.", 17, color = text(.85f), modifier = Modifier.padding(12.dp))
            }
        }
        if (st.tab == 0) Column(Modifier.width(400.dp).fillMaxHeight().panel().padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // A menu once ▶ has stepped into it: the match's channels, its details, its reminder; above them, its two clubs.
            val inMenu = st.z == "side"
            val channels = focused?.let { fb.channels[it.id] }.orEmpty()
            val remind = focused != null && app.canRemind(focused)
            if (focused != null) {
                Tx(listOfNotNull(focused.league, focused.round).joinToString(" · "), 15, 800, text(.85f), spacing = .03f)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // A finger goes straight to a club, a channel or a line of the menu, and presses it.
                    fun pick(side: Int, team: Int = 0): () -> Unit = { app.touch(false, press = true) { app.foot = st.copy(z = "side", side = side, team = team) } }
                    TeamHead(focused.home, fb.isFavourite(focused.home), inMenu, inMenu && st.side < 0 && st.team == 0, Modifier.weight(1f).tap(pick(-1, 0)))
                    Column(Modifier.width(110.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Tx(scoreOrTime(focused), 36, 800, spacing = -.02f)
                        fb.clock(focused).let { if (it.isNotEmpty()) LiveBadge(it, if (focused.live) T.Live else white(.22f)) }
                    }
                    TeamHead(focused.away, fb.isFavourite(focused.away), inMenu, inMenu && st.side < 0 && st.team == 1, Modifier.weight(1f).tap(pick(-1, 1)))
                }
                Divider()
                val announced = fb.announced[focused.id].orEmpty()
                if (announced.isNotEmpty()) Tx("Announced on ${announced.joinToString(", ")}", 16, 700, maxLines = 2, lineHeight = 1.3f)
                // The reminder's line takes the place of one channel.
                val rows = if (remind) SIDE_ROWS - 1 else SIDE_ROWS
                val at = if (inMenu) st.side.coerceIn(0, channels.size) else 0
                val count = if (channels.size > rows) "  ·  ${minOf(at, channels.size - 1) + 1} OF ${channels.size}" else ""
                Tx(if (channels.isEmpty()) "NOT FOUND AMONG YOUR CHANNELS" else "ON YOUR CHANNELS$count", 14, 800, text(.75f), spacing = .06f)
                if (channels.isEmpty()) {
                    Tx(
                        fb.guideNote.ifEmpty { "No channel of yours carries that name, and none lists this match in its guide around kick-off." },
                        16, color = text(.85f), maxLines = 4, lineHeight = 1.45f,
                    )
                } else {
                    val top = windowTop(minOf(at, channels.size - 1), channels.size, rows, lead = rows - 2)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (i in top until minOf(channels.size, top + rows)) {
                            val c = channels[i]
                            val on = inMenu && i == st.side
                            Tint(on) {
                                Row(
                                    Modifier.fillMaxWidth().height(44.dp).tap { app.touch(false, press = true) { app.foot = st.copy(z = "side", side = i) } }
                                        .glow(on, 12).round(12, fill(on, Color.Transparent)).padding(horizontal = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Logo(c.logo, c.name, 32, 8, focused = on, textSize = 11)
                                    Tx(c.name, 16, if (i == 0) 800 else 600, modifier = Modifier.weight(1f))
                                    if (i == 0 && !inMenu) KeyTag("OK")
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (focused != null) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                fun line(side: Int): () -> Unit = { app.touch(false, press = true) { app.foot = st.copy(z = "side", side = side) } }
                SideAction(Icons.Stats, "Line-ups, events and stats", inMenu && st.side == channels.size, line(channels.size)) { Ic(Icons.ChevronRight, 20) }
                if (remind) {
                    val set = app.reminderOn(focused)
                    SideAction(if (set) Icons.BellOn else Icons.Bell, "Remind me at kick-off", inMenu && st.side == channels.size + 1, line(channels.size + 1)) { Tx(if (set) "On" else "Off", 16, 800) }
                }
            }
            val hint = when {
                focused == null -> ""
                !inMenu -> if (channels.isEmpty()) "OK  Details      ▶  Reminder, teams" else "OK  Watch      ▶  Channels, reminder, teams"
                st.side < 0 -> (if (st.team > 0) focused.away else focused.home).let { "OK  ${if (fb.isFavourite(it)) "Stop following" else "Follow"} ${it.name}" }
                st.side == 0 -> "OK  Choose      ▲  Teams, then reminder      ◀  Matches"
                else -> "OK  Choose      ▶  Details      ◀  Matches"
            }
            Tx(hint, 15, color = text(.8f))
        }
    }
}

/** League tables and top scorers: a row of competitions, then the table, which scrolls under a cursor. */
@Composable
private fun TablesTab(app: AppState, st: FootballState) {
    val fb = app.football
    if (!fb.hasTablesKey) {
        Tx(
            "Tables and top scorers come from football-data.org, with a second free key (five leagues and the Champions League). " +
                "Enter it in Settings › Football › football-data.org key.",
            17, color = text(.88f), maxLines = 4, lineHeight = 1.5f, modifier = Modifier.padding(12.dp),
        )
        return
    }
    val comp = st.comp.coerceIn(0, TABLE_COMPETITIONS.size - 1)
    val code = TABLE_COMPETITIONS[comp].first
    LaunchedEffect(st.tab, code) { if (st.tab == 1) fb.loadTable(code) else fb.loadScorers(code) }
    Row(Modifier.padding(start = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TABLE_COMPETITIONS.forEachIndexed { i, (_, name) ->
            val on = st.z == "comp" && comp == i
            Box(Modifier.tap { app.tapHubCompetition(i) }.glow(on, 999).accentPill(comp == i, 999).round(999, fill(on, if (comp == i) white(.10f) else white(.06f))).padding(horizontal = 14.dp, vertical = 8.dp)) { Tx(name, 16, 700, onFill(on)) }
        }
    }
    @Composable
    fun Cell(text: String, width: Int, bold: Boolean = false, head: Boolean = false) =
        Tx(text, if (head) 14 else 16, if (bold || head) 800 else 600, if (head) text(.75f) else LocalFg.current, Modifier.width(width.dp), align = TextAlign.Center, spacing = if (head) .04f else 0f)
    if (st.tab == 1) {
        val rows = fb.tables[code]
        Row(Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Cell("#", 40, head = true); Spacer(Modifier.width(38.dp)); Tx("TEAM", 14, 800, text(.75f), Modifier.weight(1f), spacing = .04f)
            Cell("P", 56, head = true); Cell("W", 56, head = true); Cell("D", 56, head = true); Cell("L", 56, head = true)
            Cell("GOALS", 90, head = true); Cell("+/-", 64, head = true); Cell("PTS", 70, head = true)
        }
        if (rows == null) Tx(fb.tablesError ?: "Loading the table…", 17, color = text(.85f), modifier = Modifier.padding(14.dp))
        else key(code) {
            SlidingList(rows.size, st.row, 9, 42, gap = 4, lead = 4, cursor = st.z == "table", onTap = { app.foot = st.copy(z = "table", row = it) }, onDrag = { app.foot = st.copy(z = "table", row = it) }) { i, focused ->
                val r = rows[i]
                Tint(focused) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cell(r.position.toString(), 40, bold = true)
                        Box(Modifier.width(38.dp)) { Crest(r.team, 26) }
                        Tx(r.team.name, 17, 700, modifier = Modifier.weight(1f))
                        Cell(r.played.toString(), 56); Cell(r.won.toString(), 56); Cell(r.draw.toString(), 56); Cell(r.lost.toString(), 56)
                        Cell("${r.goalsFor}:${r.goalsAgainst}", 90)
                        Cell((r.goalsFor - r.goalsAgainst).let { if (it > 0) "+$it" else it.toString() }, 64)
                        Cell(r.points.toString(), 70, bold = true)
                    }
                }
            }
        }
    } else {
        val rows = fb.scorers[code]
        Row(Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Cell("#", 40, head = true); Tx("PLAYER", 14, 800, text(.75f), Modifier.weight(1f).padding(start = 8.dp), spacing = .04f)
            Tx("CLUB", 14, 800, text(.75f), Modifier.width(300.dp), spacing = .04f)
            Cell("GOALS", 80, head = true); Cell("ASSISTS", 90, head = true); Cell("PENS", 70, head = true); Cell("PLAYED", 90, head = true)
        }
        if (rows == null) Tx(fb.tablesError ?: "Loading the scorers…", 17, color = text(.85f), modifier = Modifier.padding(14.dp))
        else key(code) {
            SlidingList(rows.size, st.row, 9, 42, gap = 4, lead = 4, cursor = st.z == "table", onTap = { app.foot = st.copy(z = "table", row = it) }, onDrag = { app.foot = st.copy(z = "table", row = it) }) { i, focused ->
                val r = rows[i]
                Tint(focused) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cell((i + 1).toString(), 40, bold = true)
                        Tx(r.name, 17, 700, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        Row(Modifier.width(300.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Crest(r.team, 24); Tx(r.team.name, 16, color = LocalSub.current)
                        }
                        Cell(r.goals.toString(), 80, bold = true); Cell(r.assists.toString(), 90); Cell(r.penalties.toString(), 70); Cell(r.played.toString(), 90)
                    }
                }
            }
        }
    }
}

/** A club at the head of a match's menu: OK on it follows it or stops following it. The star says which it is. */
@Composable
private fun TeamHead(team: Team, followed: Boolean, inMenu: Boolean, focused: Boolean, modifier: Modifier) {
    Tint(focused) {
        Column(
            modifier.glow(focused, 14).round(14, fill(focused, Color.Transparent)).padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // The star sits on the crest's corner: gold once followed, an outline while the menu offers it.
            Box(Modifier.width(92.dp), contentAlignment = Alignment.Center) {
                Crest(team, 64)
                if (followed) Ic(Icons.Star, 18, GOLD, Modifier.align(Alignment.TopEnd))
                else if (inMenu) Ic(Icons.StarOutline, 18, LocalSub.current, Modifier.align(Alignment.TopEnd))
            }
            Tx(team.name, 17, 800, maxLines = 2, align = TextAlign.Center, lineHeight = 1.2f)
        }
    }
}

/** One of the lines at the foot of a match's menu. */
@Composable
private fun SideAction(icon: ImageVector, label: String, focused: Boolean, onTap: () -> Unit, end: @Composable () -> Unit) {
    Tint(focused) {
        Row(
            Modifier.fillMaxWidth().height(44.dp).tap(onTap).glow(focused, 12).round(12, fill(focused, white(.08f))).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Ic(icon, 20)
            Tx(label, 16, 700, modifier = Modifier.weight(1f))
            end()
        }
    }
}

/** The reminder that a match is about to start (or already has), over whatever is on screen. */
@Composable
fun MatchPromptCard(app: AppState, p: MatchPrompt) {
    val f = p.fixture
    Box(Modifier.fillMaxSize().padding(top = 26.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            // Glass over the picture; over a menu it must hide what is under it, or two texts would mix.
            Modifier.width(660.dp).tap { app.key(Key.Ok) }
                .then(if (app.screen == Screen.Play) Modifier.panel(22, T.Surface, white(.18f)) else Modifier.round(22, Color(0xFF151921)).panel(22, Color.Transparent, white(.22f)))
                .padding(horizontal = 22.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Ic(Icons.BellOn, 30)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Tx("${if (p.at >= f.kickoff) "Started at" else "Kick-off at"} ${formatTime(f.kickoff)} · ${f.league}".uppercase(), 13, 800, text(.8f), spacing = .06f)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Crest(f.home, 26)
                    Tx("${f.home.name} – ${f.away.name}", 20, 800, modifier = Modifier.weight(1f, fill = false))
                    Crest(f.away, 26)
                }
                Tx(p.channel?.let { "On ${it.name}" } ?: "Not found among your channels", 15, color = text(.85f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { KeyTag("OK"); Tx(if (p.channel != null) "Watch" else "Open", 15, 700) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { KeyTag("Back"); Tx("Dismiss", 15, 700) }
            }
        }
    }
}

@Composable
private fun MatchRow(f: Fixture, clock: String, focused: Boolean, onTv: Boolean, bell: Boolean, starHome: Boolean, starAway: Boolean) {
    Tint(focused) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(74.dp)) {
                if (f.live) LiveBadge(clock) else Tx(if (f.finished || clock.isNotEmpty()) clock else formatTime(f.kickoff), 17, 800)
            }
            Tx(f.home.name, 17, 700, modifier = Modifier.weight(1f), align = TextAlign.End)
            if (starHome) Ic(Icons.Star, 14, GOLD)
            Crest(f.home, 30)
            Tx(if (f.started && f.homeGoals != null) "${f.homeGoals} – ${f.awayGoals}" else "–", 18, 800, modifier = Modifier.width(62.dp), align = TextAlign.Center)
            Crest(f.away, 30)
            if (starAway) Ic(Icons.Star, 14, GOLD)
            Tx(f.away.name, 17, 700, modifier = Modifier.weight(1f))
            Tx(f.league, 15, color = LocalSub.current, modifier = Modifier.width(130.dp), align = TextAlign.End)
            Box(Modifier.width(20.dp)) { if (bell) Ic(Icons.BellOn, 18, LocalSub.current) }
            Box(Modifier.width(22.dp)) { if (onTv) Ic(Icons.Tv, 20, LocalSub.current) }
        }
    }
}

// ------------------------------------------------------------------ the match in the playback bar

private val STRIP_STATS = listOf("Possession" to "POSSESSION", "Shots" to "SHOTS", "Shots on target" to "ON TARGET", "Expected goals (xG)" to "XG", "Corners" to "CORNERS")

/** One line of the playback bar while a followed match is on: score, clock and the figures people look for first. */
@Composable
fun MatchStrip(app: AppState, listed: Fixture) {
    // Held back like everything else about a match in play, so the bar can't give a goal away.
    val d = app.football.detail(listed.id, app.footballDelay * 1000L)
    val f = d?.fixture ?: listed
    // With API-Football's calls used up there is no reading to hold back: the list's score is all there is.
    val showScore = f.started && (d != null || !f.live || app.football.exhausted)
    Row(
        Modifier.fillMaxWidth().round(16, white(.08f)).padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Crest(f.home, 26)
            Tx(f.home.name, 17, 800, modifier = Modifier.weight(1f, fill = false))
            Tx(if (showScore) "${f.homeGoals ?: 0} – ${f.awayGoals ?: 0}" else if (app.football.inPlay(f, app.now)) "–" else formatTime(f.kickoff), 20, 800)
            Tx(f.away.name, 17, 800, modifier = Modifier.weight(1f, fill = false))
            Crest(f.away, 26)
            if (showScore) app.football.clock(f).let { if (it.isNotEmpty()) LiveBadge(it, if (f.live) T.Live else white(.22f)) }
        }
        val stats = d?.stats.orEmpty()
        STRIP_STATS.forEach { (label, short) ->
            stats.firstOrNull { it.label == label }?.let { s ->
                Column(Modifier.padding(start = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Tx(short, 12, 800, text(.7f), spacing = .06f)
                    Tx("${s.home} – ${s.away}", 16, 800)
                }
            }
        }
        if (stats.isEmpty()) Tx(
            if (app.football.exhausted) "Score only until ${app.football.resetTime()}"
            else if (f.started || app.football.inPlay(f, app.now)) "Figures on their way · Match for everything" else "Line-ups and form under Match",
            15, color = text(.75f),
        )
    }
}

// ------------------------------------------------------------------ the match panel

/** "1 shot", "3 shots"; nothing for zero. */
private fun count(n: Int, one: String, many: String): String? = if (n <= 0) null else "$n ${if (n == 1) one else many}"

private data class LineupRow(val home: String, val away: String, val head: Boolean = false)

private fun lineupRows(home: Lineup?, away: Lineup?): List<LineupRow> {
    fun names(l: Lineup?, bench: Boolean) = (if (bench) l?.bench else l?.starters).orEmpty().map { "${it.number ?: ""}  ${it.name}".trim() }
    fun pair(a: List<String>, b: List<String>) = (0 until maxOf(a.size, b.size)).map { LineupRow(a.getOrElse(it) { "" }, b.getOrElse(it) { "" }) }
    return listOf(LineupRow(home?.formation ?: "—", away?.formation ?: "—", head = true)) + pair(names(home, false), names(away, false)) +
        listOf(LineupRow("BENCH", "BENCH", head = true)) + pair(names(home, true), names(away, true)) +
        listOf(LineupRow("COACH", "COACH", head = true), LineupRow(home?.coach ?: "—", away?.coach ?: "—"))
}

private fun eventText(e: MatchEvent): String = when {
    e.type.equals("Goal", true) -> listOfNotNull(
        e.player, when {
            e.detail.contains("Own", true) -> "(own goal)"
            e.detail.contains("Missed", true) -> "— penalty missed"
            e.detail.contains("Penalty", true) -> "(pen.)"
            else -> null
        }, e.other?.let { "· assist $it" },
    ).joinToString(" ")
    e.type.equals("subst", true) -> "${e.other ?: "?"} for ${e.player ?: "?"}" // the API names who goes off first, then who comes on
    e.type.equals("Var", true) -> "VAR · ${e.detail}"
    else -> e.player ?: e.detail
}

@Composable
fun MatchPanel(app: AppState, st: MatchPanelState) {
    val fb = app.football
    // Over the picture the panel is glass; over the hub it is solid on a dimmed screen, or the list would show through.
    val overVideo = app.screen == Screen.Play
    // Next to a stream, data is held back so it can't run ahead of the picture. The hub shows scores as they are.
    val delay = if (overVideo) app.footballDelay * 1000L else 0L
    val detail: MatchDetail? = fb.detail(st.id, delay)
    val listed = fb.fixture(st.id)
    // Away from a stream, the list's score (kept current for free by the scores service) wins when it is further on
    // than the last full reading: with API-Football's allowance used up, that reading can be an old one.
    val ahead = listed != null && detail != null && !overVideo &&
        (listed.settled && !detail.fixture.settled || (listed.homeGoals ?: 0) + (listed.awayGoals ?: 0) > (detail.fixture.homeGoals ?: 0) + (detail.fixture.awayGoals ?: 0))
    val f = if (ahead) listed else detail?.fixture ?: listed
    val safe = detail != null || f == null || !f.live || !overVideo || fb.exhausted
    // Statistics, events and line-ups only come from API-Football. When its day's calls are gone, say so once, calmly.
    val scoreOnly = "Only the score is known for now: today's free calls to API-Football are used up" +
        (if (fb.hasTablesKey) ", and the score comes from football-data.org" else "") + ". Line-ups, events and statistics are back at ${fb.resetTime()}."
    val several = fb.fixtures.size > 1
    // Touch: a tap beside the panel closes it, as Back does.
    Box(Modifier.fillMaxSize().tap { app.key(Key.Back) }.background(if (overVideo) Color.Transparent else Color(0xFF06080C).copy(alpha = .6f)).padding(16.dp), contentAlignment = Alignment.TopEnd) {
        Column(Modifier.width(540.dp).fillMaxHeight().tap { }.then(if (overVideo) Modifier.panel(26) else Modifier.solidPanel(26)).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (f == null) {
                Tx(fb.error ?: "Loading the match…", 17, color = text(.85f), maxLines = 3)
                return@Column
            }
            val sides = clubColours(f)
            Tx(listOfNotNull(f.league, f.round).joinToString(" · "), 15, 800, text(.85f), spacing = .03f)
            // The match itself takes the focus with ▲ from the top: ◀ ▶ then go through the other matches.
            Tint(st.head) {
                Row(
                    Modifier.fillMaxWidth().glow(st.head, 18).round(18, fill(st.head, Color.Transparent)).padding(horizontal = if (several) 4.dp else 0.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (several) Ic(Icons.ChevronLeft, 20, LocalFg.current.copy(alpha = if (st.head) .9f else .45f))
                    Crest(f.home, 40)
                    // Under a finger, the home side of the heading goes to the match before, the away side to the next.
                    Tx(f.home.name, 18, 800, modifier = Modifier.weight(1f).tap { if (several) app.stepMatch(false) }, maxLines = 2, lineHeight = 1.15f)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Tx(if (safe) scoreOrTime(f) else "– – –", 36, 800, spacing = -.02f)
                        if (safe) fb.clock(f).let { if (it.isNotEmpty()) LiveBadge(it, if (f.live) T.Live else white(.22f)) }
                    }
                    Tx(f.away.name, 18, 800, modifier = Modifier.weight(1f).tap { if (several) app.stepMatch(true) }, maxLines = 2, lineHeight = 1.15f, align = TextAlign.End)
                    Crest(f.away, 40)
                    if (several) Ic(Icons.ChevronRight, 20, LocalFg.current.copy(alpha = if (st.head) .9f else .45f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MATCH_TABS.forEachIndexed { i, name ->
                    val on = st.tab == i
                    // While the match has the focus the current tab is only marked, not lit.
                    Box(Modifier.tap { app.tapMatchTab(i) }.glow(on && !st.head, 999).accentPill(on, 999).round(999, fill(on && !st.head, if (on) white(.10f) else white(.08f))).padding(horizontal = 14.dp, vertical = 9.dp)) { Tx(name, 16, 700, onFill(on && !st.head)) }
                }
            }
            // The Form tab is fetched the first time it is looked at (one call per match, then kept), and not
            // for a match merely passed over on the way to another.
            LaunchedEffect(st.id, st.tab) { if (MATCH_TABS[st.tab] == "Form") { kotlinx.coroutines.delay(900); fb.loadPreview(st.id) } }
            Column(Modifier.weight(1f)) {
                when {
                    MATCH_TABS[st.tab] == "Form" -> if (fb.exhausted && fb.preview(st.id) == null) Tx(scoreOnly, 17, color = text(.85f), maxLines = 5, lineHeight = 1.5f) else FormTab(app, st, f)
                    detail == null && (fb.exhausted || f.id < 0) -> Tx(
                        if (fb.exhausted) scoreOnly else "Only the score is known for this match so far. Its line-ups, events and statistics will follow.",
                        17, color = text(.85f), maxLines = 5, lineHeight = 1.5f,
                    )
                    detail == null -> Tx(
                        fb.error ?: if (delay > 0 && fb.hasReading(st.id)) "Catching up with your stream: the data is held back ${app.footballDelay} s so it can't run ahead of the picture. " +
                            "About ${fb.waitFor(st.id, delay)} s to go." else "Loading the match…",
                        17, color = text(.85f), maxLines = 5, lineHeight = 1.5f,
                    )
                    // Only the score and the events are known so far (they come with the list of matches in play).
                    st.tab != 0 && !detail.full -> Tx(fb.error ?: "Loading the match…", 17, color = text(.85f), maxLines = 3, lineHeight = 1.5f)
                    st.tab == 0 -> {
                        val events = detail.events.asReversed()
                        SideEffect { app.matchScrollMax = events.size - 9 }
                        if (events.isEmpty()) Tx(if (f.started) "Nothing to report yet." else "Kick-off at ${formatTime(f.kickoff)}. Line-ups usually arrive 30 to 60 minutes before.", 17, color = text(.85f), maxLines = 3, lineHeight = 1.5f)
                        SlidingList(events.size, st.scroll.coerceIn(0, maxOf(0, events.size - 9)), 9, 40, gap = 4, lead = 0, onDrag = { app.scrollMatch(it) }) { i, _ -> EventRow(events[i]) }
                    }
                    st.tab == 1 -> {
                        SideEffect { app.matchScrollMax = detail.stats.size - 8 }
                        if (detail.stats.isEmpty()) Tx("No statistics for this match yet.", 17, color = text(.85f))
                        SlidingList(detail.stats.size, st.scroll.coerceIn(0, maxOf(0, detail.stats.size - 8)), 8, 46, gap = 4, lead = 0, onDrag = { app.scrollMatch(it) }) { i, _ ->
                            val s = detail.stats[i]
                            val h = s.home.trimEnd('%').toFloatOrNull() ?: 0f
                            val a = s.away.trimEnd('%').toFloatOrNull() ?: 0f
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Tx(s.home, 17, 800, modifier = Modifier.width(80.dp))
                                    Tx(s.label, 15, color = text(.85f), modifier = Modifier.weight(1f), align = TextAlign.Center)
                                    Tx(s.away, 17, 800, modifier = Modifier.width(80.dp), align = TextAlign.End)
                                }
                                // One bar split between the two sides, each in its club's colour; the side ahead is the solid one.
                                SplitBar(h, a, sides)
                            }
                        }
                    }
                    st.tab == 3 -> {
                        val players = detail.players
                        SideEffect { app.matchScrollMax = players.size - 9 }
                        if (players.isEmpty()) Tx(if (f.started) "No player ratings for this match yet." else "Player ratings come in once the match is under way.", 17, color = text(.85f), maxLines = 3, lineHeight = 1.5f)
                        SlidingList(players.size, st.scroll.coerceIn(0, maxOf(0, players.size - 9)), 9, 40, gap = 4, lead = 0, onDrag = { app.scrollMatch(it) }) { i, _ ->
                            val p = players[i]
                            Row(Modifier.fillMaxSize().round(10, white(.05f)).padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                val r = p.rating
                                Box(Modifier.width(46.dp).height(26.dp).round(8, Color(if (r == null) 0x33FFFFFF else if (r >= 7.5f) 0xFF2FBF71 else if (r >= 6.5f) 0xFFE8EAEE else 0xFFE3A33B)), contentAlignment = Alignment.Center) {
                                    Tx(r?.let { "%.1f".format(it) } ?: "–", 15, 800, if (r == null) T.Text else T.Ink)
                                }
                                Crest(if (p.home) f.home else f.away, 22)
                                Tx(p.name, 16, 700, modifier = Modifier.weight(1f))
                                Tx(
                                    listOfNotNull(
                                        "${p.goals} G".takeIf { p.goals > 0 }, "${p.assists} A".takeIf { p.assists > 0 }, count(p.saves, "save", "saves"),
                                        count(p.shots, "shot", "shots"), count(p.keyPasses, "key pass", "key passes").takeIf { p.goals == 0 }, "${p.minutes}'",
                                    ).take(3).joinToString(" · "),
                                    15, color = text(.8f),
                                )
                            }
                        }
                    }
                    else -> {
                        if (detail.home == null && detail.away == null) {
                            Tx("Line-ups aren't out yet. They usually arrive 30 to 60 minutes before kick-off.", 17, color = text(.85f), maxLines = 3, lineHeight = 1.5f)
                        } else {
                            val rows = lineupRows(detail.home, detail.away)
                            SideEffect { app.matchScrollMax = rows.size - 13 }
                            SlidingList(rows.size, st.scroll.coerceIn(0, maxOf(0, rows.size - 13)), 13, 28, gap = 2, lead = 0, onDrag = { app.scrollMatch(it) }) { i, _ ->
                                val r = rows[i]
                                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                    Tx(r.home, if (r.head) 14 else 16, if (r.head) 800 else 600, if (r.head) text(.75f) else T.Text, Modifier.weight(1f), spacing = if (r.head) .06f else 0f)
                                    Tx(r.away, if (r.head) 14 else 16, if (r.head) 800 else 600, if (r.head) text(.75f) else T.Text, Modifier.weight(1f), align = TextAlign.End, spacing = if (r.head) .06f else 0f)
                                }
                            }
                        }
                    }
                }
            }
            Tx(
                listOfNotNull(
                    if (overVideo) "▶ on the picture opens this panel" else null,
                    if (overVideo && delay > 0) "goals held back ${app.footballDelay} s" else null,
                ).joinToString(" · "),
                14, color = text(.7f),
            )
            Tx(
                if (st.head) "◀ ▶  Other matches      ▼  Its tabs      Back  Close"
                else "◀ ▶  Tabs      ▲ ▼  Scroll" + (if (several) "      ▲ at the top  Other matches" else "      Back  Close"),
                15, color = text(.8f),
            )
        }
    }
}

private sealed interface FormLine {
    data class Head(val title: String) : FormLine
    data class Pair(val home: String, val away: String) : FormLine
    data class Results(val home: String, val away: String) : FormLine
    data class Compare(val label: String, val home: String, val away: String) : FormLine
    data class Text(val text: String) : FormLine
}

/** Before the match: both seasons, the last results, how the sides compare, their last meetings. */
/**
 * The colours two clubs are drawn in, taken from their crests. A crest with no colour of its own is
 * white, and two clubs of the same colour are told apart by making the visitors' paler.
 */
@Composable
private fun clubColours(f: Fixture): Pair<Color, Color> {
    val home = imageHues(f.home.logo)?.main
    val away = imageHues(f.away.logo)?.main
    val close = home != null && away != null && minOf(kotlin.math.abs(home - away), 360f - kotlin.math.abs(home - away)) < 40f
    return (home?.let(::vivid) ?: Color.White) to (away?.let { if (close) oklch(.90f, .06f, it) else vivid(it) } ?: Color.White)
}

/** One bar shared between the two sides of a figure. */
@Composable
private fun SplitBar(home: Float, away: Float, colours: Pair<Color, Color>, modifier: Modifier = Modifier.fillMaxWidth()) {
    Row(modifier.height(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val share = if (home + away > 0f) (home / (home + away)).coerceIn(.02f, .98f) else .5f
        Box(Modifier.weight(share).fillMaxHeight().round(3, colours.first.copy(alpha = if (home >= away) 1f else .45f)))
        Box(Modifier.weight(1f - share).fillMaxHeight().round(3, colours.second.copy(alpha = if (away >= home) 1f else .45f)))
    }
}

@Composable
private fun FormTab(app: AppState, st: MatchPanelState, f: Fixture) {
    val sides = clubColours(f)
    val p = app.football.preview(st.id)
    if (p == null) {
        Tx(app.football.error ?: "Loading the form guide…", 17, color = text(.85f), maxLines = 3)
        return
    }
    val lines = buildList {
        add(FormLine.Head("THIS SEASON IN THE LEAGUE"))
        fun record(r: com.perso.tuner.data.TeamRecord?) = r?.let { "${it.wins} W  ${it.draws} D  ${it.losses} L" } ?: "—"
        fun goals(r: com.perso.tuner.data.TeamRecord?) = r?.let { "Goals ${it.goalsFor} : ${it.goalsAgainst}" } ?: ""
        add(FormLine.Pair(record(p.home), record(p.away)))
        add(FormLine.Pair(goals(p.home), goals(p.away)))
        add(FormLine.Head("LAST RESULTS, MOST RECENT ON THE RIGHT"))
        add(FormLine.Results(p.home?.form.orEmpty().takeLast(6), p.away?.form.orEmpty().takeLast(6)))
        if (p.compare.isNotEmpty()) {
            add(FormLine.Head("HOW THEY COMPARE"))
            p.compare.forEach { add(FormLine.Compare(it.label, it.home, it.away)) }
        }
        if (p.meetings.isNotEmpty()) {
            add(FormLine.Head("LAST MEETINGS"))
            p.meetings.take(6).forEach { m -> add(FormLine.Text("${formatDate(m.date)}   ${m.home} ${m.homeGoals ?: "–"} – ${m.awayGoals ?: "–"} ${m.away}")) }
        }
        if (p.chances.size == 3) {
            add(FormLine.Head("THE DATA SERVICE'S FORECAST"))
            add(FormLine.Text("${f.home.name} ${p.chances[0]}  ·  draw ${p.chances[1]}  ·  ${f.away.name} ${p.chances[2]}"))
        }
    }
    SideEffect { app.matchScrollMax = lines.size - 11 }
    SlidingList(lines.size, st.scroll.coerceIn(0, maxOf(0, lines.size - 11)), 11, 32, gap = 2, lead = 0, onDrag = { app.scrollMatch(it) }) { i, _ ->
        when (val line = lines[i]) {
            is FormLine.Head -> Box(Modifier.fillMaxSize().padding(bottom = 4.dp), contentAlignment = Alignment.BottomStart) { Tx(line.title, 14, 800, text(.75f), spacing = .06f) }
            is FormLine.Pair -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Tx(line.home, 16, 700, modifier = Modifier.weight(1f)); Tx(line.away, 16, 700, modifier = Modifier.weight(1f), align = TextAlign.End)
            }
            is FormLine.Results -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                ResultPills(line.home); Spacer(Modifier.weight(1f)); ResultPills(line.away)
            }
            is FormLine.Compare -> {
                val h = line.home.trimEnd('%').toFloatOrNull() ?: 0f
                val a = line.away.trimEnd('%').toFloatOrNull() ?: 0f
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tx(line.home, 15, 800, modifier = Modifier.width(52.dp))
                    SplitBar(h, a, sides, Modifier.weight(1f))
                    Tx(line.away, 15, 800, modifier = Modifier.width(52.dp), align = TextAlign.End)
                    Tx(line.label, 14, color = text(.8f), modifier = Modifier.width(104.dp))
                }
            }
            is FormLine.Text -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { Tx(line.text, 15, color = text(.9f)) }
        }
    }
}

/** "WDLWW" as small coloured squares. */
@Composable
private fun ResultPills(form: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        form.forEach { c ->
            Box(Modifier.size(24.dp).round(6, Color(when (c) { 'W' -> 0xFF2FBF71; 'L' -> 0xFFD9473F; else -> 0x55FFFFFF })), contentAlignment = Alignment.Center) {
                Tx(c.toString(), 13, 800, if (c == 'D') T.Text else Color.White)
            }
        }
    }
}

@Composable
private fun EventRow(e: MatchEvent) {
    Row(
        Modifier.fillMaxSize().round(10, white(.05f)).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, if (e.home) Alignment.Start else Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val minute = "${e.minute}${e.extra?.let { "+$it" }.orEmpty()}'"
        val mark: @Composable () -> Unit = {
            when {
                e.type.equals("Goal", true) -> Ic(Icons.Football, 20, if (e.detail.contains("Missed", true)) text(.5f) else T.Text)
                e.type.equals("Card", true) -> Box(Modifier.size(13.dp, 18.dp).round(3, Color(if (e.detail.contains("Red", true)) RED else YELLOW)))
                e.type.equals("subst", true) -> Ic(Icons.Swap, 20, text(.8f))
                else -> Ic(Icons.Info, 18, text(.8f))
            }
        }
        val weight = if (e.type.equals("Goal", true)) 800 else 600
        if (e.home) {
            Tx(minute, 15, 800, text(.8f), Modifier.width(48.dp)); mark(); Tx(eventText(e), 16, weight)
        } else {
            Tx(eventText(e), 16, weight, align = TextAlign.End); mark(); Tx(minute, 15, 800, text(.8f), Modifier.width(48.dp), align = TextAlign.End)
        }
    }
}

// ------------------------------------------------------------------ a one-field prompt

@Composable
fun PromptOverlay(app: AppState, p: Prompt) {
    var value by remember { mutableStateOf(TextFieldValue(p.value, TextRange(p.value.length))) }
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { requester.requestFocus(); keyboard?.show() }
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    // The TV keyboard takes the bottom half of the screen: the field sits in the top half.
    Box(Modifier.fillMaxSize().tap { app.key(Key.Back) }.background(Color(0xFF06080C).copy(alpha = .8f)), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.padding(top = 70.dp).width(820.dp).tap { }.solidPanel(28).padding(32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Tx(p.title, 16, color = text(.85f))
            Tx(p.label, 26, 800)
            Box(Modifier.fillMaxWidth().height(60.dp).round(14, Color.White).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
                BasicTextField(
                    value = value,
                    onValueChange = { value = it; app.setPrompt(it.text) },
                    modifier = Modifier.fillMaxWidth().focusRequester(requester),
                    singleLine = true,
                    textStyle = TextStyle(color = T.Ink, fontSize = 22.sp, fontFamily = Manrope, fontWeight = FontWeight(600)),
                    cursorBrush = SolidColor(T.Ink),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onAny = { app.key(Key.Ok) }),
                )
            }
            Tx("${p.hint} · ↵ or Back when you are done", 15, color = text(.8f), maxLines = 2)
        }
    }
}
