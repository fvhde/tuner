package com.perso.tuner.ui

import com.perso.tuner.player.PlayStatus
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.perso.tuner.data.Channel
import com.perso.tuner.data.FolderRef
import com.perso.tuner.data.after
import com.perso.tuner.data.at
import kotlinx.coroutines.delay

// ------------------------------------------------------------------ Home

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(app: AppState) {
    val h = app.home
    val last = app.channel(app.lastCh)
    LaunchedEffect(last?.key) { if (last != null) app.epg.request(listOf(last)) }
    // With nothing playing, Home has a picture of its own where the live one would be.
    val art = app.homeArt()
    art?.poster?.let { poster ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            AsyncImage(
                poster, null,
                // It melts into the background on its left and towards the rows below: a mask, so no edge shows.
                Modifier.fillMaxHeight().fillMaxWidth(.6f).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                    drawContent()
                    drawRect(Brush.horizontalGradient(0f to Color.Transparent, .6f to Color.Black), blendMode = BlendMode.DstIn)
                    drawRect(Brush.verticalGradient(.5f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
                },
                contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, alpha = .75f,
            )
        }
    }
    Box(Modifier.fillMaxSize().bleed().background(Brush.horizontalGradient(0f to T.Base.copy(alpha = .8f), .65f to T.Base.copy(alpha = .1f), 1f to T.Base.copy(alpha = .1f))))
    TopNav(app, if (h.z == "nav") h.nav else -1)
    art?.match?.let { f ->
        Box(Modifier.fillMaxSize().padding(top = 128.dp, end = 76.dp), contentAlignment = Alignment.TopEnd) {
            Column(
                Modifier.width(480.dp).tap { app.touch(h.z == "hero" && h.i == 2, press = true) { app.home = h.copy(z = "hero", i = 2) } },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Tx(f.league.uppercase(), 15, 800, text(.85f), spacing = .08f)
                Row(horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.CenterVertically) {
                    Crest(f.home, 128)
                    // No score here: Home must not give a result away.
                    Tx(app.matchWhen(f).substringAfterLast(' '), 46, 800, spacing = -.02f)
                    Crest(f.away, 128)
                }
                Tx("${f.home.name} – ${f.away.name}", 24, 800)
                Tx(app.matchWhen(f).let { if (it == "Live") "Being played now" else if (' ' in it) it.substringBeforeLast(' ') else "Today" }, 16, color = text(.85f))
            }
        }
    }

    Column(Modifier.padding(start = 32.dp, top = 110.dp).width(640.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val prog = last?.let { app.epg.cache[it.key]?.at(app.now) }
        if (last != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveBadge()
                Tx("Last watched · ${last.num} ${last.name}", 16, 600, text(.9f))
            }
            Tx(prog?.title ?: last.name, 44, 800, maxLines = 2, lineHeight = 1.08f, spacing = -.03f)
            if (prog != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tx("${formatTime(prog.start)} – ${formatTime(prog.end)}", 16, color = text(.9f))
                    Bar((app.now - prog.start).toFloat() / (prog.end - prog.start), 5, white(.25f), modifier = Modifier.width(180.dp))
                    Tx("${minutesLabel(prog.end - app.now)} left", 16, color = text(.9f))
                }
            }
        } else {
            Tx("Pick something to watch", 44, 800, lineHeight = 1.08f, spacing = -.03f)
            Tx("Your channels are ready. Browse them by folder, or open the guide.", 18, color = text(.9f), maxLines = 2)
        }
        // The match's button may run past the column the titles are held to.
        Row(Modifier.padding(top = 6.dp).wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            fun hero(i: Int): () -> Unit = { app.touch(h.z == "hero" && h.i == i, press = true) { app.home = h.copy(z = "hero", i = i) } }
            PillButton(if (last != null) "Watch live" else "Browse channels", h.z == "hero" && h.i == 0, if (last != null) Icons.Play else Icons.Tv, onTap = hero(0))
            PillButton("Open guide", h.z == "hero" && h.i == 1, Icons.Grid, onTap = hero(1))
            // A followed club's match: the one being played, else its next.
            app.homeMatch()?.let { f -> PillButton("${f.home.name} – ${f.away.name} · ${app.matchWhen(f)}", h.z == "hero" && h.i == 2, Icons.Football, onTap = hero(2)) }
        }
    }

    Column(Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom)) {
        val cont = app.homeContinue()
        if (cont.isNotEmpty()) {
            Tx("Continue watching", 19, 800)
            Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val accent = LocalAccent.current
                cont.forEachIndexed { i, p ->
                    val focused = h.z == "cont" && h.i == i
                    Tint(focused) {
                        Column(Modifier.tap { app.touch(focused, press = true) { app.home = h.copy(z = "cont", i = i) } }.scale(1f + .03f * focusFraction(focused)).glow(focused, 16).width(280.dp).panel(16).focusFill(focused)) {
                            Box(Modifier.fillMaxWidth().height(100.dp).thumb(hueOf(p.title))) {
                                if (!p.poster.isNullOrBlank()) AsyncImage(p.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                                Box(Modifier.padding(8.dp).round(999, T.Base.copy(alpha = .65f)).padding(horizontal = 10.dp, vertical = 2.dp)) {
                                    Tx(if (p.kind == "movie") "MOVIE" else "SERIES", 14, 800, Color.White)
                                }
                                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(p.fraction).height(4.dp).drawBehind { drawRect(accent.value) })
                            }
                            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Tx(p.title, 17, 800)
                                val left = "${minutesLabel(p.duration - p.position)} left"
                                Tx(if (p.kind == "movie") "Movie · $left" else "${p.subtitle.substringBeforeLast(" · ")} · $left", 15, color = LocalSub.current)
                            }
                        }
                    }
                }
            }
        }
        Tx("My folders", 19, 800)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            app.homeFolders().forEachIndexed { i, f ->
                val focused = h.z == "folders" && h.i == i
                Tint(focused) {
                    Row(
                        Modifier.tap { app.touch(focused, press = true) { app.home = h.copy(z = "folders", i = i) } }.glow(focused, 16).panel(16).focusFill(focused).padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ic(if (f.ref == FolderRef.All) Icons.Folder else Icons.Star, 18)
                        Tx(f.name, 17, 700)
                        Tx(f.count.toString(), 15, 600, LocalSub.current)
                    }
                }
            }
        }
        if (app.userFolderCount == 0) Tx("Hold OK on any channel to save it to a folder of your own.", 15, color = text(.8f))
    }
}

// ------------------------------------------------------------------ Channels

@Composable
fun ChannelsScreen(app: AppState) {
    val c = app.ch
    val folders = app.folders
    val tree = c.tree.coerceIn(0, maxOf(0, folders.size - 1))
    val folder = folders.getOrNull(tree)
    val list = folder?.let { app.channelsIn(it.ref) }.orEmpty()
    val top = windowTop(c.i, list.size, CHANNEL_ROWS)
    val shown = list.subList(top, minOf(list.size, top + CHANNEL_ROWS))
    LaunchedEffect(folder?.ref, top, app.repo.library) {
        delay(200) // let fast scrolling settle before reading the guide
        app.epg.request(shown, list)
    }

    Row(Modifier.fillMaxHeight().padding(start = 20.dp, top = 20.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FolderTree(
            app, tree, c.z == "tree", TREE_ROWS, Modifier.width(280.dp).fillMaxHeight().panel().padding(10.dp),
            onTap = { i -> app.touch(c.z == "tree" && tree == i) { app.ch = c.copy(z = "tree", tree = i, i = 0) } },
            onDrag = { i -> app.ch = c.copy(z = "tree", tree = i, i = 0) },
        )
        Column(Modifier.width(450.dp).fillMaxHeight().panel().padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
                Tx(folder?.name ?: "", 19, 800, modifier = Modifier.weight(1f))
                Tx("${list.size} channel${if (list.size == 1) "" else "s"}", 15, color = text(.8f), modifier = Modifier.padding(start = 8.dp))
            }
            // A different folder is a different list: start it in place instead of gliding across from the old one.
            // The rows (logos, guide lines) are only built once the folder focus rests on a folder, and fade in.
            val rested = settled(folder?.ref) == folder?.ref
            val reveal by animateFloatAsState(if (rested) 1f else 0f, tween(if (rested) 160 else 0), label = "rows")
            Box(Modifier.fillMaxWidth().height((CHANNEL_ROWS * 72 - 2).dp).graphicsLayer { alpha = reveal }) {
                if (rested) key(folder?.ref) {
                    SlidingList(
                        list.size, c.i, CHANNEL_ROWS, 70, cursor = c.z == "list",
                        onTap = { i -> app.touch(c.z == "list" && c.i == i) { app.ch = c.copy(z = "list", i = i) } },
                        onDrag = { i -> app.ch = c.copy(z = "list", i = i) },
                    ) { i, focused ->
                        ChannelRow(app, list[i], focused, current = i == c.i && c.z != "list")
                    }
                }
                if (list.isEmpty()) {
                    Tx(
                        if (folder?.ref is FolderRef.User) "No channels in this folder yet. Hold OK on a channel, or open it and choose Save, to add it."
                        else "No channels in this folder.",
                        17, color = text(.85f), maxLines = 4, lineHeight = 1.5f, modifier = Modifier.padding(horizontal = 14.dp, vertical = 24.dp),
                    )
                }
            }
        }
    }

    val focusedChannel = list.getOrNull(c.i)
    if (focusedChannel != null) {
        Box(Modifier.fillMaxSize().padding(start = 774.dp, end = 20.dp, bottom = 20.dp), contentAlignment = Alignment.BottomStart) {
            NowNextCard(app, focusedChannel)
        }
    }
}

@Composable
private fun ChannelRow(app: AppState, x: Channel, focused: Boolean, current: Boolean) {
    val now = app.epg.cache[x.key]?.at(app.now)
    Tint(focused) {
        Row(
            Modifier.fillMaxWidth().height(70.dp).round(14, if (current) white(.08f) else Color.Transparent).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Logo(x.logo, x.name, 40, 10, focused)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Tx(x.name, 17, 800)
                Tx(if (now != null) "${x.num} · ${now.title}" else x.num.toString(), 16, color = LocalSub.current)
            }
            if (app.isFavourite(x)) Ic(Icons.Star, 16)
        }
    }
}

@Composable
private fun NowNextCard(app: AppState, c: Channel) {
    val progs = app.epg.cache[c.key]
    val now = progs?.at(app.now)
    val next = now?.let { progs.after(it) } ?: progs?.firstOrNull { it.start > app.now }
    Column(Modifier.fillMaxWidth().panel().padding(horizontal = 22.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (now != null) {
            Tx("NOW · ${formatTime(now.start)} – ${formatTime(now.end)}", 15, 800, text(.85f), spacing = .05f)
            Tx(now.title, 24, 800, maxLines = 2, lineHeight = 1.15f)
            Bar((app.now - now.start).toFloat() / (now.end - now.start), 5, white(.2f), modifier = Modifier.fillMaxWidth())
        } else {
            Tx("${c.num} · ${app.repo.library.categoryByKey[c.categoryKey]?.name ?: ""}", 15, 800, text(.85f), spacing = .05f)
            Tx(c.name, 24, 800, maxLines = 2, lineHeight = 1.15f)
            Tx(if (progs == null) "Loading the guide…" else "No guide data for this channel", 16, color = text(.85f))
        }
        if (next != null) {
            Divider()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tx("Next ${formatTime(next.start)}", 16, color = text(.85f))
                Tx(next.title, 16, 700, modifier = Modifier.weight(1f), align = TextAlign.End)
            }
        }
    }
}

// ------------------------------------------------------------------ Guide

// The mock gives the channel column 200, which cuts real names off before the part that tells
// them apart ("CANAL+ FOOT HD" / "… FHD"), so it gets 250 and the grid the rest of the 884 panel.
private const val CHANNEL_COLUMN = 250
private const val GRID_WIDTH = 884 - CHANNEL_COLUMN

@Composable
fun GuideScreen(app: AppState) {
    val g = app.guide
    val rows = app.channelsIn(g.folder)
    val top = windowTop(g.r, rows.size, GUIDE_ROWS, lead = 4)
    val shown = rows.subList(top, minOf(rows.size, top + GUIDE_ROWS))
    LaunchedEffect(g.folder, top, app.repo.library) {
        delay(250)
        app.epg.request(rows.subList(top, minOf(rows.size, top + GUIDE_ROWS + 3)), rows, deep = true)
    }
    // The mock's grid is 634 wide; on a wider screen it takes what its panel has.
    var grid by remember { mutableIntStateOf(GRID_WIDTH) }
    val density = LocalDensity.current.density
    val focused = rows.getOrNull(g.r)
    val cellsOfFocused = focused?.let { app.guideCells(it, g.win) }
    val cell = cellsOfFocused?.let { it[app.focusedCell(it, g.t, g.win)] }

    Row(Modifier.fillMaxSize().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight().onSizeChanged { grid = maxOf(GRID_WIDTH, (it.width / density).toInt() - CHANNEL_COLUMN) }.panel()) {
            Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Tx((if (g.win <= app.guideBase() + 12 * 60 * MINUTE) "Today, " else "") + formatDay(g.win), 18, 800)
                Row(Modifier.tap { app.openGuideFolders() }.round(999, white(.12f)).padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(Icons.CaretLeft, 18)
                    Ic(Icons.FolderOpen, 18)
                    Tx(app.folderName(g.folder), 16, 700)
                }
                Tx(
                    app.epg.problem ?: if (app.epg.busy > 0) "Loading guide for ${app.folderName(g.folder)}…" else "${rows.size} channel${if (rows.size == 1) "" else "s"}",
                    15, color = text(.8f), modifier = Modifier.weight(1f),
                )
                Tx(formatTime(app.now), 22, 800)
            }
            Divider(.1f)
            Row(Modifier.fillMaxWidth().height(38.dp)) {
                Spacer(Modifier.width(CHANNEL_COLUMN.dp))
                Box(Modifier.width(grid.dp).fillMaxHeight()) {
                    for (m in 0 until 150 step 30) {
                        Row(Modifier.offset(x = (grid * m / 150f).dp).fillMaxHeight()) {
                            Box(Modifier.width(1.dp).fillMaxHeight().background(white(.12f)))
                            Tx(formatTime(g.win + m * MINUTE), 16, 600, text(.85f), Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
                        }
                    }
                }
            }
            Divider(.1f)
            val rested = settled(g.folder) == g.folder
            val reveal by animateFloatAsState(if (rested) 1f else 0f, tween(if (rested) 160 else 0), label = "grid")
            Box(
                Modifier.fillMaxWidth().graphicsLayer { alpha = reveal }
                    // A finger sliding sideways moves through time, half an hour for each half hour's width.
                    .pointerInput(grid) {
                        var travelled = 0f
                        detectHorizontalDragGestures(onDragStart = { travelled = 0f }) { change, dx ->
                            change.consume()
                            travelled += dx
                            val unit = grid.dp.toPx() / 5
                            val steps = (travelled / unit).toInt()
                            if (steps != 0) { travelled -= steps * unit; app.shiftGuide(-steps) }
                        }
                    },
            ) {
                if (rested) key(g.folder) {
                    SlidingList(rows.size, g.r, GUIDE_ROWS, 55, gap = 1, lead = 4, onDrag = { i -> app.guide = g.copy(z = "grid", r = i) }) { i, _ ->
                        val isRow = i == g.r
                        // A tap lands on a programme (or on the channel's name): a second one watches the channel.
                        GuideRow(app, rows[i], g.win, if (isRow && g.z == "grid") g.t else null, isRow, grid) { start, focused ->
                            app.touch(focused) { app.guide = g.copy(z = "grid", r = i, t = start ?: g.t) }
                        }
                    }
                }
            }
        }

        Column(Modifier.width(340.dp).fillMaxHeight().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (focused != null && cell != null) {
                Box(Modifier.fillMaxWidth().height(172.dp).clip(RoundedCornerShape(14.dp)).art(hueOf(focused.name)), contentAlignment = Alignment.Center) {
                    Logo(focused.logo, focused.name, 84, 18, focused = false, textSize = 26)
                }
                Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val p = cell.prog
                    Tx("${focused.num} · ${focused.name}", 16, color = text(.85f))
                    Tx(if (cell.none) focused.name else p.title, 24, 800, maxLines = 3, lineHeight = 1.15f)
                    if (!cell.none) {
                        Tx("${formatTime(p.start)} – ${formatTime(p.end)}", 16, color = text(.85f))
                        Tx(
                            when {
                                p.start <= app.now && p.end > app.now -> "On now · ${minutesLabel(p.end - app.now)} left"
                                p.start > app.now -> "Starts in ${minutesLabel(p.start - app.now)}"
                                else -> "Earlier today"
                            }, 16, 700,
                        )
                        if (!p.desc.isNullOrBlank()) Tx(p.desc, 15, color = text(.8f), maxLines = 5, lineHeight = 1.45f, modifier = Modifier.padding(top = 4.dp))
                    } else {
                        Tx(p.title, 16, color = text(.85f))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().tap { if (g.z == "grid") app.key(Key.Ok) }.round(999, white(.12f)).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                KeyTag("OK")
                Tx("Watch channel", 17, 800)
            }
            Tx("◀ on the first programme opens folders", 15, color = text(.8f), modifier = Modifier.fillMaxWidth(), align = TextAlign.Center)
        }
    }

    if (rows.isEmpty()) {
        Tx("No channels in this folder. Press ◀ to pick another.", 18, color = text(.88f), modifier = Modifier.padding(start = 240.dp, top = 140.dp))
    }
    AnimatedVisibility(g.z == "folders", enter = slideInHorizontally(tween(220)) { -it / 2 } + fadeIn(tween(160)), exit = slideOutHorizontally(tween(180)) { -it / 2 } + fadeOut(tween(140))) {
        Column(
            // Glass over the live picture; with nothing playing behind, solid, or the guide's lines would show through it.
            Modifier.padding(20.dp).width(300.dp).fillMaxHeight().tap { }
                .then(if (app.player.status == PlayStatus.Idle) Modifier.solidPanel(22) else Modifier.panel(22, T.Surface, white(.18f))).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Tx("Guide folder", 19, 800, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp))
            FolderTree(app, g.fi, focused = true, rows = 13, onTap = { app.tapGuideFolder(it) }, onDrag = { app.aimGuideFolder(it) })
            Spacer(Modifier.weight(1f))
            Tx("Opens on your last folder. Hide unused provider folders in Settings › Folders.", 15, color = text(.8f), maxLines = 3, lineHeight = 1.4f, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}

/** One channel of the grid. [focusTime] is set on the row that holds the focus. */
@Composable
private fun GuideRow(app: AppState, x: Channel, win: Long, focusTime: Long?, isRow: Boolean, grid: Int, onTap: (start: Long?, focused: Boolean) -> Unit) {
    val cells = app.guideCells(x, win)
    val focusIndex = if (focusTime != null) app.focusedCell(cells, focusTime, win) else -1
    Column {
        Row(Modifier.fillMaxWidth().height(55.dp)) {
            Row(
                Modifier.width(CHANNEL_COLUMN.dp).fillMaxHeight().tap { onTap(null, focusTime != null) }.background(animateColorAsState(if (isRow) white(.12f) else Color.Transparent, tween(FOCUS_MS), label = "row").value).padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tx(x.num.toString(), 16, color = text(.75f), modifier = Modifier.width(40.dp))
                Tx(x.name, 17, 700, modifier = Modifier.weight(1f))
            }
            Box(Modifier.width(grid.dp).fillMaxHeight()) {
                cells.forEachIndexed { j, cell ->
                    val p = cell.prog
                    val a = maxOf(p.start, win)
                    val b = minOf(p.end, win + GUIDE_WINDOW)
                    val airing = !cell.none && p.start <= app.now && p.end > app.now
                    val f = j == focusIndex
                    Row(
                        Modifier.offset(x = (grid * (a - win).toFloat() / GUIDE_WINDOW).dp)
                            .width((grid * (b - a).toFloat() / GUIDE_WINDOW).dp).fillMaxHeight()
                            .tap { onTap(maxOf(p.start, win), f) }
                            .background(fill(f, if (airing) white(.15f) else white(.04f))),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(1.dp).fillMaxHeight().background(white(.1f)))
                        Tx(
                            p.title, 17, if (airing || f) 800 else 600,
                            onFill(f, if (cell.none) text(.6f) else T.Text),
                            Modifier.padding(horizontal = 12.dp),
                        )
                    }
                }
                val nowX = (app.now - win).toFloat() / GUIDE_WINDOW
                if (nowX in 0f..1f) Box(Modifier.offset(x = (grid * nowX).dp).width(2.dp).fillMaxHeight().background(Color.White))
            }
        }
    }
}
