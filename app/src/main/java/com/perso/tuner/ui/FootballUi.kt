package com.perso.tuner.ui

import androidx.compose.ui.layout.layout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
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
import com.perso.tuner.data.competitionName
import androidx.compose.ui.graphics.vector.ImageVector
import com.perso.tuner.data.Team
import com.perso.tuner.data.label
import com.perso.tuner.data.teamName
import com.perso.tuner.data.roundName
import com.perso.tuner.text.Lang
import com.perso.tuner.text.ordinal
import com.perso.tuner.text.plural
import com.perso.tuner.text.tr
import com.perso.tuner.text.trc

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

/** "Ligue des champions · Journée 6": the competition and the round of a match, in the language of the interface. */
private fun leagueAndRound(f: Fixture): String = listOfNotNull(tr(f.league), f.round?.let(::roundName)).joinToString(" · ")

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
                Tx(tr("Football needs a data key"), 26, 800)
                Tx(
                    tr("Fixtures, scores, line-ups and match statistics come from API-Football. Its free plan (100 requests a day) is enough for one viewer. Create an account on api-football.com, copy the key from your dashboard, and enter it in Settings › Football."),
                    17, color = text(.88f), maxLines = 6, lineHeight = 1.5f,
                )
                Tx(tr("Tuner then finds, in your own guide, which of your channels shows each match."), 16, color = text(.8f), maxLines = 2)
            }
        }
        return
    }
    val lines = app.hubLines()
    val focused = app.hubFocus()
    Row(Modifier.fillMaxSize().padding(start = 20.dp, top = 92.dp, end = 20.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().panel().padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Tx(tr("Football"), 22, 800, modifier = Modifier.padding(end = 10.dp))
                HUB_TABS.forEachIndexed { i, name ->
                    val on = st.z == "tabs" && st.tab == i
                    Box(Modifier.tap { app.tapHubTab(i) }.glow(on, 999).accentPill(st.tab == i, 999).round(999, fill(on, if (st.tab == i) white(.10f) else Color.Transparent)).padding(horizontal = 14.dp, vertical = 7.dp)) {
                        Tx(tr(name), 16, 700, onFill(on, if (st.tab == i) T.Text else text(.85f)))
                    }
                }
                val note = if (st.tab == 0) fb.error ?: fb.guideNote.ifEmpty { if (fb.loading && lines.isEmpty()) tr("Loading fixtures…") else "" }
                else fb.tablesError ?: app.tableRow()?.let { tr(if (fb.follows(it)) "OK  Stop following %s" else "OK  Follow %s", it.team.label) }.orEmpty()
                Tx(note, 15, color = T.Warn.takeIf { (st.tab == 0 && fb.error != null) || (st.tab != 0 && fb.tablesError != null) } ?: text(.8f), modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
            }
            if (st.tab == 3) {
                ClubsTab(app, st)
                return@Column
            }
            if (st.tab != 0) {
                TablesTab(app, st)
                return@Column
            }
            if (app.footballCards) {
                MatchCards(app, st)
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
                Tx(tr(if (fb.error != null) "Fixtures couldn't be loaded." else "No match today or tomorrow in the competitions you follow."), 17, color = text(.85f), modifier = Modifier.padding(12.dp))
            }
        }
        if (st.tab == 0 && !app.footballCards) MatchMenu(app, st, focused, Modifier.width(400.dp).fillMaxHeight().panel().padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 18.dp))
    }
    // With the matches as cards, a match's menu is not always there: it comes over the cards when OK is held on one.
    AnimatedVisibility(
        app.footballCards && st.tab == 0 && st.z == "side",
        enter = slideInHorizontally(tween(220)) { it / 4 } + fadeIn(tween(160)), exit = slideOutHorizontally(tween(180)) { it / 4 } + fadeOut(tween(140)),
    ) {
        Box(Modifier.fillMaxSize().padding(top = 92.dp, end = 20.dp, bottom = 20.dp), contentAlignment = Alignment.CenterEnd) {
            // Solid under its glass rim: the cards it lies over must not show through its text.
            MatchMenu(app, st, focused, Modifier.width(400.dp).fillMaxHeight().round(22, Color(0xFF12151B)).panel(22, Color.Transparent, white(.22f)).padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 18.dp))
        }
    }
}

/** A match's own menu: its two clubs (OK follows one), every channel of the viewer's that shows it, its details, its reminder. */
@Composable
private fun MatchMenu(app: AppState, st: FootballState, focused: Fixture?, modifier: Modifier) {
    val fb = app.football
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // A menu once ▶ has stepped into it: the match's channels, its details, its reminder; above them, its two clubs.
        val inMenu = st.z == "side"
        val channels = focused?.let { fb.channels[it.id] }.orEmpty()
        val remind = focused != null && app.canRemind(focused)
        if (focused != null) {
            Tx(leagueAndRound(focused), 15, 800, text(.85f), spacing = .03f)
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
            if (announced.isNotEmpty()) Tx(tr("Announced on %s", announced.joinToString(", ")), 16, 700, maxLines = 2, lineHeight = 1.3f)
            // The reminder's line takes the place of one channel.
            val rows = if (remind) SIDE_ROWS - 1 else SIDE_ROWS
            val at = if (inMenu) st.side.coerceIn(0, channels.size) else 0
            val count = if (channels.size > rows) "  ·  " + tr("%d OF %d", minOf(at, channels.size - 1) + 1, channels.size) else ""
            Tx(if (channels.isEmpty()) tr("NOT FOUND AMONG YOUR CHANNELS") else tr("ON YOUR CHANNELS") + count, 14, 800, text(.75f), spacing = .06f)
            if (channels.isEmpty()) {
                Tx(
                    fb.guideNote.ifEmpty { tr("No channel of yours carries that name, and none lists this match in its guide around kick-off.") },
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
                                if (i == 0 && !inMenu) KeyTag(tr("OK"))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (focused != null) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            fun line(side: Int): () -> Unit = { app.touch(false, press = true) { app.foot = st.copy(z = "side", side = side) } }
            SideAction(Icons.Stats, tr("Line-ups, events and stats"), inMenu && st.side == channels.size, line(channels.size)) { Ic(Icons.ChevronRight, 20) }
            if (remind) {
                val set = app.reminderOn(focused)
                SideAction(if (set) Icons.BellOn else Icons.Bell, tr("Remind me at kick-off"), inMenu && st.side == channels.size + 1, line(channels.size + 1)) { Tx(tr(if (set) "On" else "Off"), 16, 800) }
            }
            // A match begun or over, from its kick-off, out of the archive of one of its channels.
            app.kickoffReplay(focused)?.let { c ->
                val at = channels.size + (if (remind) 2 else 1)
                SideAction(Icons.Replay, tr("From kick-off"), inMenu && st.side == at, line(at)) { Tx(c.name, 14, 700, text(.8f)) }
            }
        }
        val hint = when {
            focused == null -> ""
            !inMenu -> tr(if (channels.isEmpty()) "OK  Details      ▶  Reminder, teams" else "OK  Watch      ▶  Channels, reminder, teams")
            st.side < 0 -> (if (st.team > 0) focused.away else focused.home).let { tr(if (fb.isFavourite(it)) "OK  Stop following %s" else "OK  Follow %s", it.label) }
            st.side == 0 -> tr("OK  Choose      ▲  Teams, then reminder      ◀  Matches")
            else -> tr("OK  Choose      ▶  Details      ◀  Matches")
        }
        Tx(hint, 15, color = text(.8f))
    }
}

// ------------------------------------------------------------------ the matches as cards

private const val CARD_W = 229
private const val CARD_H = 146
private const val FEATURED_H = 300
private const val SHELF_H = 30 + CARD_H
private const val ROW_GAP = 18

/** The room left round the cards, inside the area they are cut to, for the growth and the halo of the one in focus. */
private const val CARD_ROOM = 10

/** Lets what follows be wider than its place by [by] on each side, centred on it. */
private fun Modifier.outset(by: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

/**
 * The Matches tab as cards (see [AppState.hubCardRows]): above them a line for the followed clubs' next
 * match; then the featured matches, one large and four beside it; then a row of cards for each day. The
 * rows slide up as the focus goes down, and each row slides sideways under its own focus.
 */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.MatchCards(app: AppState, st: FootballState) {
    val fb = app.football
    val rows = app.hubCardRows()
    // "All" or "Live", and beside them the followed clubs' next match.
    Row(Modifier.fillMaxWidth().padding(bottom = (12 - CARD_ROOM).dp).height(46.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val playing = app.liveCount()
        for (live in listOf(false, true)) {
            val chosen = st.live == live
            val on = st.z == "filter" && chosen
            Row(
                Modifier.tap { app.tapHubFilter(live) }.glow(on, 999).accentPill(chosen, 999).round(999, fill(on, if (chosen) white(.10f) else white(.06f))).padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (live) Box(Modifier.size(8.dp).drawBehind { drawCircle(if (playing > 0) T.Live else Color.White.copy(alpha = .4f)) })
                Tx(if (live) tr("Live") else tr("All"), 16, 700, onFill(on, if (chosen) T.Text else text(.85f)))
                if (live && playing > 0) Tx(playing.toString(), 15, 800, text(.9f))
            }
        }
        app.homeMatch()?.let { NextMatchLine(app, it, Modifier.weight(1f).padding(start = 6.dp)) }
    }
    if (rows.isEmpty()) {
        if (!fb.loading) Tx(
            tr(if (st.live) "No match is being played right now." else if (fb.error != null) "Fixtures couldn't be loaded." else "No match today or tomorrow in the competitions you follow."),
            17, color = text(.85f), modifier = Modifier.padding(12.dp),
        )
        return
    }
    val (fr, fc) = app.cardFocus(rows)
    val active = st.z == "list" || st.z == "side"
    val featured = rows[0].first.isEmpty()
    // How far the rows above the one in focus have slid out of the way.
    val top = if (fr == 0) 0 else (if (featured) FEATURED_H + ROW_GAP else 0) + (fr - if (featured) 1 else 0) * (SHELF_H + ROW_GAP)
    val slid by animateFloatAsState(top.toFloat(), following(Glide), label = "cards")
    // The rows are cut where they slide out at the top and bottom. Sideways and at the top the cut is set a
    // little outside the cards: a card in focus grows and has a halo, and cut flush it lost its left edge.
    Box(Modifier.weight(1f).fillMaxWidth().outset(CARD_ROOM.dp).clipToBounds().padding(start = CARD_ROOM.dp, end = CARD_ROOM.dp, top = CARD_ROOM.dp)) {
        Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).graphicsLayer { translationY = -slid.dp.toPx() }, verticalArrangement = Arrangement.spacedBy(ROW_GAP.dp)) {
            rows.forEachIndexed { r, (title, list) ->
                // Only the rows about the one in focus are built: the others are out of sight, and building every
                // day's cards cost a weak TV half a second when the screen opened. A space keeps their place.
                if (r < fr - 1 || r > fr + 2) { Spacer(Modifier.height((if (title.isEmpty()) FEATURED_H else SHELF_H).dp)); return@forEachIndexed }
                val at = if (active && r == fr) fc else -1
                if (title.isEmpty()) FeaturedRow(app, list, at) else Shelf(app, r, title, list, at, if (r == fr) fc else 0)
            }
        }
    }
    Tx(tr("OK  Watch      Hold OK  Channels, reminder, teams"), 14, color = text(.8f), modifier = Modifier.fillMaxWidth().padding(top = 8.dp), align = TextAlign.End)
}

/** The followed clubs' next match on one line: who, when, on which channel once that is known, and how long until kick-off. */
@Composable
private fun NextMatchLine(app: AppState, f: Fixture, modifier: Modifier) {
    val (home, away) = clubColours(f)
    val channel = app.football.channels[f.id]?.firstOrNull()?.name
    val left = f.kickoff - app.now
    Row(
        modifier.fillMaxHeight().clip(RoundedCornerShape(14.dp))
            .drawBehind { drawRect(Brush.horizontalGradient(listOf(home.copy(alpha = .30f), away.copy(alpha = .16f), Color.Transparent))) }.padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Crest(f.home, 26); Crest(f.away, 26)
        Tx("${f.home.label} – ${f.away.label}", 18, 800)
        Tx(listOfNotNull(tr(f.league), app.matchWhen(f), channel?.let { tr("on %s", it) } ?: tr("channel to be confirmed")).joinToString("  ·  "), 15, color = text(.85f), modifier = Modifier.weight(1f))
        if (app.football.inPlay(f, app.now)) LiveBadge() else if (left > 0) Tx(countdown(left), 18, 800)
    }
}

/** "1 d 18 h", "2 h 05", "12 min": what is left before kick-off. */
private fun countdown(millis: Long): String {
    val m = millis / MINUTE
    return if (m >= 24 * 60) tr("%d d %d h", m / (24 * 60), m / 60 % 24) else minutesLabel(millis)
}

@Composable
private fun FeaturedRow(app: AppState, list: List<Fixture>, focus: Int) {
    Row(Modifier.height(FEATURED_H.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        HeroCard(app, list[0], focus == 0, Modifier.weight(1f).fillMaxHeight().tap { app.tapCard(0, 0) })
        if (list.size > 1) Column(Modifier.width((2 * 283 + 14).dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (line in 0..1) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                for (col in 0..1) {
                    val i = 1 + line * 2 + col
                    val f = list.getOrNull(i)
                    if (f == null) Box(Modifier.weight(1f)) else MatchCard(app, f, focus == i, Modifier.weight(1f).fillMaxHeight().tap { app.tapCard(0, i) })
                }
            }
        }
    }
}

/** The match put forward: the two crests large on the colours of the two clubs, with what is needed to decide to watch it. */
@Composable
private fun HeroCard(app: AppState, f: Fixture, focused: Boolean, modifier: Modifier) {
    val fb = app.football
    val (home, away) = clubColours(f)
    val live = fb.inPlay(f, app.now)
    val channel = fb.channels[f.id]?.firstOrNull()
    Box(
        modifier.scale(1f + .012f * focusFraction(focused)).glow(focused, 22).clip(RoundedCornerShape(22.dp))
            .drawBehind {
                drawRect(Color(0xFF0C0F14))
                drawRect(Brush.horizontalGradient(listOf(home.copy(alpha = .55f), Color.Transparent), endX = size.width * .62f))
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, away.copy(alpha = .42f)), startX = size.width * .45f))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .55f)), startY = size.height * .45f))
            },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            if (live) LiveBadge(fb.clock(f).ifEmpty { tr("LIVE") }) else Tx(app.matchDay(f).uppercase(), 15, 800, text(.9f), spacing = .05f)
            Tx(leagueAndRound(f).uppercase(), 14, 800, text(.8f), Modifier.weight(1f), align = TextAlign.End, spacing = .05f)
        }
        Row(Modifier.align(Alignment.Center).padding(bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Crest(f.home, 112)
            Tx(if (f.started && f.homeGoals != null) "${f.homeGoals} – ${f.awayGoals ?: 0}" else formatTime(f.kickoff), 44, 800, spacing = -.02f)
            Crest(f.away, 112)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 24.dp, end = 24.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (fb.isFavourite(f.home) || fb.isFavourite(f.away)) Ic(Icons.Star, 18, GOLD)
                Tx("${f.home.label} – ${f.away.label}", 26, 800)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (channel != null) { Ic(Icons.Tv, 18, text(.85f)); Tx(channel.name, 16, 600, text(.9f)) } else Tx(tr("Not found among your channels"), 16, color = text(.75f))
                if (app.canRemind(f) && app.reminderOn(f)) Ic(Icons.BellOn, 17, text(.85f))
            }
        }
    }
}

/** One match as a card: a strip in the two clubs' colours, the competition, the two sides one under the other with the score, and when or where. */
@Composable
private fun MatchCard(app: AppState, f: Fixture, focused: Boolean, modifier: Modifier, dayKnown: Boolean = false) {
    val fb = app.football
    val (home, away) = clubColours(f)
    val live = fb.inPlay(f, app.now)
    val clock = fb.clock(f)
    val channel = fb.channels[f.id]?.firstOrNull()
    Column(
        modifier.scale(1f + .02f * focusFraction(focused)).glow(focused, 18).clip(RoundedCornerShape(18.dp)).background(white(.06f)).focusFill(focused)
            .drawBehind {
                // The strip along the top: the home side's colour, then the visitors'.
                val h = 4.dp.toPx()
                drawRect(home, size = androidx.compose.ui.geometry.Size(size.width / 2, h))
                drawRect(away, Offset(size.width / 2, 0f), androidx.compose.ui.geometry.Size(size.width / 2, h))
            }.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tx(tr(f.league), 14, color = text(.75f), modifier = Modifier.weight(1f))
            if (live) LiveBadge(clock.ifEmpty { tr("LIVE") }) else Tx(if (f.settled) clock else if (dayKnown) formatTime(f.kickoff) else app.matchWhen(f), 14, 800, text(.9f))
        }
        for ((team, goals) in listOf(f.home to f.homeGoals, f.away to f.awayGoals)) {
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Crest(team, 26)
                Tx(team.label, 18, 800, modifier = Modifier.weight(1f))
                if (fb.isFavourite(team)) Ic(Icons.Star, 14, GOLD)
                if (f.started && goals != null) Tx(goals.toString(), 19, 800)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (channel != null) { Ic(Icons.Tv, 15, text(.7f)); Tx(channel.name, 13, color = text(.75f), modifier = Modifier.weight(1f)) } else Spacer(Modifier.weight(1f))
            if (app.canRemind(f) && app.reminderOn(f)) Ic(Icons.BellOn, 15, text(.7f))
        }
    }
}

/** One day's matches as a line of cards that slides under the focus; only the cards in view (and one either side) exist. */
@Composable
private fun Shelf(app: AppState, row: Int, title: String, list: List<Fixture>, focus: Int, at: Int) {
    val first = windowTop(at, list.size, 5, lead = 2)
    val slid by animateFloatAsState(first.toFloat(), following(Glide), label = "shelf")
    Column(Modifier.height(SHELF_H.dp)) {
        Box(Modifier.height(30.dp).padding(start = 4.dp), contentAlignment = Alignment.TopStart) { Tx(title, 14, 800, text(.75f), spacing = .06f) }
        Box(Modifier.fillMaxWidth().height(CARD_H.dp)) {
            for (i in maxOf(0, first - 1)..minOf(list.size - 1, first + 5)) key(list[i].id) {
                MatchCard(
                    app, list[i], focus == i,
                    Modifier.graphicsLayer { translationX = (i - slid) * (CARD_W + 14).dp.toPx() }.size(CARD_W.dp, CARD_H.dp).tap { app.tapCard(row, i) },
                    dayKnown = true,
                )
            }
        }
    }
}

/** The followed clubs: one pill each, then the page of the one chosen: its place in its league, what it plays next, how its last matches went. */
@Composable
private fun ClubsTab(app: AppState, st: FootballState) {
    val fb = app.football
    val favs = fb.favourites
    val fav = app.clubInFocus()
    // A national team's page comes from ESPN and needs no key.
    if (fav == null || (!fb.hasTablesKey && !fav.national)) {
        Tx(
            if (fav != null || !fb.hasTablesKey) tr("A team's page comes from football-data.org, with a second free key. Enter it in Settings › Football › football-data.org key.")
            else tr("No team followed yet. Press OK on a team in Tables; or ▶ on a match, then ▲ to reach its two teams."),
            17, color = text(.88f), maxLines = 4, lineHeight = 1.5f, modifier = Modifier.padding(12.dp),
        )
        return
    }
    val at = favs.indexOf(fav)
    val id = fb.pageId(fav)
    val team = kotlin.math.abs(id)
    // Asked again when its number at the scores service is found (the tables it is looked up in arrive one by one).
    LaunchedEffect(fav.name, id, fb.tables.size) { fb.loadClub(fav) }
    Row(Modifier.padding(start = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        favs.forEachIndexed { i, f ->
            val on = st.z == "comp" && at == i
            Row(
                Modifier.tap { app.tapHubClub(i) }.glow(on, 999).accentPill(at == i, 999).round(999, fill(on, if (at == i) white(.10f) else white(.06f))).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Crest(Team(f.id, f.name, f.logo), 22)
                Tx(teamName(f.name), 16, 700, onFill(on))
            }
        }
    }
    // Where it stands in its league, once that table has been read.
    val standing = fb.standing(fav)
    Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Tx(
            standing?.let { (code, r) ->
                val where = listOfNotNull(tr(competitionName(code)), r.group.takeIf { it.isNotEmpty() }?.let { tr("Group %s", it) }).joinToString(" · ")
                tr("%s · %s place · %d pts", where, ordinal(r.position), r.points) + "  ·  " + tr("%d W  %d D  %d L", r.won, r.draw, r.lost)
            }.orEmpty(),
            16, 700, text(.9f),
        )
    }
    val lines = app.clubLines()
    if (lines.isEmpty()) {
        Tx(fb.clubError ?: if (fb.clubMatches[id] == null) tr("Loading its matches…") else tr("No match of this team in the weeks around today."), 17, color = text(.85f), maxLines = 3, lineHeight = 1.4f, modifier = Modifier.padding(14.dp))
        return
    }
    key(id) {
        SlidingList(lines.size, st.row, 8, 42, gap = 4, lead = 3, cursor = st.z == "table", onTap = { app.foot = st.copy(z = "table", row = it) }, onDrag = { app.foot = st.copy(z = "table", row = it) }) { i, focused ->
            when (val line = lines[i]) {
                is ClubLine.Head -> Box(Modifier.fillMaxSize().padding(start = 14.dp, bottom = 4.dp), contentAlignment = Alignment.BottomStart) { Tx(line.title, 14, 800, text(.75f), spacing = .06f) }
                is ClubLine.Match -> Tint(focused) {
                    val m = line.line
                    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tx(formatDay(m.kickoff).replaceFirstChar { it.uppercase() }, 15, 700, modifier = Modifier.width(120.dp))
                        Tx(tr(competitionName(m.code, m.league)), 15, color = LocalSub.current, modifier = Modifier.width(170.dp))
                        Tx(teamName(m.homeName), 17, if (m.homeId == team) 800 else 600, modifier = Modifier.weight(1f), align = TextAlign.End)
                        Crest(Team(0, m.homeName, m.homeCrest), 26)
                        Tx(if (line.result != null) "${m.homeGoals} – ${m.awayGoals}" else formatTime(m.kickoff), 17, 800, modifier = Modifier.width(66.dp), align = TextAlign.Center)
                        Crest(Team(0, m.awayName, m.awayCrest), 26)
                        Tx(teamName(m.awayName), 17, if (m.awayId == team) 800 else 600, modifier = Modifier.weight(1f))
                        Box(Modifier.width(34.dp), contentAlignment = Alignment.CenterEnd) { line.result?.let { ResultPills(it.toString()) } }
                    }
                }
            }
        }
    }
}

/** League tables and top scorers: a row of competitions, then the table, which scrolls under a cursor. */
@Composable
private fun TablesTab(app: AppState, st: FootballState) {
    val fb = app.football
    if (!fb.hasTablesKey) {
        Tx(
            tr("Tables and top scorers come from football-data.org, with a second free key (five leagues and the Champions League). Enter it in Settings › Football › football-data.org key."),
            17, color = text(.88f), maxLines = 4, lineHeight = 1.5f, modifier = Modifier.padding(12.dp),
        )
        return
    }
    val comps = app.hubCompetitions()
    val comp = st.comp.coerceIn(0, comps.size - 1)
    val code = comps[comp].first
    LaunchedEffect(st.tab, code) { if (st.tab == 1) fb.loadTable(code) else fb.loadScorers(code) }
    // More pills than fit once the national teams' groups follow the leagues: the row slides to keep the chosen one in view.
    val pills = rememberScrollState()
    val starts = remember { HashMap<Int, Int>() }
    LaunchedEffect(comp, comps.size) { starts[comp]?.let { pills.animateScrollTo((it - 120).coerceAtLeast(0)) } }
    Row(Modifier.fillMaxWidth().horizontalScroll(pills).padding(start = 4.dp, bottom = 8.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        comps.forEachIndexed { i, (_, name) ->
            val on = st.z == "comp" && comp == i
            Box(
                Modifier.onGloballyPositioned { starts[i] = it.positionInParent().x.toInt() }.tap { app.tapHubCompetition(i) }.glow(on, 999).accentPill(comp == i, 999)
                    .round(999, fill(on, if (comp == i) white(.10f) else white(.06f))).padding(horizontal = 14.dp, vertical = 8.dp),
            ) { Tx(tr(name), 16, 700, onFill(on)) }
        }
    }
    @Composable
    fun Cell(text: String, width: Int, bold: Boolean = false, head: Boolean = false) =
        Tx(text, if (head) 14 else 16, if (bold || head) 800 else 600, if (head) text(.75f) else LocalFg.current, Modifier.width(width.dp), align = TextAlign.Center, spacing = if (head) .04f else 0f)
    if (st.tab == 1) {
        val rows = fb.tables[code]
        // A competition played in groups (the national teams'): a column for the group, and a line between two groups.
        val groups = rows?.any { it.group.isNotEmpty() } == true
        Row(Modifier.fillMaxWidth().height(30.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (groups) Cell(tr("GROUP"), 84, head = true)
            Cell("#", 40, head = true); Spacer(Modifier.width(38.dp)); Tx(tr("TEAM"), 14, 800, text(.75f), Modifier.weight(1f), spacing = .04f)
            // Played, won, drawn, lost: one letter each, and not the same letters in French ("P" is a match lost there).
            Cell(trc("table", "P"), 56, head = true); Cell(trc("table", "W"), 56, head = true); Cell(trc("table", "D"), 56, head = true); Cell(trc("table", "L"), 56, head = true)
            Cell(tr("GOALS"), 90, head = true); Cell("+/-", 64, head = true); Cell(tr("PTS"), 70, head = true)
        }
        if (rows == null) Tx(fb.tablesError ?: tr("Loading the table…"), 17, color = text(.85f), modifier = Modifier.padding(14.dp))
        else key(code) {
            // Until the focus comes into the table, it shows the followed team's part of it (its group, in a table of fourteen).
            val shown = if (st.z == "table") st.row else app.followedRow(code)
            // The group's letter heads each group, and the top line in view when a group's first lines have scrolled off.
            val top = windowTop(shown, rows.size, 9, 4)
            SlidingList(rows.size, shown, 9, 42, gap = 4, lead = 4, cursor = st.z == "table", onTap = { app.foot = st.copy(z = "table", row = it) }, onDrag = { app.foot = st.copy(z = "table", row = it) }) { i, focused ->
                val r = rows[i]
                val newGroup = groups && i > 0 && rows[i - 1].group != r.group
                Tint(focused) {
                    Row(
                        Modifier.fillMaxSize().then(if (newGroup) Modifier.drawBehind { drawLine(white(.16f), Offset(0f, -2.dp.toPx()), Offset(size.width, -2.dp.toPx()), 1.dp.toPx()) } else Modifier)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (groups) Cell(r.group.takeIf { i == top || newGroup }.orEmpty(), 84, bold = true)
                        Cell(r.position.toString(), 40, bold = true)
                        Box(Modifier.width(38.dp)) { Crest(r.team, 26) }
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Tx(r.team.label, 17, 700, modifier = Modifier.weight(1f, fill = false))
                            if (fb.follows(r)) Ic(Icons.Star, 15, GOLD)
                        }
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
            Cell("#", 40, head = true); Tx(tr("PLAYER"), 14, 800, text(.75f), Modifier.weight(1f).padding(start = 8.dp), spacing = .04f)
            Tx(tr("CLUB"), 14, 800, text(.75f), Modifier.width(300.dp), spacing = .04f)
            Cell(tr("GOALS"), 80, head = true); Cell(tr("ASSISTS"), 90, head = true); Cell(tr("PENS"), 70, head = true); Cell(tr("PLAYED"), 90, head = true)
        }
        if (rows == null) Tx(fb.tablesError ?: tr("Loading the scorers…"), 17, color = text(.85f), modifier = Modifier.padding(14.dp))
        else key(code) {
            SlidingList(rows.size, st.row, 9, 42, gap = 4, lead = 4, cursor = st.z == "table", onTap = { app.foot = st.copy(z = "table", row = it) }, onDrag = { app.foot = st.copy(z = "table", row = it) }) { i, focused ->
                val r = rows[i]
                Tint(focused) {
                    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cell((i + 1).toString(), 40, bold = true)
                        Tx(r.name, 17, 700, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        Row(Modifier.width(300.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Crest(r.team, 24); Tx(r.team.label, 16, color = LocalSub.current)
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
            Tx(team.label, 17, 800, maxLines = 2, align = TextAlign.Center, lineHeight = 1.2f)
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
                Tx((tr(if (p.at >= f.kickoff) "Started at %s" else "Kick-off at %s", formatTime(f.kickoff)) + " · " + tr(f.league)).uppercase(), 13, 800, text(.8f), spacing = .06f)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Crest(f.home, 26)
                    Tx("${f.home.label} – ${f.away.label}", 20, 800, modifier = Modifier.weight(1f, fill = false))
                    Crest(f.away, 26)
                }
                Tx(p.channel?.let { tr("On %s", it.name) } ?: tr("Not found among your channels"), 15, color = text(.85f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { KeyTag(tr("OK")); Tx(tr(if (p.channel != null) "Watch" else "Open"), 15, 700) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { KeyTag(tr("Back")); Tx(tr("Dismiss"), 15, 700) }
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
            Tx(f.home.label, 17, 700, modifier = Modifier.weight(1f), align = TextAlign.End)
            if (starHome) Ic(Icons.Star, 14, GOLD)
            Crest(f.home, 30)
            Tx(if (f.started && f.homeGoals != null) "${f.homeGoals} – ${f.awayGoals}" else "–", 18, 800, modifier = Modifier.width(62.dp), align = TextAlign.Center)
            Crest(f.away, 30)
            if (starAway) Ic(Icons.Star, 14, GOLD)
            Tx(f.away.label, 17, 700, modifier = Modifier.weight(1f))
            Tx(tr(f.league), 15, color = LocalSub.current, modifier = Modifier.width(166.dp), align = TextAlign.End)
            Box(Modifier.width(20.dp)) { if (bell) Ic(Icons.BellOn, 18, LocalSub.current) }
            Box(Modifier.width(22.dp)) { if (onTv) Ic(Icons.Tv, 20, LocalSub.current) }
        }
    }
}

// ------------------------------------------------------------------ the match in the playback bar

// A figure is found by its label, as the data layer names it; the short name over it is translated where it is drawn.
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
            Tx(f.home.label, 17, 800, modifier = Modifier.weight(1f, fill = false))
            Tx(if (showScore) "${f.homeGoals ?: 0} – ${f.awayGoals ?: 0}" else if (app.football.inPlay(f, app.now)) "–" else formatTime(f.kickoff), 20, 800)
            Tx(f.away.label, 17, 800, modifier = Modifier.weight(1f, fill = false))
            Crest(f.away, 26)
            if (showScore) app.football.clock(f).let { if (it.isNotEmpty()) LiveBadge(it, if (f.live) T.Live else white(.22f)) }
        }
        val stats = d?.stats.orEmpty()
        STRIP_STATS.forEach { (label, short) ->
            stats.firstOrNull { it.label == label }?.let { s ->
                Column(Modifier.padding(start = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Tx(tr(short), 12, 800, text(.7f), spacing = .06f)
                    Tx("${s.home} – ${s.away}", 16, 800)
                }
            }
        }
        if (stats.isEmpty()) Tx(
            if (app.football.exhausted) tr("Score only until %s", app.football.resetTime())
            else tr(if (f.started || app.football.inPlay(f, app.now)) "Figures on their way · Match for everything" else "Line-ups and form under Match"),
            15, color = text(.75f),
        )
    }
}

/**
 * The playback bar's line for a past match a channel is showing again: the two sides and when it was played,
 * without the score or the figures (whoever watches a rerun may not know how it ended). Match has them all.
 */
@Composable
fun RerunStrip(f: Fixture) {
    Row(
        Modifier.fillMaxWidth().round(16, white(.08f)).padding(horizontal = 16.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Crest(f.home, 26)
            Tx(f.home.label, 17, 800, modifier = Modifier.weight(1f, fill = false))
            Tx("–", 20, 800)
            Tx(f.away.label, 17, 800, modifier = Modifier.weight(1f, fill = false))
            Crest(f.away, 26)
            LiveBadge(tr("RERUN"), white(.22f))
        }
        Tx(tr("Played %s · score and figures under Match", formatDay(f.kickoff)), 15, color = text(.75f))
    }
}

// ------------------------------------------------------------------ the match panel

private data class LineupRow(val home: String, val away: String, val head: Boolean = false)

private fun lineupRows(home: Lineup?, away: Lineup?): List<LineupRow> {
    fun names(l: Lineup?, bench: Boolean) = (if (bench) l?.bench else l?.starters).orEmpty().map { "${it.number ?: ""}  ${it.name}".trim() }
    fun pair(a: List<String>, b: List<String>) = (0 until maxOf(a.size, b.size)).map { LineupRow(a.getOrElse(it) { "" }, b.getOrElse(it) { "" }) }
    return listOf(LineupRow(home?.formation ?: "—", away?.formation ?: "—", head = true)) + pair(names(home, false), names(away, false)) +
        listOf(LineupRow(tr("BENCH"), tr("BENCH"), head = true)) + pair(names(home, true), names(away, true)) +
        listOf(LineupRow(tr("COACH"), tr("COACH"), head = true), LineupRow(home?.coach ?: "—", away?.coach ?: "—"))
}

/** What the data service says of a card or of a video review, word for word; the screens look these up in the dictionary. */
private val EVENT_DETAILS = listOf(
    "Yellow Card", "Red Card", "Second Yellow card", "Goal cancelled", "Goal confirmed", "Goal Disallowed - offside", "Goal Disallowed - handball",
    "Goal Disallowed - Foul", "Penalty confirmed", "Penalty cancelled", "Penalty awarded", "Card upgrade", "Card reviewed", "Red card cancelled",
)

/** An event's [detail] in the language of the interface when it is one of the service's usual ones, as it came otherwise. */
private fun detailText(detail: String): String =
    if (Lang.french) EVENT_DETAILS.firstOrNull { it.equals(detail.trim(), true) }?.let { tr(it) } ?: detail else detail

private fun eventText(e: MatchEvent): String = when {
    e.type.equals("Goal", true) -> listOfNotNull(
        e.player, when {
            e.detail.contains("Own", true) -> tr("(own goal)")
            e.detail.contains("Missed", true) -> tr("— penalty missed")
            e.detail.contains("Penalty", true) -> tr("(pen.)")
            else -> null
        }, e.other?.let { tr("· assist %s", it) },
    ).joinToString(" ")
    e.type.equals("subst", true) -> trc("substitution", "%s for %s", e.other ?: "?", e.player ?: "?") // the API names who goes off first, then who comes on
    e.type.equals("Var", true) -> "VAR · ${detailText(e.detail)}"
    else -> e.player ?: detailText(e.detail)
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
    val scoreOnly = tr(
        if (fb.hasTablesKey) "Only the score is known for now: today's free calls to API-Football are used up, and the score comes from football-data.org. Line-ups, events and statistics are back at %s."
        else "Only the score is known for now: today's free calls to API-Football are used up. Line-ups, events and statistics are back at %s.",
        fb.resetTime(),
    )
    val several = fb.fixtures.size > 1
    // Touch: a tap beside the panel closes it, as Back does.
    Box(Modifier.fillMaxSize().tap { app.key(Key.Back) }.background(if (overVideo) Color.Transparent else Color(0xFF06080C).copy(alpha = .6f)).padding(16.dp), contentAlignment = Alignment.TopEnd) {
        Column(Modifier.width(540.dp).fillMaxHeight().tap { }.then(if (overVideo) Modifier.panel(26) else Modifier.solidPanel(26)).padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (f == null) {
                Tx(fb.error ?: tr("Loading the match…"), 17, color = text(.85f), maxLines = 3)
                return@Column
            }
            val sides = clubColours(f)
            Tx(leagueAndRound(f), 15, 800, text(.85f), spacing = .03f)
            // The match itself takes the focus with ▲ from the top: ◀ ▶ then go through the other matches.
            Tint(st.head) {
                Row(
                    Modifier.fillMaxWidth().glow(st.head, 18).round(18, fill(st.head, Color.Transparent)).padding(horizontal = if (several) 4.dp else 0.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (several) Ic(Icons.ChevronLeft, 20, LocalFg.current.copy(alpha = if (st.head) .9f else .45f))
                    Crest(f.home, 40)
                    // Under a finger, the home side of the heading goes to the match before, the away side to the next.
                    Tx(f.home.label, 18, 800, modifier = Modifier.weight(1f).tap { if (several) app.stepMatch(false) }, maxLines = 2, lineHeight = 1.15f)
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Tx(if (safe) scoreOrTime(f) else "– – –", 36, 800, spacing = -.02f)
                        if (safe) fb.clock(f).let { if (it.isNotEmpty()) LiveBadge(it, if (f.live) T.Live else white(.22f)) }
                    }
                    Tx(f.away.label, 18, 800, modifier = Modifier.weight(1f).tap { if (several) app.stepMatch(true) }, maxLines = 2, lineHeight = 1.15f, align = TextAlign.End)
                    Crest(f.away, 40)
                    if (several) Ic(Icons.ChevronRight, 20, LocalFg.current.copy(alpha = if (st.head) .9f else .45f))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MATCH_TABS.forEachIndexed { i, name ->
                    val on = st.tab == i
                    // While the match has the focus the current tab is only marked, not lit.
                    Box(Modifier.tap { app.tapMatchTab(i) }.glow(on && !st.head, 999).accentPill(on, 999).round(999, fill(on && !st.head, if (on) white(.10f) else white(.08f))).padding(horizontal = 14.dp, vertical = 9.dp)) { Tx(tr(name), 16, 700, onFill(on && !st.head)) }
                }
            }
            // The Form tab is fetched the first time it is looked at (one call per match, then kept), and not
            // for a match merely passed over on the way to another.
            LaunchedEffect(st.id, st.tab) { if (MATCH_TABS[st.tab] == "Form") { kotlinx.coroutines.delay(900); fb.loadPreview(st.id) } }
            Column(Modifier.weight(1f)) {
                when {
                    MATCH_TABS[st.tab] == "Form" -> if (fb.exhausted && fb.preview(st.id) == null) Tx(scoreOnly, 17, color = text(.85f), maxLines = 5, lineHeight = 1.5f) else FormTab(app, st, f)
                    detail == null && (fb.exhausted || f.id < 0) -> Tx(
                        if (fb.exhausted) scoreOnly else tr("Only the score is known for this match so far. Its line-ups, events and statistics will follow."),
                        17, color = text(.85f), maxLines = 5, lineHeight = 1.5f,
                    )
                    detail == null -> Tx(
                        fb.error ?: if (delay > 0 && fb.hasReading(st.id)) tr("Catching up with your stream: the data is held back %d s so it can't run ahead of the picture. About %d s to go.", app.footballDelay, fb.waitFor(st.id, delay))
                        else tr("Loading the match…"),
                        17, color = text(.85f), maxLines = 5, lineHeight = 1.5f,
                    )
                    // Only the score and the events are known so far (they come with the list of matches in play).
                    st.tab != 0 && !detail.full -> Tx(fb.error ?: tr("Loading the match…"), 17, color = text(.85f), maxLines = 3, lineHeight = 1.5f)
                    st.tab == 0 -> {
                        val events = detail.events.asReversed()
                        SideEffect { app.matchScrollMax = events.size - 9 }
                        if (events.isEmpty()) Tx(if (f.started) tr("Nothing to report yet.") else tr("Kick-off at %s. Line-ups usually arrive 30 to 60 minutes before.", formatTime(f.kickoff)), 17, color = text(.85f), maxLines = 3, lineHeight = 1.5f)
                        SlidingList(events.size, st.scroll.coerceIn(0, maxOf(0, events.size - 9)), 9, 40, gap = 4, lead = 0, onDrag = { app.scrollMatch(it) }) { i, _ -> EventRow(events[i]) }
                    }
                    st.tab == 1 -> {
                        SideEffect { app.matchScrollMax = detail.stats.size - 8 }
                        if (detail.stats.isEmpty()) Tx(tr("No statistics for this match yet."), 17, color = text(.85f))
                        SlidingList(detail.stats.size, st.scroll.coerceIn(0, maxOf(0, detail.stats.size - 8)), 8, 46, gap = 4, lead = 0, onDrag = { app.scrollMatch(it) }) { i, _ ->
                            val s = detail.stats[i]
                            val h = s.home.trimEnd('%').toFloatOrNull() ?: 0f
                            val a = s.away.trimEnd('%').toFloatOrNull() ?: 0f
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Tx(s.home, 17, 800, modifier = Modifier.width(80.dp))
                                    Tx(tr(s.label), 15, color = text(.85f), modifier = Modifier.weight(1f), align = TextAlign.Center)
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
                        if (players.isEmpty()) Tx(tr(if (f.started) "No player ratings for this match yet." else "Player ratings come in once the match is under way."), 17, color = text(.85f), maxLines = 3, lineHeight = 1.5f)
                        SlidingList(players.size, st.scroll.coerceIn(0, maxOf(0, players.size - 9)), 9, 40, gap = 4, lead = 0, onDrag = { app.scrollMatch(it) }) { i, _ ->
                            val p = players[i]
                            Row(Modifier.fillMaxSize().round(10, white(.05f)).padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                val r = p.rating
                                Box(Modifier.width(46.dp).height(26.dp).round(8, Color(if (r == null) 0x33FFFFFF else if (r >= 7.5f) 0xFF2FBF71 else if (r >= 6.5f) 0xFFE8EAEE else 0xFFE3A33B)), contentAlignment = Alignment.Center) {
                                    Tx(r?.let { "%.1f".format(Lang.locale, it) } ?: "–", 15, 800, if (r == null) T.Text else T.Ink)
                                }
                                Crest(if (p.home) f.home else f.away, 22)
                                Tx(p.name, 16, 700, modifier = Modifier.weight(1f))
                                Tx(
                                    listOfNotNull(
                                        // "1 shot", "3 shots"; nothing for zero.
                                        tr("%d G", p.goals).takeIf { p.goals > 0 }, tr("%d A", p.assists).takeIf { p.assists > 0 }, plural(p.saves, "%d save", "%d saves").takeIf { p.saves > 0 },
                                        plural(p.shots, "%d shot", "%d shots").takeIf { p.shots > 0 }, plural(p.keyPasses, "%d key pass", "%d key passes").takeIf { p.keyPasses > 0 && p.goals == 0 }, "${p.minutes}'",
                                    ).take(3).joinToString(" · "),
                                    15, color = text(.8f),
                                )
                            }
                        }
                    }
                    else -> {
                        if (detail.home == null && detail.away == null) {
                            Tx(tr("Line-ups aren't out yet. They usually arrive 30 to 60 minutes before kick-off."), 17, color = text(.85f), maxLines = 3, lineHeight = 1.5f)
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
                    if (overVideo) tr("▶ on the picture opens this panel") else null,
                    if (overVideo && delay > 0) tr("goals held back %d s", app.footballDelay) else null,
                ).joinToString(" · "),
                14, color = text(.7f),
            )
            Tx(
                tr(
                    if (st.head) "◀ ▶  Other matches      ▼  Its tabs      Back  Close"
                    else if (several) "◀ ▶  Tabs      ▲ ▼  Scroll      ▲ at the top  Other matches" else "◀ ▶  Tabs      ▲ ▼  Scroll      Back  Close",
                ),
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
        Tx(app.football.error ?: tr("Loading the form guide…"), 17, color = text(.85f), maxLines = 3)
        return
    }
    val lines = buildList {
        add(FormLine.Head(tr("THIS SEASON IN THE LEAGUE")))
        fun record(r: com.perso.tuner.data.TeamRecord?) = r?.let { tr("%d W  %d D  %d L", it.wins, it.draws, it.losses) } ?: "—"
        fun goals(r: com.perso.tuner.data.TeamRecord?) = r?.let { tr("Goals %d : %d", it.goalsFor, it.goalsAgainst) } ?: ""
        add(FormLine.Pair(record(p.home), record(p.away)))
        add(FormLine.Pair(goals(p.home), goals(p.away)))
        add(FormLine.Head(tr("LAST RESULTS, MOST RECENT ON THE RIGHT")))
        add(FormLine.Results(p.home?.form.orEmpty().takeLast(6), p.away?.form.orEmpty().takeLast(6)))
        if (p.compare.isNotEmpty()) {
            add(FormLine.Head(tr("HOW THEY COMPARE")))
            p.compare.forEach { add(FormLine.Compare(it.label, it.home, it.away)) }
        }
        if (p.meetings.isNotEmpty()) {
            add(FormLine.Head(tr("LAST MEETINGS")))
            p.meetings.take(6).forEach { m -> add(FormLine.Text("${formatDate(m.date)}   ${m.home} ${m.homeGoals ?: "–"} – ${m.awayGoals ?: "–"} ${m.away}")) }
        }
        if (p.chances.size == 3) {
            add(FormLine.Head(tr("THE DATA SERVICE'S FORECAST")))
            add(FormLine.Text(tr("%s %s  ·  draw %s  ·  %s %s", f.home.label, p.chances[0], p.chances[1], f.away.label, p.chances[2])))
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
                    Tx(tr(line.label), 14, color = text(.8f), modifier = Modifier.width(104.dp))
                }
            }
            is FormLine.Text -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) { Tx(line.text, 15, color = text(.9f)) }
        }
    }
}

/** "WDLWW" as small coloured squares, each with its letter in the language of the interface. */
@Composable
private fun ResultPills(form: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        form.forEach { c ->
            Box(Modifier.size(24.dp).round(6, Color(when (c) { 'W' -> 0xFF2FBF71; 'L' -> 0xFFD9473F; else -> 0x55FFFFFF })), contentAlignment = Alignment.Center) {
                Tx(trc("form", c.toString()), 13, 800, if (c == 'D') T.Text else Color.White)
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
            Tx(tr("%s · ↵ or Back when you are done", p.hint), 15, color = text(.8f), maxLines = 2)
        }
    }
}
