package com.perso.tuner.ui

import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import coil.compose.AsyncImage
import com.perso.tuner.data.Channel
import com.perso.tuner.data.FolderRef
import com.perso.tuner.data.after
import com.perso.tuner.data.at
import com.perso.tuner.data.label
import com.perso.tuner.player.PlayStatus
import com.perso.tuner.player.showsEvenly
import com.perso.tuner.text.Lang
import com.perso.tuner.text.plural
import com.perso.tuner.text.tr
import com.perso.tuner.text.trc
import kotlinx.coroutines.delay

@Composable
fun PlayScreen(app: AppState) {
    // On the way out (screen cross-fade) there is nothing of ours left to show.
    if (app.screen != Screen.Play) return
    val p = app.play
    val c = app.channel(p.ch)
    val v = p.vod
    val status = app.player.status
    LaunchedEffect(c?.key, v == null) { if (c != null && v == null) app.epg.request(listOf(c)) }

    if (status is PlayStatus.Failed) {
        ErrorCard(app, v?.title ?: c?.name, status.detail, status.unplayable, live = v == null)
        return
    }
    // Touch: a tap on the picture brings the bar up or puts it away; what lies over the picture takes its own taps.
    Box(Modifier.fillMaxSize().tap { app.tapPicture() })
    if (app.player.paused) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(96.dp).panel(999, T.Surface, white(.16f)), contentAlignment = Alignment.Center) { Ic(Icons.Pause, 48) }
        }
    }
    // Subtitles, text or pictures (Blu-ray and DVB ones are images), lifted clear of the OSD when it is up.
    val cues = app.player.cues
    if (cues.isNotEmpty()) {
        val raised = p.osd && !p.sw
        val strip = v == null && app.watchedFixture() != null // the bar is a line taller during a match
        AndroidView(
            factory = { context ->
                SubtitleView(context).apply {
                    setStyle(CaptionStyleCompat(android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null))
                    setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * 1.15f)
                }
            },
            update = { it.setBottomPaddingFraction(if (!raised) .07f else if (strip) .49f else .40f); it.setCues(cues) },
            modifier = Modifier.fillMaxSize(),
        )
    }
    // A stream that was playing and is being brought back: say so, quietly, over the last picture.
    AnimatedVisibility(status == PlayStatus.Loading && app.player.recovering && !p.osd, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) {
        Box(Modifier.fillMaxSize().padding(start = 32.dp, top = 28.dp), contentAlignment = Alignment.TopStart) {
            Row(Modifier.panel(999).padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Ic(Icons.Sync, 18)
                Tx(tr(if (v == null) "Reconnecting…" else "Buffering…"), 16, 700)
            }
        }
    }
    // The OSD rises from the bottom edge, the channel switcher slides in from the left.
    AnimatedVisibility(
        visible = p.osd && !p.sw && (v != null || c != null),
        enter = slideInVertically(tween(220)) { it / 5 } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(200)) { it / 5 } + fadeOut(tween(160)),
    ) {
        Box(Modifier.fillMaxSize()) { if (v != null) VodOsd(app, v, status) else if (c != null) LiveOsd(app, c, status) }
    }
    AnimatedVisibility(
        visible = p.sw && v == null,
        enter = slideInHorizontally(tween(220)) { -it / 4 } + fadeIn(tween(180)),
        exit = slideOutHorizontally(tween(200)) { -it / 4 } + fadeOut(tween(160)),
    ) {
        Box(Modifier.fillMaxSize()) { Switcher(app) }
    }
    AnimatedVisibility(
        visible = p.scores && v == null && !p.osd && !p.sw && p.more < 0,
        enter = slideInVertically(tween(220)) { -it / 3 } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(200)) { -it / 3 } + fadeOut(tween(160)),
    ) {
        Box(Modifier.fillMaxSize()) { ScoresStrip(app) }
    }
    AnimatedVisibility(
        visible = p.more >= 0,
        enter = slideInVertically(tween(220)) { it / 5 } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(200)) { it / 5 } + fadeOut(tween(160)),
    ) {
        Box(Modifier.fillMaxSize()) { MorePanel(app) }
    }
    AnimatedVisibility(
        visible = p.pick != null,
        enter = slideInVertically(tween(220)) { it / 5 } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(200)) { it / 5 } + fadeOut(tween(160)),
    ) {
        Box(Modifier.fillMaxSize()) { PickPanel(app) }
    }
    if (app.playInfo) InfoPanel(app)
}

/** The sound tracks, or the subtitles, to choose from: the one in use is ticked, OK takes the one in focus. */
@Composable
private fun PickPanel(app: AppState) {
    val choices = app.pickChoices()
    if (choices.isEmpty()) return
    val at = app.play.pickI.coerceIn(0, choices.size - 1)
    val subtitles = app.play.pick == "sub"
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.BottomEnd) {
        Column(Modifier.width(460.dp).tap { }.panel(26).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Ic(if (subtitles) Icons.Subtitles else Icons.Audio, 20, text(.8f))
                Tx((if (subtitles) tr("Subtitles") else tr("Sound")).uppercase(), 14, 800, text(.8f), spacing = .06f)
            }
            key(app.play.pick) {
                SlidingList(
                    choices.size, at, minOf(choices.size, 7), 50, gap = 4, lead = 3, cursor = true,
                    onTap = { i -> app.touch(at == i, press = true) { app.aimPick(i) } }, onDrag = { app.aimPick(it) },
                ) { i, focused ->
                    Tint(focused) {
                        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Tx(choices[i].label, 17, if (choices[i].chosen) 800 else 600, modifier = Modifier.weight(1f))
                            if (choices[i].chosen) Ic(Icons.CheckCircle, 20)
                        }
                    }
                }
            }
            Tx(tr("OK  Choose      Back  Close"), 14, color = text(.8f), modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 4.dp))
        }
    }
}

/** The last button of the playback bar: the things set or looked at once in a while, in a small panel that leaves the picture in view. */
@Composable
private fun MorePanel(app: AppState) {
    val rows = app.moreRows()
    val at = app.play.more.coerceIn(0, rows.size - 1)
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.BottomEnd) {
        Column(Modifier.width(540.dp).tap { }.panel(26).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEachIndexed { i, row ->
                val focused = i == at
                Tint(focused) {
                    Row(
                        Modifier.fillMaxWidth().height(54.dp).tap { app.touch(focused, press = !row.adjust) { app.aimMore(i) } }.glow(focused, 14).round(14, fill(focused)).padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ic(row.icon, 22)
                        Tx(row.label, 17, 700, modifier = Modifier.weight(1f))
                        if (row.adjust) {
                            // Under a finger, the two arrows are buttons.
                            Box(Modifier.size(40.dp).tap { app.aimMore(i); app.key(Key.Left) }, contentAlignment = Alignment.Center) { Ic(Icons.ChevronLeft, 20) }
                            Tx(row.value, 16, 800, modifier = Modifier.width(132.dp), align = TextAlign.Center)
                            Box(Modifier.size(40.dp).tap { app.aimMore(i); app.key(Key.Right) }, contentAlignment = Alignment.Center) { Ic(Icons.ChevronRight, 20) }
                        } else if (row.value.isNotEmpty()) Tx(row.value, 16, 800) else Ic(Icons.ChevronRight, 20)
                    }
                }
            }
            Tx(rows[at].hint, 14, color = text(.8f), maxLines = 2, lineHeight = 1.35f, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 4.dp))
        }
    }
}

/**
 * What is playing and how, for telling one stream from another and a TV's trouble from a provider's.
 * It stays up while channels are changed, so it is a plain dark pane: glass would have to keep reading the picture back.
 */
@Composable
private fun InfoPanel(app: AppState) {
    var info by remember { mutableStateOf(app.player.info()) }
    LaunchedEffect(Unit) { while (true) { info = app.player.info(); delay(1000) } }
    val i = info ?: return
    val screen = app.screenRate()
    val lines = listOfNotNull(
        tr("Picture") to listOfNotNull(i.picture, i.frameRate.takeIf { it > 0f }?.let { tr("%s a second", hz(it)) }, i.hdr).joinToString(" · ").ifEmpty { trc("picture", "None") },
        i.pictureDecoder?.let { tr("Picture decoder") to "$it · " + tr(if (i.softwarePicture) "software" else "the TV's chip") },
        tr("Sound") to listOfNotNull(i.sound, i.soundLanguage).joinToString(" · ").ifEmpty { trc("sound", "None") },
        (i.soundDecoder ?: tr("the TV itself (passed through)").takeIf { i.passedThrough })?.let { tr("Sound decoder") to it },
        tr("Stream") to listOfNotNull(i.container, i.megabits.takeIf { it > 0f }?.let { tr("%s Mbit/s arriving", "%.1f".format(Lang.locale, it)) }).joinToString(" · ").ifEmpty { "—" },
        tr("Buffer") to tr("%s s in hand", "%.1f".format(Lang.locale, i.bufferMs / 1000f)) + if (i.catchingUp) " · " + tr("catching up with live") else "",
        tr("Dropped frames") to i.dropped.toString(),
        (tr("Screen") to "${hz(screen)} Hz" + if (i.frameRate > 0f) " · " + tr(if (showsEvenly(screen, i.frameRate)) "in step with the video" else "not in step with the video") else "").takeIf { screen > 0f },
        (tr("Sound delay") to app.soundDelayLabel()).takeIf { app.soundDelay != 0 },
    )
    // Below the strip of the other scores while that is up.
    Box(Modifier.fillMaxSize().padding(start = 32.dp, top = if (app.play.scores) 274.dp else 76.dp), contentAlignment = Alignment.TopStart) {
        Column(Modifier.width(560.dp).panel(18, Color(0xD90B0E14), white(.16f)).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            lines.forEach { (label, value) ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Tx(label.uppercase(), 13, 800, text(.7f), Modifier.width(150.dp).padding(top = 2.dp), spacing = .05f)
                    Tx(value, 15, 600, modifier = Modifier.weight(1f), maxLines = 2, lineHeight = 1.3f)
                }
            }
        }
    }
}

/**
 * The day's other matches over the top of the picture, those being played first: eight to a page, in two
 * columns. Three columns held more, but on a TV they cut every long club name short.
 */
@Composable
private fun ScoresStrip(app: AppState) {
    val all = app.otherScores()
    val pages = (all.size + SCORES_PER_PAGE - 1) / SCORES_PER_PAGE
    val page = app.play.scoresPage.coerceIn(0, maxOf(0, pages - 1))
    val shown = all.drop(page * SCORES_PER_PAGE).take(SCORES_PER_PAGE)
    Box(Modifier.fillMaxSize().padding(start = 32.dp, top = 24.dp, end = 32.dp), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxWidth().tap { app.closeScores() }.panel(22).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Tx(tr("OTHER MATCHES") + if (pages > 1) "  ·  " + tr("%d OF %d", page + 1, pages) else "", 13, 800, text(.8f), Modifier.weight(1f), spacing = .06f)
                Tx(tr(if (pages > 1) "◀ ▶  More      ▼  Close" else "▼  Close"), 14, color = text(.75f))
            }
            shown.chunked(2).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    line.forEach { f -> ScoreChip(app, f, Modifier.weight(1f)) }
                    repeat(2 - line.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ScoreChip(app: AppState, f: com.perso.tuner.data.Fixture, modifier: Modifier) {
    val clock = app.football.clock(f)
    Row(modifier.height(40.dp).round(12, white(.08f)).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
        Tx(f.home.label, 16, 700, modifier = Modifier.weight(1f), align = TextAlign.End)
        Crest(f.home, 24)
        Tx(if (f.started && f.homeGoals != null) "${f.homeGoals} – ${f.awayGoals ?: 0}" else "–", 17, 800, modifier = Modifier.width(50.dp), align = TextAlign.Center)
        Crest(f.away, 24)
        Tx(f.away.label, 16, 700, modifier = Modifier.weight(1f))
        Box(Modifier.width(62.dp), contentAlignment = Alignment.CenterEnd) {
            if (f.live) LiveBadge(clock) else Tx(if (f.started || clock.isNotEmpty()) clock else formatTime(f.kickoff), 14, 800, text(.8f))
        }
    }
}

@Composable
private fun LiveOsd(app: AppState, c: Channel, status: PlayStatus) {
    app.play.shift?.let { ArchiveOsd(app, c, it, status); return }
    val progs = app.epg.cache[c.key]
    val now = progs?.at(app.now)
    val next = now?.let { progs.after(it) }
    val quality = app.player.videoHeight.let { h -> if (h >= 2000) "4K" else if (h >= 1000) "FHD" else if (h >= 700) "HD" else if (h > 0) "SD" else null }
    val match = app.watchedFixture()
    val again = match != null && match.id == app.rerun()?.id
    OsdCard(
        app = app,
        leading = { Tint(true) { Logo(c.logo, c.name, 60, 14, focused = true, textSize = 18) } },
        line = listOfNotNull(
            c.num.toString(), c.name,
            if (status == PlayStatus.Loading) tr("Connecting…") else quality,
            app.player.audioLabel.takeIf { status == PlayStatus.Playing },
        ).joinToString(" · "),
        title = now?.title ?: c.name,
        nextLabel = next?.let { tr("NEXT · %s", formatTime(it.start)) },
        nextTitle = next?.title,
        start = now?.let { formatTime(it.start) },
        end = now?.let { formatTime(it.end) },
        fraction = now?.let { (app.now - it.start).toFloat() / (it.end - it.start) },
        noProgress = tr(if (progs == null) "Loading the guide…" else "No guide data for this channel"),
        badge = tr("LIVE"), badgeColor = T.Live,
        hint = "",
        // The match on this channel: score, clock and the figures people look for first, without leaving the picture.
        // A match shown again: the two sides only, its score is for the panel.
        extra = match?.let { if (again) { { RerunStrip(it) } } else { { MatchStrip(app, it) } } },
    )
}

/**
 * A past programme played from the provider's archive (catch-up): where it has got to in the programme, and how far
 * behind live that is. ◀◀ ▶▶ move a minute, "Live" goes back to the channel as it is now.
 */
@Composable
private fun ArchiveOsd(app: AppState, c: Channel, shift: Shift, status: PlayStatus) {
    val at = shift.from + app.player.position
    val behind = (System.currentTimeMillis() - at).coerceAtLeast(0)
    // The programme on at the moment playing, as the guide has it: the stream runs on past the one asked for.
    val shown = app.epg.cache[c.key]?.at(at)?.let { Shift(shift.from, it.start, it.end, it.title) } ?: shift
    OsdCard(
        app = app,
        leading = { Tint(true) { Logo(c.logo, c.name, 60, 14, focused = true, textSize = 18) } },
        line = listOfNotNull(
            c.num.toString(), c.name,
            if (status == PlayStatus.Loading) tr("Connecting…") else tr("%s behind live", minutesLabel(behind)),
        ).joinToString(" · "),
        title = shown.title,
        nextLabel = null,
        nextTitle = null,
        start = formatTime(shown.start),
        end = formatTime(shown.end),
        fraction = ((at - shown.start).toFloat() / (shown.end - shown.start).coerceAtLeast(1)).coerceIn(0f, 1f),
        noProgress = "",
        badge = tr("REPLAY"), badgeColor = white(.22f),
        hint = "",
    )
}

@Composable
private fun VodOsd(app: AppState, v: VodPlay, status: PlayStatus) {
    val position = app.player.position
    val duration = app.player.duration
    OsdCard(
        app = app,
        leading = {
            Cover(v.poster, hueOf(v.title), Modifier.fillMaxSize())
        },
        line = if (status == PlayStatus.Loading) "${v.sub} · ${tr("Loading…")}" else v.sub,
        title = v.title,
        nextLabel = if (v.next.isNotEmpty()) tr("NEXT") else null,
        nextTitle = v.next.ifEmpty { null },
        start = clock(position),
        end = if (duration > 0) clock(duration) else "--:--",
        fraction = if (duration > 0) position.toFloat() / duration else 0f,
        noProgress = "",
        badge = if (v.kind == "movie") tr("MOVIE") else tr("SERIES"), badgeColor = white(.22f),
        hint = tr(if (app.play.bar) "◀▶ Skip · ▼ Buttons" else "▲ Skip through · ▼ Hide"),
        barFocused = app.play.bar,
        onSeek = { app.player.seekToFraction(it); app.showOsd() },
    )
}

/** The bottom card shared by live TV and on-demand playback. */
@Composable
private fun OsdCard(
    app: AppState,
    leading: @Composable () -> Unit,
    line: String,
    title: String,
    nextLabel: String?,
    nextTitle: String?,
    start: String?,
    end: String?,
    fraction: Float?,
    noProgress: String,
    badge: String,
    badgeColor: Color,
    hint: String,
    barFocused: Boolean = false,
    onSeek: ((Float) -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
) {
    val p = app.play
    // While a finger is on the progress bar, the knob follows it; the film jumps when the finger lifts.
    var held by remember { mutableStateOf<Float?>(null) }
    if (app.showClock) {
        Box(Modifier.fillMaxSize().padding(top = 28.dp, end = 32.dp), contentAlignment = Alignment.TopEnd) {
            Box(Modifier.panel(999).padding(horizontal = 20.dp, vertical = 8.dp)) { Tx(formatTime(app.now), 20, 800) }
        }
    }
    // Nothing boxes the picture in: a shade rising from the bottom edge keeps the text readable, and the
    // title, the progress line and a row of round glass buttons float on it.
    Box(Modifier.fillMaxSize().bleed().drawBehind { drawRect(Brush.verticalGradient(0f to Color.Transparent, .5f to Color.Black.copy(alpha = .66f), 1f to Color.Black.copy(alpha = .93f), startY = size.height * .38f)) })
    Box(Modifier.fillMaxSize().padding(start = 44.dp, end = 44.dp, bottom = 30.dp), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().tap { app.showOsd() }, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Color.White), contentAlignment = Alignment.Center) { leading() }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Tx(line, 16, 600, text(.85f))
                    Tx(title, 34, 800, lineHeight = 1.1f, spacing = -.02f)
                }
                if (nextLabel != null && nextTitle != null) {
                    Column(Modifier.widthIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.End) {
                        Tx(nextLabel, 14, 800, text(.8f), spacing = .05f)
                        Tx(nextTitle, 18, 700)
                    }
                }
            }
            if (extra != null) Box(Modifier.fillMaxWidth().panel(18)) { extra() }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (fraction != null && start != null && end != null) {
                    val f = (held ?: fraction).coerceIn(0f, 1f)
                    Tx(start, 15, 600, text(.9f))
                    // A thin line; the knob is only there where the line can be dragged (a film), and grows when the bar has the focus.
                    Box(
                        Modifier.weight(1f).height(if (onSeek != null) 28.dp else 14.dp)
                            // One handler for a tap and for a drag: the knob goes where the finger is, the film follows when it lifts.
                            .then(if (onSeek == null) Modifier else Modifier.pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    var at = (down.position.x / size.width).coerceIn(0f, 1f)
                                    held = at
                                    while (true) {
                                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        change.consume()
                                        at = (change.position.x / size.width).coerceIn(0f, 1f)
                                        held = at
                                        app.showOsd()
                                    }
                                    onSeek(at)
                                    held = null
                                }
                            })
                            .drawBehind {
                            val y = size.height / 2
                            val h = (if (barFocused) 6 else 4).dp.toPx()
                            val x = (size.width * f).coerceIn(h / 2, size.width - h / 2)
                            drawLine(white(if (barFocused) .42f else .26f), Offset(h / 2, y), Offset(size.width - h / 2, y), h, StrokeCap.Round)
                            drawLine(Color.White, Offset(h / 2, y), Offset(x, y), h, StrokeCap.Round)
                            if (onSeek != null) {
                                if (barFocused) drawCircle(white(.35f), 18.dp.toPx(), Offset(x, y))
                                drawCircle(Color.White, (if (barFocused) 11 else 7).dp.toPx(), Offset(x, y))
                            }
                        }
                    )
                    Tx(end, 15, 600, text(.9f))
                } else {
                    Tx(noProgress, 16, color = text(.9f), modifier = Modifier.weight(1f))
                }
                LiveBadge(badge, badgeColor)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val buttons = app.osdButtons()
                buttons.forEachIndexed { i, b ->
                    val focused = i == p.btn && !barFocused
                    Tint(focused, solid = true) {
                        Box(
                            Modifier.size(60.dp).tap { app.setOsdBar(false); app.setOsdButton(i); app.key(Key.Ok) }.glow(focused, 999).panel(999).solidFocusFill(focused),
                            contentAlignment = Alignment.Center,
                        ) { Ic(b.icon, 28) }
                    }
                }
                // The buttons are icons alone; what the one in focus is, or stands at (the subtitles, the sound track), is said here.
                val said = buttons.getOrNull(p.btn)?.label?.takeIf { it.isNotEmpty() && !barFocused }
                Tx(said ?: hint, if (said != null) 17 else 15, if (said != null) 700 else 400, text(if (said != null) .95f else .8f), Modifier.weight(1f), align = TextAlign.End)
            }
        }
    }
}

@Composable
private fun Switcher(app: AppState) {
    val p = app.play
    val list = if (p.swRecent) app.recentChannels() else app.channelsIn(p.swFolder)
    val top = windowTop(p.swI, list.size, SWITCHER_ROWS)
    val shown = list.subList(top, minOf(list.size, top + SWITCHER_ROWS))
    LaunchedEffect(p.swFolder, p.swRecent, top, app.repo.library) {
        delay(250)
        app.epg.request(shown, list)
    }
    Column(Modifier.padding(16.dp).width(440.dp).fillMaxHeight().tap { }.panel(26)) {
        Row(Modifier.fillMaxWidth().height(76.dp).padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).tap { app.key(Key.Left) }, contentAlignment = Alignment.CenterStart) { Ic(Icons.ChevronLeft, 22, text(.8f)) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Tx(if (p.swRecent) tr("Recent") else app.folderName(p.swFolder), 20, 800)
                Tx(
                    if (p.swRecent) tr("The channels you watched last")
                    else (if (p.swFolder is FolderRef.User) tr("My folder") + " · " else "") + plural(list.size, "%d channel", "%d channels"), 15, color = text(.8f),
                )
            }
            Box(Modifier.size(52.dp).tap { app.key(Key.Right) }, contentAlignment = Alignment.CenterEnd) { Ic(Icons.ChevronRight, 22, text(.8f)) }
        }
        Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (list.isNotEmpty()) key(p.swFolder, p.swRecent) { SlidingList(
                list.size, p.swI, SWITCHER_ROWS, 78, cursor = true,
                onTap = { i -> app.touch(p.swI == i, press = true) { app.play = p.copy(swI = i) } },
                onDrag = { i -> app.play = p.copy(swI = i) },
            ) { i, focused ->
                val x = list[i]
                val now = app.epg.cache[x.key]?.at(app.now)
                Tint(focused) {
                    Row(
                        Modifier.fillMaxWidth().height(78.dp).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Tx(x.num.toString(), 16, color = LocalFg.current.copy(alpha = .8f), modifier = Modifier.width(40.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Tx(x.name + if (x.key == p.ch) "  ·  " + tr("watching") else "", 17, 800)
                            Tx(now?.title ?: tr("No guide data"), 16, color = LocalSub.current)
                            if (now != null) {
                                Bar((app.now - now.start).toFloat() / (now.end - now.start), 4, LocalFg.current.copy(alpha = .2f), LocalFg.current, modifier = Modifier.fillMaxWidth())
                            }
                        }
                        if (now != null) Tx(minutesLabel(now.end - app.now), 15, color = LocalFg.current.copy(alpha = .85f))
                    }
                }
            } }
            if (list.isEmpty()) Tx(tr(if (p.swRecent) "Nothing yet. A channel comes here when you leave it for another one. Press ◀ ▶ for a folder." else "No channels in this folder. Press ◀ ▶ for another folder."), 17, color = text(.85f), maxLines = 4, lineHeight = 1.45f, modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp))
        }
    }
    Box(Modifier.fillMaxSize().padding(end = 32.dp, bottom = 28.dp), contentAlignment = Alignment.BottomEnd) {
        Row(Modifier.panel(999).padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Tx(tr("OK  Switch"), 16)
            Tx(tr("◀ ▶  Folder"), 16)
            Tx(tr("Back  Close"), 16)
            if (p.swRecent) Tx(tr("◀ on the picture opens this list"), 16, color = text(.75f))
        }
    }
}

@Composable
private fun ErrorCard(app: AppState, name: String?, detail: String?, unplayable: String?, live: Boolean) {
    val p = app.play
    Box(Modifier.fillMaxSize().background(Color(0xFF06080C)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(560.dp).panel(28, T.Surface, white(.16f)).padding(30.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Ic(Icons.WifiOff, 34, T.Warn)
                Column(Modifier.weight(1f)) {
                    Tx(if (unplayable != null) tr("This TV can't show %s", name ?: tr("this")) else tr("%s isn't responding", name ?: tr("This")), 24, 800, maxLines = 2, lineHeight = 1.2f)
                    Tx(
                        when {
                            // The stream arrives; it is the device that has nothing to decode its picture with.
                            unplayable != null && live -> tr("Its picture is %s, and this TV has no decoder for that. Try another version of the channel (HD, FHD).", unplayable)
                            unplayable != null -> tr("Its picture is %s, and this TV has no decoder for that.", unplayable)
                            detail != null -> tr("The stream can't be opened. Tuner keeps trying.")
                            else -> tr("The provider isn't sending video. Tuner keeps trying.")
                        }, 16, color = text(.85f), maxLines = 3, lineHeight = 1.3f,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                app.errorRows().forEachIndexed { i, row ->
                    val focused = i == p.ei
                    Tint(focused) {
                        Row(
                            Modifier.fillMaxWidth().tap { app.setErrorIndex(i); app.key(Key.Ok) }.glow(focused, 14).round(14, fill(focused)).padding(horizontal = 16.dp, vertical = 13.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Ic(row.icon, 22)
                            Tx(row.label, 17, 700, modifier = Modifier.weight(1f))
                            if (row.hint.isNotEmpty()) Tx(row.hint, 15, color = LocalFg.current.copy(alpha = .85f))
                        }
                    }
                }
            }
            if (detail != null && unplayable == null) Tx(detail, 15, color = text(.8f), maxLines = 2)
        }
    }
}
