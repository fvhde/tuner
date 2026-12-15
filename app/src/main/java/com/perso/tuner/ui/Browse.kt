package com.perso.tuner.ui

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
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
import com.perso.tuner.data.label
import com.perso.tuner.text.plural
import com.perso.tuner.text.tr
import com.perso.tuner.text.trc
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
                contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            )
        }
    }
    Box(
        Modifier.fillMaxSize().bleed().drawBehind {
            // Each wash is painted only where it isn't clear: as two full-screen rectangles, their clear halves
            // cost the graphics chip as much as the rest, on every frame.
            // Dark only where the titles are: the picture itself is shown at full strength.
            val dark = size.width * .6f
            drawRect(Brush.horizontalGradient(0f to T.Base.copy(alpha = .8f), 1f to Color.Transparent, endX = dark), size = Size(dark, size.height))
            // And under the rows at the bottom, whose headings stand on the picture itself: over a white studio set they vanished.
            val top = size.height * .42f
            drawRect(
                Brush.verticalGradient(0f to Color.Transparent, 1f to T.Base.copy(alpha = .82f), startY = top, endY = size.height),
                topLeft = Offset(0f, top), size = Size(size.width, size.height - top),
            )
        },
    )
    TopNav(app, if (h.z == "nav") h.nav else -1)
    art?.match?.let { f ->
        Box(Modifier.fillMaxSize().padding(top = 128.dp, end = 76.dp), contentAlignment = Alignment.TopEnd) {
            Column(
                Modifier.width(480.dp).tap { app.touch(h.z == "hero" && h.i == 2, press = true) { app.home = h.copy(z = "hero", i = 2) } },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Tx(tr(f.league).uppercase(), 15, 800, text(.85f), spacing = .08f)
                Row(horizontalArrangement = Arrangement.spacedBy(30.dp), verticalAlignment = Alignment.CenterVertically) {
                    Crest(f.home, 128)
                    // No score here: Home must not give a result away.
                    Tx(app.matchTime(f), 46, 800, spacing = -.02f)
                    Crest(f.away, 128)
                }
                Tx("${f.home.label} – ${f.away.label}", 24, 800)
                // The day, and the channel once one of the viewer's is known to show it.
                val day = app.matchDay(f)
                Tx(listOfNotNull(day, app.football.channels[f.id]?.firstOrNull()?.let { tr("on %s", it.name) }).joinToString(" · "), 16, color = text(.85f))
            }
        }
    }

    Column(Modifier.padding(start = 32.dp, top = 110.dp).width(640.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val prog = last?.let { app.epg.cache[it.key]?.at(app.now) }
        if (last != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveBadge()
                Tx(tr("Last watched · %s %s", last.num, last.name), 16, 600, text(.9f))
            }
            Tx(prog?.title ?: last.name, 44, 800, maxLines = 2, lineHeight = 1.08f, spacing = -.03f)
            if (prog != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tx("${formatTime(prog.start)} – ${formatTime(prog.end)}", 16, color = text(.9f))
                    Bar((app.now - prog.start).toFloat() / (prog.end - prog.start), 5, white(.25f), modifier = Modifier.width(180.dp))
                    Tx(tr("%s left", minutesLabel(prog.end - app.now)), 16, color = text(.9f))
                }
            }
        } else {
            Tx(tr("Pick something to watch"), 44, 800, lineHeight = 1.08f, spacing = -.03f)
            Tx(tr("Your channels are ready. Browse them by folder, or open the guide."), 18, color = text(.9f), maxLines = 2)
        }
        // The match's button may run past the column the titles are held to.
        Row(Modifier.padding(top = 6.dp).wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Made once: a tap reads where the focus is when it happens, so the buttons are the same from key to key and aren't rebuilt.
            val hero = remember(app) { List(3) { i -> { app.touch(app.home.let { it.z == "hero" && it.i == i }, press = true) { app.home = app.home.copy(z = "hero", i = i) } } } }
            PillButton(tr(if (last != null) "Watch live" else "Browse channels"), h.z == "hero" && h.i == 0, if (last != null) Icons.Play else Icons.Tv, onTap = hero[0])
            PillButton(tr("Open guide"), h.z == "hero" && h.i == 1, Icons.Grid, onTap = hero[1])
            // A followed club's match: the one being played, else its next.
            // (When the match is already shown large beside these buttons, its own button doesn't spell it out again: the long one ran over the crests.)
            app.homeMatch()?.let { f -> PillButton(if (art?.match != null) tr("Match") else "${f.home.label} – ${f.away.label} · ${app.matchWhen(f)}", h.z == "hero" && h.i == 2, Icons.Football, onTap = hero[2]) }
        }
    }

    Column(Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Bottom)) {
        val cont = app.homeContinue()
        if (cont.isNotEmpty()) {
            Tx(tr("Continue watching"), 19, 800)
            Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                cont.forEachIndexed { i, p -> ContinueCard(app, p, i, h.z == "cont" && h.i == i) }
            }
        }
        Tx(tr("My folders"), 19, 800)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            app.homeFolders().forEachIndexed { i, f -> HomeFolder(app, f, i, h.z == "folders" && h.i == i) }
        }
        if (app.userFolderCount == 0) Tx(tr("Hold OK on any channel to save it to a folder of your own."), 15, color = text(.8f))
    }
}

/**
 * A film or an episode to carry on with, on Home. A card of its own so that a key leaves it alone unless
 * its focus changes: its tap reads Home's focus when it happens, rather than holding it.
 */
@Composable
private fun ContinueCard(app: AppState, p: com.perso.tuner.data.Progress, i: Int, focused: Boolean) {
    val accent = LocalAccent.current
    Tint(focused) {
        Column(Modifier.tap { app.touch(focused, press = true) { app.home = app.home.copy(z = "cont", i = i) } }.scale(1f + .03f * focusFraction(focused)).glow(focused, 16).width(280.dp).panel(16).focusFill(focused)) {
            Cover(p.poster, hueOf(p.title), Modifier.fillMaxWidth().height(100.dp), Alignment.TopCenter) {
                Box(Modifier.padding(8.dp).round(999, T.Base.copy(alpha = .65f)).padding(horizontal = 10.dp, vertical = 2.dp)) {
                    Tx(if (p.kind == "movie") tr("MOVIE") else tr("SERIES"), 14, 800, Color.White)
                }
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(p.fraction).height(4.dp).drawBehind { drawRect(accent.value) })
            }
            Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // Titles saved before the tags some providers put first were recognised still carry them.
                Tx(com.perso.tuner.data.parseTitle(p.title).name, 17, 800)
                val left = minutesLabel(p.duration - p.position)
                Tx(if (p.kind == "movie") tr("Movie · %s left", left) else tr("%s · %s left", p.subtitle.substringBeforeLast(" · "), left), 15, color = LocalSub.current)
            }
        }
    }
}

/** One of the folders on Home; on its own for the same reason as [ContinueCard]. */
@Composable
private fun HomeFolder(app: AppState, f: FolderEntry, i: Int, focused: Boolean) {
    Tint(focused) {
        Row(
            Modifier.tap { app.touch(focused, press = true) { app.home = app.home.copy(z = "folders", i = i) } }.glow(focused, 16).panel(16).focusFill(focused).padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ic(if (f.ref == FolderRef.All) Icons.Folder else Icons.Star, 18)
            Tx(f.name, 17, 700)
            Tx(f.count.toString(), 15, 600, LocalSub.current)
        }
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
            app, tree, c.z == "tree" && app.dock == null, TREE_ROWS, Modifier.width(280.dp).fillMaxHeight().panel().padding(10.dp),
            onTap = { i -> app.touch(c.z == "tree" && tree == i) { app.ch = c.copy(z = "tree", tree = i, i = 0) } },
            onDrag = { i -> app.ch = c.copy(z = "tree", tree = i, i = 0) },
        )
        Column(Modifier.width(450.dp).fillMaxHeight().panel().padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
                Tx(folder?.name ?: "", 19, 800, modifier = Modifier.weight(1f))
                Tx(plural(list.size, "%d channel", "%d channels"), 15, color = text(.8f), modifier = Modifier.padding(start = 8.dp))
            }
            // A different folder is a different list: start it in place instead of gliding across from the old one.
            // The rows (logos, guide lines) are only built once the folder focus rests on a folder, and fade in.
            val rested = settled(folder?.ref) == folder?.ref
            val reveal by animateFloatAsState(if (rested) 1f else 0f, tween(if (rested) 160 else 0), label = "rows")
            Box(Modifier.fillMaxWidth().height((CHANNEL_ROWS * 72 - 2).dp).graphicsLayer { alpha = reveal }) {
                if (rested) key(folder?.ref) {
                    SlidingList(
                        list.size, c.i, CHANNEL_ROWS, 70, cursor = c.z == "list" && app.dock == null,
                        onTap = { i -> app.touch(c.z == "list" && c.i == i) { app.ch = c.copy(z = "list", i = i) } },
                        onDrag = { i -> app.ch = c.copy(z = "list", i = i) },
                    ) { i, focused ->
                        ChannelRow(app, list[i], focused, current = i == c.i && c.z != "list")
                    }
                }
                if (list.isEmpty()) {
                    Tx(
                        // The button is named as the player names it (see AppState.osdButtons).
                        if (folder?.ref is FolderRef.User) tr("No channels in this folder yet. Hold OK on a channel, or open it and choose %s, to add it.", trc("button", "Save"))
                        else tr("No channels in this folder."),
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
            Tx(tr("NOW · %s – %s", formatTime(now.start), formatTime(now.end)), 15, 800, text(.85f), spacing = .05f)
            Tx(now.title, 24, 800, maxLines = 2, lineHeight = 1.15f)
            Bar((app.now - now.start).toFloat() / (now.end - now.start), 5, white(.2f), modifier = Modifier.fillMaxWidth())
        } else {
            Tx("${c.num} · ${app.repo.library.categoryByKey[c.categoryKey]?.name ?: ""}", 15, 800, text(.85f), spacing = .05f)
            Tx(c.name, 24, 800, maxLines = 2, lineHeight = 1.15f)
            Tx(tr(if (progs == null) "Loading the guide…" else "No guide data for this channel"), 16, color = text(.85f))
        }
        if (next != null) {
            Divider()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tx(tr("Next %s", formatTime(next.start)), 16, color = text(.85f))
                Tx(next.title, 16, 700, modifier = Modifier.weight(1f), align = TextAlign.End)
            }
        }
    }
}

// ------------------------------------------------------------------ Guide

private const val CHANNEL_COLUMN = 240
private const val GRID_WIDTH = 1240 - CHANNEL_COLUMN
private const val GUIDE_ROW = 61

/** The small window at the guide's top-left corner, where the channel being watched keeps playing. */
const val GUIDE_PREVIEW_WIDTH = 267
const val GUIDE_PREVIEW_HEIGHT = 150

private val QUALITY = Regex("""\s+(4K|UHD|FHD|HD|SD|LOW|HEVC)\b\+?""", RegexOption.IGNORE_CASE)

/** "CANAL+ SPORT FHD" reads better in a guide as the name with a small "FHD" tag under it. */
private fun nameAndQuality(name: String): Pair<String, String?> {
    val found = QUALITY.findAll(name).lastOrNull() ?: return name to null
    val rest = name.removeRange(found.range).trim()
    return if (rest.length < 2) name to null else rest to found.groupValues[1].uppercase()
}

@Composable
fun GuideScreen(app: AppState) {
    val g = app.guide
    val rows = app.channelsIn(g.folder)
    val top = windowTop(g.r, rows.size, GUIDE_ROWS, lead = 3)
    LaunchedEffect(g.folder, top, app.repo.library) {
        delay(250)
        app.epg.request(rows.subList(top, minOf(rows.size, top + GUIDE_ROWS + 3)), rows, deep = true)
    }
    // Sent to tonight, or to the time of a programme found in Search: a channel's own guide may stop short
    // of it, and is then filled in from the provider's whole guide for the rows on screen.
    val sentAhead = g.sent.isNotEmpty() && g.win > app.guideBase()
    LaunchedEffect(sentAhead, g.folder, top, g.win, app.repo.library) {
        if (!sentAhead) return@LaunchedEffect
        delay(400)
        app.epg.cover(rows.subList(top, minOf(rows.size, top + GUIDE_ROWS + 3)), g.win + GUIDE_WINDOW)
    }
    val tonight = app.programmes.tonight()
    val away = app.programmes.away
    // The grid takes what its panel has: 1000 wide on a TV, more on a wider screen.
    var grid by remember { mutableIntStateOf(GRID_WIDTH) }
    val density = LocalDensity.current.density
    val focused = rows.getOrNull(g.r)
    val cellsOfFocused = focused?.let { app.guideCells(it, g.win) }
    val cell = cellsOfFocused?.let { it[app.focusedCell(it, g.t, g.win)] }
    val accent = LocalAccent.current

    // The channel being watched keeps playing in the window at the top-left (the picture itself is placed
    // there by VideoSurface, underneath: this only frames it); with nothing playing, the channel in focus.
    val onAir = if (app.player.status != PlayStatus.Idle) app.channel(app.play.ch) else null
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(Modifier.fillMaxWidth().height(GUIDE_PREVIEW_HEIGHT.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier.width(GUIDE_PREVIEW_WIDTH.dp).fillMaxHeight().tap { if (g.z == "grid") app.key(Key.Ok) }
                    .then(
                        if (onAir == null) Modifier.clip(RoundedCornerShape(16.dp)).art(hueOf(focused?.name ?: "guide"))
                        // A video surface has square corners: round them off by painting over them.
                        else Modifier.drawWithContent {
                            drawContent()
                            val r = CornerRadius(16.dp.toPx())
                            val bounds = Rect(Offset.Zero, size)
                            drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(bounds); addRoundRect(RoundRect(bounds, r)) }, T.Base)
                            drawRoundRect(Color.White.copy(alpha = .16f), cornerRadius = r, style = Stroke(1.dp.toPx()))
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                val shown = onAir ?: focused
                if (shown != null) {
                    if (onAir == null) Logo(shown.logo, shown.name, 70, 16, focused = false, textSize = 24)
                    Row(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth().background(T.Base.copy(alpha = .66f)).padding(horizontal = 14.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onAir != null) Ic(Icons.Play, 13)
                        Tx("${shown.num} · ${shown.name}", 15, 800, modifier = Modifier.weight(1f))
                    }
                }
            }
            Row(Modifier.weight(1f).fillMaxHeight().panel().padding(horizontal = 24.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (focused != null && cell != null) {
                        val p = cell.prog
                        Tx(if (cell.none) focused.name else p.title, 26, 800, spacing = -.01f)
                        if (cell.none) {
                            Tx(p.title, 16, color = text(.85f))
                        } else {
                            val status = when {
                                p.start <= app.now && p.end > app.now -> tr("On now · %s left", minutesLabel(p.end - app.now))
                                p.start > app.now -> tr("Starts in %s", minutesLabel(p.start - app.now))
                                else -> tr("Earlier today")
                            }
                            Tx("${formatTime(p.start)} – ${formatTime(p.end)}  ·  $status", 16, 600, text(.9f))
                            if (!p.desc.isNullOrBlank()) Tx(p.desc, 15, color = text(.8f), maxLines = 3, lineHeight = 1.4f, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                Tx(formatTime(app.now), 24, 800)
            }
        }

        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.tap { app.openGuideFolders() }.round(999, white(.12f)).padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Ic(Icons.CaretLeft, 16)
                Ic(Icons.FolderOpen, 16)
                Tx(app.folderName(g.folder), 15, 700)
            }
            // Beside the folder, the other thing ◀ leads to: this evening's programmes. Once there, the way back.
            if (away) {
                Row(Modifier.tap { app.touch(false) { app.programmes.backToNow() } }.round(999, white(.12f)).padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    KeyTag(tr("Back"))
                    Tx(tr("Now"), 15, 700)
                }
            } else if (tonight != null) {
                Row(Modifier.tap { app.touch(false) { app.programmes.jump() } }.round(999, white(.12f)).padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Ic(Icons.CaretLeft, 16)
                    Ic(Icons.Clock, 16)
                    Tx(app.programmes.tonightName() + " " + formatTime(tonight), 15, 700)
                }
            }
            Tx(
                app.epg.problem ?: if (app.epg.busy > 0) tr("Loading guide for %s…", app.folderName(g.folder)) else plural(rows.size, "%d channel", "%d channels"),
                15, color = text(.8f), modifier = Modifier.weight(1f),
            )
            KeyTag(tr("OK"))
            Tx(tr("Watch"), 15, color = text(.85f))
            Tx(tr("◀  Folders"), 15, color = text(.85f), modifier = Modifier.padding(start = 8.dp))
        }

        Column(Modifier.fillMaxWidth().weight(1f).onSizeChanged { grid = maxOf(600, (it.width / density).toInt() - CHANNEL_COLUMN) }.panel(18)) {
            val nowX = (app.now - g.win).toFloat() / GUIDE_WINDOW
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Tx(formatDay(g.win).uppercase(), 14, 800, text(.85f), Modifier.width(CHANNEL_COLUMN.dp).padding(start = 18.dp), spacing = .08f)
                Box(Modifier.width(grid.dp).fillMaxHeight()) {
                    // "Now" has its own mark; an hour that would sit under it is left out.
                    val nowAt = grid * nowX
                    for (m in 0 until 150 step 30) {
                        val x = grid * m / 150f
                        if (nowX in 0f..1f && x + 64 > nowAt - 58 && x < nowAt + 58) continue
                        Tx(formatTime(g.win + m * MINUTE), 17, 700, text(.9f), Modifier.offset(x = x.dp).align(Alignment.CenterStart).padding(start = 12.dp))
                    }
                    if (nowX in 0f..1f) {
                        Box(Modifier.offset(x = (nowAt - 55).dp).width(110.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            Box(Modifier.drawBehind { drawRoundRect(accent.value, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2)) }.padding(horizontal = 12.dp, vertical = 3.dp)) {
                                Tx(tr("NOW %s", formatTime(app.now)), 14, 800, T.Base, spacing = .04f)
                            }
                        }
                    }
                }
            }
            Divider(.1f)
            val rested = settled(g.folder) == g.folder
            val reveal by animateFloatAsState(if (rested) 1f else 0f, tween(if (rested) 160 else 0), label = "grid")
            Box(
                Modifier.fillMaxWidth().weight(1f).graphicsLayer { alpha = reveal }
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
                    SlidingList(rows.size, g.r, GUIDE_ROWS, GUIDE_ROW, gap = 1, lead = 3, onDrag = { i -> app.guide = g.copy(z = "grid", r = i) }) { i, _ ->
                        val isRow = i == g.r
                        // A tap lands on a programme (or on the channel's name): a second one watches the channel.
                        GuideRow(app, rows[i], g.win, if (isRow && g.z == "grid" && app.dock == null) g.t else null, isRow, grid) { start, focused ->
                            app.touch(focused) { app.guide = g.copy(z = "grid", r = i, t = start ?: g.t) }
                        }
                    }
                }
                // The line of "now", once, down the whole grid.
                if (nowX in 0f..1f && rows.isNotEmpty()) {
                    Box(Modifier.offset(x = (CHANNEL_COLUMN + grid * nowX - 1).dp).width(2.dp).fillMaxHeight().drawBehind { drawRect(accent.value) })
                }
            }
        }
    }

    if (rows.isEmpty()) {
        Tx(tr("No channels in this folder. Press ◀ to pick another."), 18, color = text(.88f), modifier = Modifier.padding(start = 280.dp, top = 330.dp))
    }
    AnimatedVisibility(g.z != "grid", enter = slideInHorizontally(tween(220)) { -it / 2 } + fadeIn(tween(160)), exit = slideOutHorizontally(tween(180)) { -it / 2 } + fadeOut(tween(140))) {
        Column(
            // Solid, or the guide's lines would show through it.
            Modifier.padding(20.dp).width(300.dp).fillMaxHeight().tap { }.solidPanel(22).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Tx(tr("Guide folder"), 19, 800, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 4.dp))
            // "Tonight": ◀ from the folders (or ▲ from the first) puts the focus on it, OK sends the grid there.
            // With the grid already there (the panel then only opens under a finger), it is the way back.
            if (tonight != null || away) {
                val onIt = g.z == "eve"
                Tint(onIt) {
                    Row(
                        Modifier.padding(bottom = 4.dp).fillMaxWidth().height(40.dp).tap { app.touch(onIt, press = true) { app.guide = app.guide.copy(z = "eve") } }
                            .glow(onIt, 12).round(12, fill(onIt, white(.08f))).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ic(Icons.Clock, 18)
                        Tx(if (away) tr("Now") else app.programmes.tonightName(), 16, 700, modifier = Modifier.weight(1f))
                        if (!away && tonight != null) Tx(formatTime(tonight), 15, color = LocalSub.current)
                        if (!onIt) KeyTag("◀")
                    }
                }
            }
            // The line above takes the room of one folder.
            FolderTree(app, g.fi, focused = g.z == "folders", rows = if (tonight != null || away) 12 else 13, onTap = { app.tapGuideFolder(it) }, onDrag = { app.aimGuideFolder(it) })
            Spacer(Modifier.weight(1f))
            Tx(tr("Opens on your last folder. Hide unused provider folders in Settings › Folders."), 15, color = text(.8f), maxLines = 3, lineHeight = 1.4f, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}

/** One channel of the grid. [focusTime] is set on the row that holds the focus. */
@Composable
private fun GuideRow(app: AppState, x: Channel, win: Long, focusTime: Long?, isRow: Boolean, grid: Int, onTap: (start: Long?, focused: Boolean) -> Unit) {
    val cells = app.guideCells(x, win)
    val focusIndex = if (focusTime != null) app.focusedCell(cells, focusTime, win) else -1
    val (name, quality) = remember(x.name) { nameAndQuality(x.name) }
    Row(Modifier.fillMaxWidth().height(GUIDE_ROW.dp)) {
        Row(
            Modifier.width(CHANNEL_COLUMN.dp).fillMaxHeight().padding(start = 4.dp, top = 3.dp, bottom = 3.dp, end = 3.dp).tap { onTap(null, focusTime != null) }
                .round(12, animateColorAsState(if (isRow) white(.13f) else Color.Transparent, following(tween(FOCUS_MS)), label = "row").value).padding(start = 10.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tx(x.num.toString(), 15, 600, text(.7f), Modifier.width(34.dp), align = TextAlign.End)
            Logo(x.logo, x.name, 38, 10, focused = false)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Tx(name, 16, 700)
                if (quality != null) Box(Modifier.round(5, white(.14f)).padding(horizontal = 6.dp, vertical = 1.dp)) { Tx(quality, 12, 800, text(.9f), spacing = .04f) }
            }
        }
        Box(Modifier.width(grid.dp).fillMaxHeight()) {
            cells.forEachIndexed { j, cell ->
                val p = cell.prog
                val a = maxOf(p.start, win)
                val b = minOf(p.end, win + GUIDE_WINDOW)
                val airing = !cell.none && p.start <= app.now && p.end > app.now
                val f = j == focusIndex
                val width = grid * (b - a).toFloat() / GUIDE_WINDOW
                Column(
                    Modifier.offset(x = (grid * (a - win).toFloat() / GUIDE_WINDOW).dp)
                        .width(width.dp).fillMaxHeight().padding(horizontal = 1.5.dp, vertical = 3.dp)
                        .tap { onTap(maxOf(p.start, win), f) }
                        // Tinted with the colour of the moment, not with white: a white veil over a dark panel is grey.
                        .accentPill(true, 10, if (airing) .32f else .09f).round(10, fill(f))
                        .padding(horizontal = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                ) {
                    Tx(p.title, 16, if (airing || f) 800 else 600, onFill(f, if (cell.none) text(.6f) else T.Text))
                    // A sliver of a programme has room for its name only.
                    if (!cell.none && width >= 96) Tx("${formatTime(p.start)} – ${formatTime(p.end)}", 13, 500, onFill(f, text(.72f)))
                }
            }
        }
    }
}
