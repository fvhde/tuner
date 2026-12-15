package com.perso.tuner.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.State
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.perso.tuner.data.PosterItem
import com.perso.tuner.data.parseTitle
import com.perso.tuner.text.Lang
import com.perso.tuner.text.plural
import com.perso.tuner.text.tr

/** Stand-in for a poster or a still while it loads, or when the provider has none. */
fun Modifier.thumb(hue: Float): Modifier = drawBehind {
    drawRect(Brush.linearGradient(listOf(oklch(.30f, .06f, hue), Color(0xFF10131A)), Offset.Zero, Offset(size.width, size.height)))
    drawRect(Brush.radialGradient(listOf(oklch(.60f, .13f, hue), Color.Transparent), Offset(size.width * .4f, size.height * .35f), maxOf(size.width, size.height) * .7f))
}

/**
 * A picture cropped to fill its box, over the [thumb] stand-in until it has loaded. Once it has, the stand-in is
 * no longer painted: hidden under the picture, its two gradients were still painted on every frame, which across
 * a screen of posters came to nearly two screens' worth of painting that a TV's graphics chip did for nothing.
 */
@Composable
fun Cover(url: String?, hue: Float, modifier: Modifier = Modifier, alignment: Alignment = Alignment.Center, content: @Composable BoxScope.() -> Unit = {}) {
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier.then(if (loaded) Modifier else Modifier.thumb(hue))) {
        if (!url.isNullOrBlank()) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = alignment, onSuccess = { loaded = true })
        content()
    }
}

/** White outline a few pixels outside the item: the focus mark for anything that is a picture. */
fun Modifier.focusRing(fraction: Float, radius: Int, gap: Int = 4, accent: State<Color>? = null): Modifier = if (fraction <= 0f) this else drawBehind {
    val g = gap.dp.toPx()
    val w = 3.dp.toPx()
    // The accent's halo, outside the white ring.
    if (accent != null) for (i in 6 downTo 1) {
        val grow = g + w + i * HALO_STEP.dp.toPx()
        drawRoundRect(accent.value.copy(alpha = HALO_ALPHA * fraction), Offset(-grow, -grow), Size(size.width + 2 * grow, size.height + 2 * grow), CornerRadius(radius.dp.toPx() + grow))
    }
    drawRoundRect(
        Color.White.copy(alpha = fraction), Offset(-g - w / 2, -g - w / 2), Size(size.width + 2 * g + w, size.height + 2 * g + w),
        CornerRadius((radius + gap).dp.toPx()), Stroke(w),
    )
}

@Composable
fun Poster(name: String, url: String?, focused: Boolean, width: Int, height: Int, radius: Int = 14, fraction: Float = 0f, titleSize: Int = 15, onTap: (() -> Unit)? = null) {
    val title = remember(name) { parseTitle(name).name }
    val f = focusFraction(focused)
    val accent = LocalAccent.current
    Box(
        Modifier.zIndex(if (focused) 1f else 0f)
            .graphicsLayer { val s = 1f + .06f * f; scaleX = s; scaleY = s }
            .size(width.dp, height.dp).then(if (onTap != null) Modifier.tap(onTap) else Modifier).focusRing(f, radius, accent = accent),
    ) {
        Cover(url, hueOf(name), Modifier.fillMaxSize().clip(RoundedCornerShape(radius.dp))) {
            Box(
                Modifier.fillMaxWidth().align(Alignment.BottomStart)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, T.Base.copy(alpha = .92f))))
                    .padding(start = 10.dp, end = 10.dp, top = 30.dp, bottom = 10.dp),
            ) { Tx(title, titleSize, 800, T.Text, maxLines = 2, lineHeight = 1.2f) }
            if (fraction > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).drawBehind { drawRect(accent.value) })
        }
    }
}

// ------------------------------------------------------------------ Movies / Series

/**
 * One of the controls above the posters (the order, the language version): its name, small, and the
 * value it holds. OK on it, or a tap, moves it to its next value.
 */
@Composable
private fun Chooser(label: String, value: String, focused: Boolean, onTap: () -> Unit) {
    Tint(focused) {
        Row(
            Modifier.padding(start = 8.dp).tap(onTap).glow(focused, 999).panel(999).focusFill(focused).padding(horizontal = 14.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Tx(label, 15, color = LocalSub.current)
            Tx(value, 16, 800)
        }
    }
}

/**
 * Asks for the posters of the rows the list is about to slide to, so that they are in memory when they come into
 * view instead of being fetched as they scroll in. The list itself builds one row above the two on screen and two
 * below; these are the three after those and two before. Asked for at the size and crop the poster will ask
 * for (`Cover`), so that it finds them. Nothing is asked for while an arrow is held: those rows go by faster
 * than they could arrive, and would only hold up the ones on screen.
 */
@Composable
private fun PrefetchPosters(items: List<PosterItem>, row: Int, cols: Int, shelf: String?) {
    val context = LocalContext.current
    val (w, h) = with(LocalDensity.current) { 168.dp.roundToPx() to 252.dp.roundToPx() }
    val asked = remember(shelf) { HashSet<String>() }
    val holding = KeyHold.on
    LaunchedEffect(shelf, row, cols, items.size, holding) {
        if (holding) return@LaunchedEffect
        for (r in listOf(row + 4, row + 5, row + 6, row - 2, row - 3)) {
            if (r < 0) continue
            for (i in r * cols until minOf(items.size, (r + 1) * cols)) {
                val url = items[i].poster?.takeIf { it.isNotBlank() && asked.add(it) } ?: continue
                context.imageLoader.enqueue(ImageRequest.Builder(context).data(url).size(w, h).scale(Scale.FILL).precision(Precision.INEXACT).build())
            }
        }
    }
}

@Composable
fun BrowseScreen(app: AppState, isMovies: Boolean) {
    val vod = app.vod
    val st = vod.state(isMovies)
    val shelves = vod.shelves(isMovies)
    val items = vod.items(isMovies)
    val shelf = shelves.getOrNull(st.tree)
    val loading = vod.loading(isMovies)
    var cols by remember { mutableIntStateOf(vod.cols) }
    val density = LocalDensity.current.density
    SideEffect { vod.cols = cols }

    // What the rows below are built from is read here, as plain values: a lambda that held the whole state
    // was a new lambda at every key, and every poster on screen was built again for it (only two change).
    val tree = st.tree
    val gridFocus = if (st.z == "grid" && app.dock == null) st.i else -1
    PrefetchPosters(items, st.i / cols, cols, shelf?.id)
    Row(Modifier.fillMaxSize().padding(start = 20.dp, top = 20.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.width(280.dp).fillMaxHeight().panel().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SlidingList(
                shelves.size, tree, TREE_ROWS, 38, lead = TREE_ROWS / 2 - 1, cursor = st.z == "tree" && app.dock == null, cursorRadius = 12,
                onTap = { vod.tapShelf(isMovies, it) }, onDrag = { vod.aimShelf(isMovies, it) },
            ) { i, focused ->
                val line = shelves[i]
                if (line.head) TreeHead(line.name) else TreeRow(line.icon, line.name, line.count?.toString().orEmpty(), selected = i == tree, focused = focused)
            }
        }
        // 168 wide and 18 apart, inside the 16 the list leaves around itself for the focus ring.
        Column(Modifier.weight(1f).fillMaxHeight().onSizeChanged { cols = maxOf(GRID_COLS, ((it.width / density).toInt() - 40 + 18) / 186) }.padding(start = 2.dp, end = 6.dp)) {
            Row(Modifier.fillMaxWidth().height(42.dp).padding(start = 14.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Tx(tr(if (isMovies) "Movies" else "Series"), 24, 800)
                Tx("  ›  ${shelf?.name.orEmpty()}", 20, 700, text(.85f), Modifier.weight(1f))
                // How the folder is shown, between its name and its size: ▲ from the first row of posters gets here.
                vod.controls(isMovies, shelf).forEachIndexed { i, c ->
                    Chooser(c.label, c.value, st.z == "bar" && st.bar == i && app.dock == null) { vod.tapControl(isMovies, i) }
                }
                Tx(
                    when {
                        loading -> tr("Loading…")
                        app.repo.vodSync.running -> tr("Still downloading the catalogue…")
                        else -> plural(items.size, "%d title", "%d titles")
                    }, 15, color = text(.8f), modifier = Modifier.padding(start = 14.dp),
                )
            }
            val rows = (items.size + cols - 1) / cols
            // The posters glide by rows; the margin around the list leaves room for the focus ring.
            key(shelf?.id) {
                SlidingList(rows, st.i / cols, GRID_ROWS, 252, gap = 18, lead = 0, overflow = 16, onDrag = { r -> vod.aimPoster(isMovies, r * cols + st.i % cols) }) { r, _ ->
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        for (i in r * cols until minOf(items.size, (r + 1) * cols)) {
                            val it = items[i]
                            // The state is read when the poster is tapped, not when it is built: the lambda stays the same and the poster is skipped.
                            Poster(it.name, it.poster, gridFocus == i, 168, 252, onTap = { app.touch(vod.state(isMovies).let { s -> s.z == "grid" && s.i == i }) { vod.aimPoster(isMovies, i) } })
                        }
                    }
                }
            }
            if (items.isEmpty() && !loading) {
                Tx(tr(if (app.repo.vodSync.running) "The catalogue is still downloading. It will show up here in a moment." else "Nothing in this folder."), 17, color = text(.85f), modifier = Modifier.padding(start = 14.dp))
            }
            Spacer(Modifier.weight(1f))
            val focus = items.getOrNull(st.i)
            if (focus != null && st.z == "grid") {
                val t = remember(focus.name) { parseTitle(focus.name) }
                Column(Modifier.height(64.dp).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Tx(t.name, 24, 800)
                    // A film that exists in several copies says so; which ones is on its page.
                    val versions = if (focus.copies > 1) listOf(plural(focus.copies, "%d version", "%d versions")) else t.tags
                    Tx(listOfNotNull(focus.year ?: t.year, focus.rating?.let { "★ ${"%.1f".format(Lang.locale, it)}" }).plus(versions).joinToString(" · "), 16, color = text(.88f))
                }
            } else Spacer(Modifier.height(64.dp))
        }
    }
}

@Composable
private fun Backdrop(app: AppState, url: String?, seed: String, scrim: Brush) {
    // The panels on this page are glass: give them a blurred copy of the picture they sit on.
    val glass = LocalGlass.current
    val context = LocalContext.current
    val owner = remember { Any() }
    val blur = app.glassBlur
    LaunchedEffect(url, glass?.on, blur) {
        if (glass != null && glass.on && !url.isNullOrBlank()) Glass.still(context, url, glass.radius, glass.clear)?.let { glass.show(owner, it, 300) }
    }
    DisposableEffect(Unit) { onDispose { glass?.clear(owner) } }
    Cover(url, hueOf(seed), Modifier.fillMaxSize().bleed(), Alignment.TopCenter) {
        Box(Modifier.fillMaxSize().background(scrim))
    }
}

@Composable
private fun MetaChips(values: List<String>) {
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { Box(Modifier.round(999, white(.14f)).padding(horizontal = 12.dp, vertical = 4.dp)) { Tx(it, 16, 700) } }
    }
}

@Composable
private fun Crumb(text: String) {
    Row(Modifier.padding(start = 44.dp, top = 28.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Ic(Icons.ChevronLeft, 20, text(.85f))
        Tx(text, 16, color = text(.85f))
    }
}

@Composable
private fun DetailButtons(buttons: List<DetailButton>, focus: Int, onTap: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        buttons.forEachIndexed { i, b -> PillButton(b.label, focus == i, b.icon, padV = 13, onTap = { onTap(i) }) }
    }
}

// ------------------------------------------------------------------ Movie details

/**
 * The copies of a film the provider lists several times ("FHD · MULTI", "4K · MULTI"…), the one on
 * the page marked. Three at a time, as the seasons of a series are shown four at a time.
 */
@Composable
private fun VersionTabs(labels: List<String>, chosen: Int, focused: Boolean, onTap: (Int) -> Unit) {
    val first = windowTop(chosen, labels.size, 3, lead = 1)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Tx(tr("Version"), 16, color = text(.75f), modifier = Modifier.width(90.dp))
        if (first > 0) Ic(Icons.ChevronLeft, 20, text(.7f))
        for (i in first until minOf(labels.size, first + 3)) {
            val selected = chosen == i
            val focus = focused && selected
            Tint(focus) {
                Box(Modifier.tap { onTap(i) }.glow(focus, 999).accentPill(selected, 999).round(999, fill(focus, if (selected) white(.10f) else white(.06f))).padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Tx(labels[i], 16, 700)
                }
            }
        }
        if (first + 3 < labels.size) Ic(Icons.ChevronRight, 20, text(.7f))
    }
}

@Composable
fun MovieDetailScreen(app: AppState) {
    val vod = app.vod
    val d = vod.mdet
    val m = vod.movie
    val info = vod.movieInfo
    val t = remember(m?.name) { parseTitle(m?.name.orEmpty()) }
    Backdrop(
        app, info?.backdrop ?: m?.poster, m?.name.orEmpty(),
        Brush.horizontalGradient(0f to T.Base.copy(alpha = .94f), .55f to T.Base.copy(alpha = .55f), 1f to T.Base.copy(alpha = .15f)),
    )
    if (m == null) return
    Crumb("${tr("Movies")} › ${app.repo.vod.movieCategories.firstOrNull { it.key == m.categoryKey }?.name ?: ""}")
    Column(Modifier.padding(start = 44.dp, top = 80.dp).width(660.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Tx(t.name, 54, 800, maxLines = 2, lineHeight = 1.05f, spacing = -.03f)
        MetaChips(
            listOfNotNull(
                info?.year ?: t.year ?: m.year, durationLabel(info?.durationSecs ?: 0).ifEmpty { null }, info?.genre,
                (info?.rating ?: m.rating)?.let { "★ ${"%.1f".format(Lang.locale, it)}" },
            ) + t.tags,
        )
        if (!info?.plot.isNullOrBlank()) Tx(info!!.plot!!, 18, color = text(.92f), maxLines = 5, lineHeight = 1.55f)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!info?.director.isNullOrBlank()) Row { Tx(tr("Director"), 16, color = text(.75f), modifier = Modifier.width(96.dp)); Tx(info!!.director!!, 16) }
            if (!info?.cast.isNullOrBlank()) Row { Tx(tr("Cast"), 16, color = text(.75f), modifier = Modifier.width(96.dp)); Tx(info!!.cast!!, 16, maxLines = 2, lineHeight = 1.4f) }
        }
        if (vod.versions.size > 1) VersionTabs(vod.versions.map { it.label }, d.v, d.z == "ver", vod::tapVersion)
        vod.movieProgress?.let { p ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Bar(p.fraction, 5, white(.22f), modifier = Modifier.width(180.dp))
                Tx(tr("%s left", minutesLabel(p.duration - p.position)), 16, color = text(.88f))
            }
        }
        Box(Modifier.padding(top = 4.dp)) { DetailButtons(vod.movieButtons(), if (d.z == "btn") d.i else -1) { i -> app.touch(false, press = true) { vod.mdet = d.copy(z = "btn", i = i) } } }
    }
    if (vod.more.isNotEmpty()) {
        Box(Modifier.fillMaxSize().padding(end = 24.dp, bottom = 24.dp), contentAlignment = Alignment.BottomEnd) {
            Column(Modifier.width(480.dp).panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Tx(tr("More like this"), 17, 800)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    vod.more.forEachIndexed { i, x -> Poster(x.name, x.poster, d.z == "more" && d.i == i, 103, 154, radius = 10, titleSize = 13, onTap = { app.touch(false, press = true) { vod.mdet = d.copy(z = "more", i = i) } }) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Series details

@Composable
fun SeriesDetailScreen(app: AppState) {
    val vod = app.vod
    val d = vod.sdet
    val s = vod.show
    val info = vod.showInfo
    val t = remember(s?.name) { parseTitle(s?.name.orEmpty()) }
    Backdrop(
        app, info?.backdrop ?: s?.poster, s?.name.orEmpty(),
        Brush.horizontalGradient(0f to T.Base.copy(alpha = .92f), .5f to T.Base.copy(alpha = .5f), 1f to T.Base.copy(alpha = .3f)),
    )
    if (s == null) return
    val seasons = vod.seasons()
    Crumb("${tr("Series")} › ${app.repo.vod.seriesCategories.firstOrNull { it.key == s.categoryKey }?.name?.take(40) ?: ""}")
    Column(Modifier.padding(start = 44.dp, top = 80.dp).width(480.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Tx(t.name, 48, 800, maxLines = 3, lineHeight = 1.05f, spacing = -.03f)
        MetaChips(
            listOfNotNull(
                s.year ?: t.year, seasons.size.takeIf { it > 0 }?.let { plural(it, "%d season", "%d seasons") },
                (info?.genre ?: s.genre)?.takeIf { it.isNotBlank() }, s.rating?.let { "★ ${"%.1f".format(Lang.locale, it)}" },
            ) + t.tags,
        )
        val plot = info?.plot?.takeIf { it.isNotBlank() } ?: s.plot
        if (!plot.isNullOrBlank()) Tx(plot, 18, color = text(.92f), maxLines = 7, lineHeight = 1.55f)
        Box(Modifier.padding(top = 6.dp)) { DetailButtons(vod.seriesButtons(), if (d.z == "btn") d.i else -1) { i -> app.touch(false, press = true) { vod.sdet = d.copy(z = "btn", i = i) } } }
    }

    Box(Modifier.fillMaxSize().padding(top = 20.dp, end = 20.dp, bottom = 20.dp), contentAlignment = Alignment.TopEnd) {
        Column(Modifier.width(660.dp).fillMaxHeight().panel(24).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (seasons.isEmpty()) {
                Tx(tr(if (vod.showLoading) "Loading episodes…" else "The provider lists no episodes for this series."), 17, color = text(.85f), modifier = Modifier.padding(8.dp))
                return@Column
            }
            val firstTab = windowTop(d.season, seasons.size, 4, lead = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (firstTab > 0) Ic(Icons.ChevronLeft, 20, text(.7f))
                for (i in firstTab until minOf(seasons.size, firstTab + 4)) {
                    val focused = d.z == "tabs" && d.season == i
                    val selected = d.season == i
                    Tint(focused) {
                        Row(
                            Modifier.tap { vod.sdet = d.copy(z = "tabs", season = i, e = 0) }.glow(focused, 999).accentPill(selected, 999).round(999, fill(focused, if (selected) white(.10f) else white(.06f))).padding(horizontal = 16.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Ic(Icons.Folder, 18)
                            Tx(seasons[i].name, 16, 700)
                        }
                    }
                }
                if (firstTab + 4 < seasons.size) Ic(Icons.ChevronRight, 20, text(.7f))
            }
            val eps = vod.episodes()
            key(d.season) {
                SlidingList(
                    eps.size, d.e, EPISODE_ROWS, 90, gap = 4, lead = 2, cursor = d.z == "eps", cursorRadius = 16,
                    onTap = { j -> app.touch(d.z == "eps" && d.e == j) { vod.sdet = d.copy(z = "eps", e = j) } }, onDrag = { vod.sdet = d.copy(z = "eps", e = it) },
                ) { j, focused ->
                    val e = eps[j]
                    val p = vod.episodeProgress["e:${e.id}"]
                    Tint(focused) {
                        Row(
                            Modifier.fillMaxWidth().round(16, if (d.e == j && d.z != "eps") white(.08f) else Color.Transparent).padding(9.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Cover(e.image, (hueOf(s.name) + j * 37) % 360, Modifier.size(128.dp, 72.dp).clip(RoundedCornerShape(10.dp))) {
                                if (p != null && p.fraction > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(if (p.finished) 1f else p.fraction).height(4.dp).background(Color.White))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Tx("E${e.num} · ${e.title}", 17, 800, modifier = Modifier.weight(1f))
                                    Ic(if (p?.finished == true) Icons.CheckCircle else Icons.Clock, 16, LocalSub.current)
                                    Tx(durationLabel(e.durationSecs).ifEmpty { "—" }, 15, color = LocalSub.current)
                                }
                                Tx(
                                    when {
                                        p == null -> e.plot?.takeIf { it.isNotBlank() } ?: tr("Not started")
                                        p.finished -> tr("Watched")
                                        else -> tr("%s left", minutesLabel(p.duration - p.position))
                                    }, 16, color = LocalSub.current,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
