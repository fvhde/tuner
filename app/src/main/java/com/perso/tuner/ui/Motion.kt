package com.perso.tuner.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * A tap from a touch screen (Tuner on a phone or a tablet). It deliberately isn't `clickable`: that
 * would enrol every row in Compose's own focus system, which this interface does without.
 *
 * A modifier node rather than `composed`: a composed modifier is a new one every time the item is built,
 * so nothing that carried one (every card, poster and button) could be skipped when a key changed
 * something else; this one is equal to the last as long as its [onTap] is the same.
 */
fun Modifier.tap(onTap: () -> Unit): Modifier = this then TapElement(onTap)

private class TapElement(private val onTap: () -> Unit) : ModifierNodeElement<TapNode>() {
    override fun create() = TapNode(onTap)
    override fun update(node: TapNode) { node.action = onTap }
    override fun equals(other: Any?) = other is TapElement && other.onTap === onTap
    override fun hashCode() = System.identityHashCode(onTap)
}

private class TapNode(var action: () -> Unit) : DelegatingNode() {
    // The gesture reads the action when the tap lands, so a new one takes over without restarting it.
    private val input = delegate(SuspendingPointerInputModifierNode { detectTapGestures(onTap = { action() }) })
}

/** How long a focus change takes to fade. Short: it has to keep up with a held-down arrow key. */
const val FOCUS_MS = 130

/** How a list glides to a new place, one press at a time. */
val Glide = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 520f)

/**
 * True while an arrow is held down and its repeats come in (set by MainActivity, from the second step of a
 * hold to the key's release). The repeats come every 50 ms or so: a list gliding after them ran nearly two
 * steps behind the focus and went on sliding after the key was let go, and a highlight that takes 130 ms to
 * come on never came on fully. Meanwhile, what follows the focus jumps to it ([following]); a single press
 * still glides.
 */
object KeyHold {
    var on by mutableStateOf(false)
}

/**
 * [spec], or straight to the new value while an arrow is held (see [KeyHold]). Read without being watched: it
 * only matters to what is moving, which is being built again anyway because the focus moved (the key sets the
 * hold before it moves the focus), and watched it rebuilt every poster on screen as a hold began and ended.
 */
@Composable
fun <T> following(spec: AnimationSpec<T>): AnimationSpec<T> =
    if (androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { KeyHold.on }) snap() else spec

/** 0 → 1 as the item gains the focus. */
@Composable
fun focusFraction(focused: Boolean): Float = animateFloatAsState(if (focused) 1f else 0f, following(tween(FOCUS_MS)), label = "focus").value

/**
 * What the item in focus is made of: a pane of bright glass, not a white slab. It is lit from inside
 * (this fill), catches the light along its edge (the rim drawn by `glow`), and its text stays white.
 * A row of a list, a card, a tab all take the focus this way; only a button that is the thing to press
 * on its screen turns solid white ([solidFill]).
 */
val FOCUS_GLASS = Color.White.copy(alpha = .24f)

/** Background of a focusable item: brightens to [FOCUS_GLASS] when focused, back to [idle] when not. */
@Composable
fun fill(focused: Boolean, idle: Color = Color.Transparent): Color =
    animateColorAsState(if (focused) FOCUS_GLASS else idle, following(tween(FOCUS_MS)), label = "fill").value

/** Text colour that goes with [fill]: full white in focus. */
@Composable
fun onFill(focused: Boolean, idle: Color = T.Text): Color =
    animateColorAsState(if (focused) T.Text else idle, following(tween(FOCUS_MS)), label = "onFill").value

/** Lays the bright glass over a panel (glass or solid) as it takes the focus. Put it right after `panel()`. */
@Composable
fun Modifier.focusFill(focused: Boolean): Modifier = background(Color.White.copy(alpha = FOCUS_GLASS.alpha * focusFraction(focused)))

/** The solid white of a main action button in focus, and the ink that is read on it (with `Tint(focused, solid = true)`). */
@Composable
fun solidFill(focused: Boolean, idle: Color = Color.Transparent): Color =
    animateColorAsState(if (focused) Color.White else idle, following(tween(FOCUS_MS)), label = "solidFill").value

@Composable
fun Modifier.solidFocusFill(focused: Boolean): Modifier = background(Color.White.copy(alpha = focusFraction(focused)))

/**
 * [value] once it has stopped changing for [millis]; until then the last value that had.
 * Used where moving the focus swaps a whole pane (the channel list next to the folder list):
 * rebuilding that pane on every step of a held arrow is what makes the scrolling itself drag.
 */
@Composable
fun <T> settled(value: T, millis: Long = 140): T {
    var state by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (state != value) { delay(millis); state = value }
    }
    return state
}

/**
 * A long list of equal-height rows, of which only the ones on screen exist.
 *
 * It behaves like the windowed lists of the prototype (the focused row stays [lead] rows from the
 * top while scrolling) but moves: the rows glide when the window shifts, and a white cursor glides
 * to the focused row. While you hold an arrow the cursor therefore stays put and the list runs
 * under it, which is what makes fast scrolling readable.
 *
 * [cursor] says whether this list has the focus. [overflow] leaves room around the rows for content
 * that draws outside its bounds (the focus ring of a poster).
 */
@Composable
fun SlidingList(
    count: Int,
    focus: Int,
    visible: Int,
    rowHeight: Int,
    modifier: Modifier = Modifier,
    gap: Int = 2,
    lead: Int = 3,
    cursor: Boolean = false,
    cursorRadius: Int = 14,
    overflow: Int = 0,
    onTap: ((index: Int) -> Unit)? = null,
    onDrag: ((index: Int) -> Unit)? = null,
    row: @Composable (index: Int, focused: Boolean) -> Unit,
) {
    val pitch = rowHeight + gap
    val top = windowTop(focus, count, visible, lead)
    val scroll = animateFloatAsState(top.toFloat(), following(Glide), label = "scroll")
    val cursorAt = animateFloatAsState(focus.toFloat(), following(Glide), label = "cursor")
    val cursorAlpha = animateFloatAsState(if (cursor && count > 0) 1f else 0f, tween(FOCUS_MS), label = "cursorAlpha")
    // Recompose only when the window crosses a row, not on every frame of the glide.
    val first by remember { derivedStateOf { floor(scroll.value).toInt() } }
    // Touch (a phone, a tablet): a finger drags the focus along, one row for each row's height travelled.
    val focusNow by rememberUpdatedState(focus)
    val countNow by rememberUpdatedState(count)
    val dragTo by rememberUpdatedState(onDrag)
    val dragging = if (onDrag == null) Modifier else Modifier.pointerInput(Unit) {
        var travelled = 0f
        detectVerticalDragGestures(onDragStart = { travelled = 0f }) { change, dy ->
            change.consume()
            travelled += dy
            val steps = (travelled / pitch.dp.toPx()).toInt()
            if (steps != 0) {
                travelled -= steps * pitch.dp.toPx()
                val target = (focusNow - steps).coerceIn(0, maxOf(0, countNow - 1))
                if (target != focusNow) dragTo?.invoke(target)
            }
        }
    }
    Box(modifier.fillMaxWidth().height((visible * pitch - gap + 2 * overflow).dp).clipToBounds().then(dragging).padding(overflow.dp)) {
        // The cursor: a pane of bright glass with its rim, and a halo in the accent colour (it shows above and below; the list's edges cut its sides).
        val accent = LocalAccent.current
        Box(
            Modifier.fillMaxWidth().height(rowHeight.dp)
                .graphicsLayer {
                    translationY = (cursorAt.value - scroll.value) * pitch.dp.toPx(); alpha = cursorAlpha.value
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                }
                .drawBehind {
                    halo(accent.value, 1f, cursorRadius.dp.toPx(), steps = 5)
                    drawRoundRect(FOCUS_GLASS, cornerRadius = androidx.compose.ui.geometry.CornerRadius(cursorRadius.dp.toPx()))
                    rim(1f, cursorRadius.dp.toPx())
                },
        )
        for (i in maxOf(0, first - 1)..minOf(count - 1, first + visible + 1)) {
            key(i) {
                Box(
                    Modifier.fillMaxWidth().height(rowHeight.dp).offset { IntOffset(0, ((i - scroll.value) * pitch.dp.toPx()).roundToInt()) }
                        .then(if (onTap != null) Modifier.tap { onTap(i) } else Modifier),
                ) {
                    row(i, cursor && i == focus)
                }
            }
        }
    }
}
