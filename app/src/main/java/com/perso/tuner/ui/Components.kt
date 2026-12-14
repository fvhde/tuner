package com.perso.tuner.ui

import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import com.perso.tuner.data.UpdateState
import android.view.SurfaceView
import android.view.View
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.key
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.perso.tuner.data.FolderRef
import com.perso.tuner.player.TunerPlayer
import com.perso.tuner.text.Lang
import com.perso.tuner.text.tr
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

fun formatTime(millis: Long): String {
    val c = Calendar.getInstance()
    c.timeInMillis = millis
    return "%02d:%02d".format(c[Calendar.HOUR_OF_DAY], c[Calendar.MINUTE])
}

fun formatDateTime(millis: Long): String = SimpleDateFormat("EEE d MMM, HH:mm", Lang.locale).format(Date(millis))
fun formatDate(millis: Long): String = SimpleDateFormat("d MMM yyyy", Lang.locale).format(Date(millis))
fun formatDay(millis: Long): String = SimpleDateFormat("EEE d MMM", Lang.locale).format(Date(millis))

fun minutesLabel(millis: Long): String {
    val m = ((millis + 59_999) / MINUTE).coerceAtLeast(0)
    return if (m >= 60) "${m / 60} h ${"%02d".format(m % 60)}" else "$m min"
}

/**
 * The picture itself. Everything else is drawn over it. While [frost] is set, blurred copies of the
 * picture are handed to [Glass] for the panels on top.
 */
@Composable
fun VideoSurface(player: TunerPlayer, frost: Boolean, window: Boolean = false, shape: Int = 0, mini: Boolean = false, lastInput: () -> Long) {
    val glass = LocalGlass.current
    var view by remember { mutableStateOf<SurfaceView?>(null) }
    LaunchedEffect(view, frost, glass) {
        val v = view
        if (v != null && frost && glass != null) captureVideo(v, glass, lastInput)
    }
    // The guide shows the picture in the small window at its top-left corner (see GuideScreen); everywhere else it fills the screen.
    // The small window of the other screens (see MiniPicture) is sized by its frame.
    val frame = if (window) Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(start = 20.dp, top = 20.dp).size(GUIDE_PREVIEW_WIDTH.dp, GUIDE_PREVIEW_HEIGHT.dp) else Modifier.fillMaxSize()
    BoxWithConstraints(frame.background(Color.Black), contentAlignment = Alignment.Center) {
        // The shape the viewer asked for where the stream's own isn't wanted (see PICTURE_MODES). The small windows always show the whole picture.
        val asked = if (window || mini) 0 else shape
        val aspect = when (asked) { 3 -> 16f / 9f; 4 -> 4f / 3f; else -> player.aspect }
        val screen = maxWidth / maxHeight
        val size = when {
            aspect <= 0f -> Modifier.fillMaxSize()
            // Filling the screen: the picture keeps its shape and grows until no bar is left; what sticks out is beyond the screen's edge.
            asked == 1 -> if (aspect > screen) Modifier.requiredSize(maxHeight * aspect, maxHeight) else Modifier.requiredSize(maxWidth, maxWidth / aspect)
            // Zoom: a third larger than it fits, which is what takes a 2.35 film's bars off a 16:9 broadcast.
            asked == 2 -> (if (aspect > screen) maxWidth to maxWidth / aspect else maxHeight * aspect to maxHeight).let { (w, h) -> Modifier.requiredSize(w * ZOOM, h * ZOOM) }
            else -> Modifier.aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 16f / 9f)
        }
        // A surface is behind the window's own drawing, or above all of it: that is decided when it is made, so the
        // small window (above: a panel may reach under its corner) gets a surface of its own.
        key(mini) {
            AndroidView(
                factory = { context ->
                    SurfaceView(context).also { v ->
                        if (mini) v.setZOrderMediaOverlay(true)
                        player.exo.setVideoSurfaceView(v)
                        // Hiding the view and showing it again makes Android give it a brand new surface.
                        val fresh = { v.visibility = View.INVISIBLE; v.visibility = View.VISIBLE }
                        player.freshSurface = fresh
                        v.tag = fresh
                        view = v
                    }
                },
                // The surface that replaces this one may already be in place: only its own hook is taken away.
                onRelease = { player.exo.clearVideoSurfaceView(it); if (player.freshSurface === it.tag) player.freshSurface = null; view = null },
                modifier = size,
            )
        }
    }
}

private const val ZOOM = 1.33f

/** A progress bar. With no [fill] given it is drawn in the accent colour of the moment. */
@Composable
fun Bar(fraction: Float, height: Int, track: Color, fill: Color? = null, modifier: Modifier = Modifier) {
    val accent = LocalAccent.current
    Box(modifier.height(height.dp).clip(RoundedCornerShape(50)).background(track)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(RoundedCornerShape(50)).drawBehind { drawRect(fill ?: accent.value) })
    }
}

@Composable
fun LiveBadge(label: String = tr("LIVE"), color: Color = T.Live) {
    // Something being played live breathes: its badge dims and comes back, about once every two seconds.
    val motion = LocalMotion.current.takeIf { color == T.Live }
    Box(
        (if (motion == null) Modifier.round(999, color) else Modifier.drawBehind {
            val breath = .78f + .22f * kotlin.math.cos(motion.floatValue * 3.3f)
            drawRoundRect(color.copy(alpha = breath), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
        }).padding(horizontal = 10.dp, vertical = 2.dp),
    ) {
        Tx(label, 14, 800, Color.White, spacing = .06f)
    }
}

/** Pill button used on the hero, the dialogs and the setup form. */
@Composable
fun PillButton(label: String, focused: Boolean, icon: ImageVector? = null, idle: Color = T.Surface, padH: Int = 24, padV: Int = 12, bordered: Boolean = true, onTap: (() -> Unit)? = null) {
    // A button is the thing to press: in focus it is the one solid white item on the screen.
    Tint(focused, solid = true) {
        Row(
            (if (onTap != null) Modifier.tap(onTap) else Modifier).then(if (bordered) Modifier.glow(focused, 999).panel(999, idle).solidFocusFill(focused) else Modifier.glow(focused, 999).round(999, solidFill(focused, idle)))
                .padding(horizontal = padH.dp, vertical = padV.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Ic(icon, 20)
            Tx(label, 17, 800)
        }
    }
}

/** Where the small window sits: at the end of the top bar where there is one, else in a corner the screen leaves free. */
enum class MiniSpot { Bar, TopEnd, BottomEnd, BottomStart }

/**
 * The small window's widths, small, medium and large (Settings › Playback): on the screens with a top bar, and in
 * the bottom corners, where there is less room. Large is an eighth of the screen (452 × 254 of 1280 × 720), the
 * size asked for after 256 wide proved too small to follow a match: too wide for the bar, it lies over a
 * corner of the screen instead (see [AppState.miniSpot]).
 */
const val MINI_LARGE = 452
private val MINI_WIDTHS = intArrayOf(176, 208, MINI_LARGE)
private val MINI_LOW_WIDTHS = intArrayOf(152, 176, MINI_LARGE)

/** The small window's width where it is now, in the size chosen. */
fun miniWidth(app: AppState, spot: MiniSpot = app.miniSpot()): Int {
    val size = app.miniSize.coerceIn(0, 2)
    return if (spot == MiniSpot.BottomEnd || spot == MiniSpot.BottomStart) MINI_LOW_WIDTHS[size] else MINI_WIDTHS[size]
}
/** The frame around the picture: a thin rim, white while the window has the focus. */
const val MINI_RIM = 5

/**
 * Live TV in a small window, on the screens that used to stop it (see [AppState.miniWindow]). The picture is a
 * surface of its own laid over the interface, which can't draw on it; the frame around it is what lights up.
 * OK on it at the end of the top bar, ▶‖, or a tap brings it back full screen.
 */
@Composable
fun MiniPicture(app: AppState) {
    val spot = app.miniSpot()
    val w = miniWidth(app, spot)
    val h = w * 9 / 16
    val focused = app.miniFocused()
    val (align, pad) = when (spot) {
        MiniSpot.BottomEnd -> Alignment.BottomEnd to PaddingValues(end = 24.dp, bottom = 10.dp)
        MiniSpot.BottomStart -> Alignment.BottomStart to PaddingValues(start = 24.dp, bottom = 10.dp)
        // Level with the top bar, whose buttons start 24 down.
        else -> Alignment.TopEnd to PaddingValues(end = 32.dp, top = (24 - MINI_RIM).dp)
    }
    Box(Modifier.fillMaxSize(), contentAlignment = align) {
        Column(Modifier.padding(pad), horizontalAlignment = if (spot == MiniSpot.BottomStart) Alignment.Start else Alignment.End) {
            Box(Modifier.size((w + 2 * MINI_RIM).dp, (h + 2 * MINI_RIM).dp).glow(focused, 16).round(16, if (focused) Color.White else white(.16f)).padding(MINI_RIM.dp)) {
                VideoSurface(app.player, frost = false, mini = true) { app.lastKeyAt }
                Box(Modifier.matchParentSize().tap { app.openPicture() })
            }
            if (focused) Tx(tr("OK  Full screen      Hold OK  Close"), 14, color = text(.85f), modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
fun TopNav(app: AppState, navFocus: Int) {
    val accent = LocalAccent.current
    Row(
        Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Ic(Icons.Logo, 26)
            Tx("Tuner", 22, 800)
        }
        // The places to watch something sit in the bar; Search and Settings are tools, kept apart as two
        // round glass buttons beside the clock. ◀ ▶ still run through all of them in order.
        Row(Modifier.panel(999).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            app.nav.forEachIndexed { i, (label, target) ->
                if (target in NAV_TOOLS || target == Screen.Play) return@forEachIndexed
                val focused = navFocus == i
                val active = target == app.screen
                Box(Modifier.tap { app.tapNav(i) }.glow(focused, 999).accentPill(active, 999).round(999, fill(focused, if (active) white(.10f) else Color.Transparent)).padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Tx(label, 16, 700, onFill(focused, if (active) T.Text else text(.85f)))
                }
            }
        }
        Box(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            app.nav.forEachIndexed { i, (_, target) ->
                val icon = NAV_TOOLS[target] ?: return@forEachIndexed
                val focused = navFocus == i
                Tint(focused) {
                    Box(
                        Modifier.tap { app.tapNav(i) }.glow(focused, 999).size(48.dp).panel(999).focusFill(focused).accentPill(target == app.screen && !focused, 999),
                        contentAlignment = Alignment.Center,
                    ) {
                        Ic(icon, 22)
                        // A new version is waiting in Settings › About.
                        if (target == Screen.Settings && app.updater.state !is UpdateState.UpToDate) {
                            Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(9.dp).drawBehind { drawCircle(accent.value) })
                        }
                    }
                }
            }
            if (app.showClock) Box(Modifier.height(48.dp).panel(999).padding(horizontal = 20.dp), contentAlignment = Alignment.Center) { Tx(formatTime(app.now), 20, 800) }
            // The small window takes the end of the bar (see MiniPicture), as its last entry.
            if (app.miniWindow && app.miniSpot() == MiniSpot.Bar) Spacer(Modifier.width((miniWidth(app) + 2 * MINI_RIM).dp))
        }
    }
}

/**
 * The top menu of the screens that give their whole height to a list (see [AppState.dock]): folded
 * away as a small handle, it slides down over the screen when ▲ is pressed at the top of the list.
 */
@Composable
fun Dock(app: AppState) {
    val open = app.dock != null
    AnimatedVisibility(!open, enter = fadeIn(tween(220)), exit = fadeOut(tween(100))) {
        Box(Modifier.fillMaxWidth().height(20.dp).tap { app.toggleDock() }, contentAlignment = Alignment.Center) {
            Box(Modifier.width(56.dp).height(5.dp).round(999, white(.34f)))
        }
    }
    var last by remember { mutableIntStateOf(0) }
    app.dock?.let { last = it }
    AnimatedVisibility(
        open,
        enter = slideInVertically(tween(240)) { -it } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(200)) { -it } + fadeOut(tween(160)),
    ) {
        // A tap anywhere below the menu folds it away again.
        Box(Modifier.fillMaxSize().tap { app.toggleDock() }) {
            Box(Modifier.fillMaxWidth()) {
                // The screen underneath is hidden where the menu sits, so the two don't read as one.
                Box(Modifier.matchParentSize().bleed().background(Brush.verticalGradient(0f to T.Base.copy(alpha = .98f), .66f to T.Base.copy(alpha = .94f), 1f to Color.Transparent)))
                Box(Modifier.padding(bottom = 40.dp)) { TopNav(app, app.dock ?: last) }
            }
        }
    }
}

/** The entries of the top menu drawn as round buttons on the right, with their icons. */
private val NAV_TOOLS = mapOf(Screen.Search to Icons.Search, Screen.Settings to Icons.Settings)


private sealed interface TreeLine {
    data class Head(val title: String) : TreeLine
    data class Item(val index: Int, val entry: FolderEntry) : TreeLine
}

/**
 * The folder list shared by the channels screen and the guide's folder picker: the user's folders,
 * then the provider's. Only the rows around [current] are composed, so hundreds of folders cost nothing.
 */
@Composable
fun FolderTree(app: AppState, current: Int, focused: Boolean, rows: Int, modifier: Modifier = Modifier, onTap: ((folder: Int) -> Unit)? = null, onDrag: ((folder: Int) -> Unit)? = null) {
    val folders = app.folders
    val users = app.userFolderCount
    val lines = buildList {
        if (users > 0) add(TreeLine.Head(tr("MY FOLDERS")))
        folders.forEachIndexed { i, f ->
            if (i == users) add(TreeLine.Head(tr("PROVIDER")))
            add(TreeLine.Item(i, f))
        }
    }
    val at = lines.indexOfFirst { it is TreeLine.Item && it.index == current }.coerceAtLeast(0)
    Box(modifier) {
        // Under a finger, a section title stands for the folder that follows it.
        fun folderAt(line: Int) = ((line until lines.size).firstOrNull { lines[it] is TreeLine.Item } ?: (line downTo 0).firstOrNull { lines[it] is TreeLine.Item })?.let { (lines[it] as TreeLine.Item).index }
        SlidingList(
            lines.size, at, rows, 38, lead = rows / 2 - 1, cursor = focused, cursorRadius = 12,
            onTap = onTap?.let { tap -> { line -> (lines.getOrNull(line) as? TreeLine.Item)?.let { tap(it.index) } } },
            onDrag = onDrag?.let { drag -> { line -> folderAt(line)?.let(drag) } },
        ) { i, isFocused ->
            when (val line = lines[i]) {
                is TreeLine.Head -> TreeHead(line.title)
                is TreeLine.Item -> {
                    val selected = line.index == current
                    val icon = when (line.entry.ref) {
                        is FolderRef.User -> Icons.Star
                        FolderRef.All -> Icons.Library
                        else -> if (selected) Icons.FolderOpen else Icons.Folder
                    }
                    TreeRow(icon, line.entry.name, line.entry.count.toString(), selected, isFocused)
                }
            }
        }
    }
}

/** Section title inside a folder list. */
@Composable
fun TreeHead(title: String) {
    Box(Modifier.height(38.dp).padding(start = 12.dp, bottom = 5.dp), contentAlignment = Alignment.BottomStart) {
        Tx(title, 14, 800, text(.75f), spacing = .06f)
    }
}

/** One folder of a folder list, drawn inside a [SlidingList] (whose cursor is the focus): a soft fill marks the open one. */
@Composable
fun TreeRow(icon: ImageVector, name: String, count: String, selected: Boolean, focused: Boolean) {
    Tint(focused) {
        Row(
            Modifier.fillMaxWidth().height(38.dp).round(12, if (selected && !focused) white(.18f) else Color.Transparent).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ic(icon, 18)
            Tx(name, 16, if (selected) 800 else 600, modifier = Modifier.weight(1f))
            if (count.isNotEmpty()) Tx(count, 15, color = LocalFg.current.copy(alpha = .8f))
        }
    }
}

/** A keycap-style tag such as [OK]. */
@Composable
fun KeyTag(label: String) {
    Box(
        Modifier.clip(RoundedCornerShape(6.dp)).background(Color.Transparent)
            .then(Modifier.panel(6, Color.Transparent, white(.45f))).padding(horizontal = 7.dp),
    ) { Tx(label, 14, 800) }
}

@Composable
fun Divider(alpha: Float = .14f, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(white(alpha)))
}

@Composable
fun VDivider(alpha: Float = .18f, height: Int) {
    Box(Modifier.width(1.dp).height(height.dp).background(white(alpha)))
}

@Composable
fun ColumnGap(gap: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(gap.dp)) { content() }
}
