package com.perso.tuner.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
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
import com.perso.tuner.text.plural
import com.perso.tuner.text.tr
import com.perso.tuner.text.trc

// ------------------------------------------------------------------ Settings

@Composable
fun SettingsScreen(app: AppState) {
    val st = app.settings
    TopNav(app, if (st.z == "nav") st.nav else -1)
    Column(
        Modifier.padding(start = 20.dp, top = 92.dp, bottom = 20.dp).width(300.dp).fillMaxHeight().panel().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SET_CATEGORIES.forEachIndexed { i, cat ->
            val focused = st.z == "cat" && st.cat == i
            Tint(focused) {
                Row(
                    Modifier.fillMaxWidth().tap { app.tapSettingsCategory(i) }.glow(focused, 12).accentPill(st.cat == i, 12).round(12, fill(focused, if (st.cat == i) white(.10f) else Color.Transparent)).padding(horizontal = 14.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Ic(cat.icon, 20)
                    Tx(tr(cat.name), 17, 700)
                }
            }
        }
    }
    val rows = app.settingsRows(st.cat)
    Column(
        Modifier.padding(start = 336.dp, top = 92.dp, end = 20.dp, bottom = 20.dp).fillMaxSize().panel().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // The small window reaches down into this corner: the count of rows keeps clear of it.
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = (8 + if (app.miniWindow && app.miniSpot() == MiniSpot.Bar) miniWidth(app) + 2 * MINI_RIM else 0).dp, top = 4.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Tx(tr(SET_CATEGORIES[st.cat].name), 22, 800, modifier = Modifier.weight(1f))
            if (rows.size > SETTINGS_ROWS) Tx(tr("%d of %d", (st.i + 1).coerceAtMost(rows.size), rows.size), 15, color = text(.8f))
        }
        key(st.cat) {
          SlidingList(
              rows.size, st.i, SETTINGS_ROWS, 74, gap = 4, cursor = st.z == "rows",
              onTap = { i -> app.touch(false, press = true) { app.settings = st.copy(z = "rows", i = i) } }, onDrag = { app.settings = st.copy(z = "rows", i = it) },
          ) { i, focused ->
            val r = rows[i]
            Tint(focused) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Tx(r.label, 17, 700)
                        if (r.desc.isNotEmpty()) Tx(r.desc, 15, color = LocalSub.current)
                    }
                    when (r.kind) {
                        "toggle" -> Toggle(r.on, focused)
                        "action" -> Ic(Icons.ChevronRight, 22)
                        "value" -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Tx(r.value, 17, 700)
                            Ic(Icons.ChevronRight, 22)
                        }
                        else -> Tx(r.value, 17, 700)
                    }
                }
            }
          }
        }
    }
}

@Composable
private fun Toggle(on: Boolean, focused: Boolean) {
    val track by animateColorAsState(if (on) Color.White else white(if (focused) .34f else .22f), tween(FOCUS_MS), label = "track")
    val knob by animateColorAsState(if (on) T.Ink else Color.White, tween(FOCUS_MS), label = "knob")
    val x by animateDpAsState(if (on) 24.dp else 4.dp, tween(160), label = "knobX")
    Box(Modifier.size(48.dp, 28.dp).round(14, track)) {
        Box(Modifier.offset(x = x, y = 4.dp).size(20.dp).clip(CircleShape).background(knob))
    }
}

// ------------------------------------------------------------------ Search

@Composable
fun SearchScreen(app: AppState) {
    val q = app.search
    // Channels, movies and series first, then the programmes found in the guide, which arrive a little later.
    val results = app.programmes.results()
    val inGuide = app.programmes.searching
    TopNav(app, if (q.z == "nav") q.nav else -1)
    Column(
        Modifier.padding(start = 20.dp, top = 92.dp, bottom = 20.dp).width(420.dp).fillMaxHeight().panel().padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp).round(16, white(.1f)).padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Ic(Icons.Search, 22, text(.75f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tx(q.q, 22, 700)
                Box(Modifier.padding(start = 3.dp).width(2.dp).height(26.dp).background(Color.White))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (r in 0 until 6) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (c in 0 until 6) {
                        val i = r * 6 + c
                        val focused = q.z == "kb" && q.i == i
                        Box(Modifier.weight(1f).height(44.dp).tap { app.touch(false, press = true) { app.search = q.copy(z = "kb", i = i) } }.glow(focused, 12).round(12, fill(focused, white(.08f))), contentAlignment = Alignment.Center) {
                            Tx(SEARCH_KEYS[i].toString(), 18, 700, onFill(focused))
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(tr("Space") to Icons.Space, tr("Delete") to Icons.Backspace, tr("Clear") to Icons.Close).forEachIndexed { j, (label, icon) ->
                    val focused = q.z == "kb" && q.i == 36 + j
                    Tint(focused) {
                        Row(
                            Modifier.weight(1f).height(44.dp).tap { app.touch(false, press = true) { app.search = q.copy(z = "kb", i = 36 + j) } }.glow(focused, 12).round(12, fill(focused, white(.08f))),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Ic(icon, 18)
                            Tx(label, 16, 700)
                        }
                    }
                }
            }
        }
        Box(Modifier.weight(1f))
        Tx(tr("You can also type on a keyboard. ▶ moves to the results."), 15, color = text(.8f), maxLines = 2, lineHeight = 1.4f)
    }
    Column(
        Modifier.padding(start = 456.dp, top = 92.dp, end = 20.dp, bottom = 20.dp).fillMaxSize().panel().padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Tx(if (q.q.isBlank()) tr("Search") else tr("Results for “%s”", q.q.trim()), 20, 800, modifier = Modifier.weight(1f))
            // Reading the guide takes a moment (and a download, the first time): say so while it lasts.
            val downloading = inGuide == 2
            if (inGuide != 0) Tx(tr(if (downloading) "Loading the guide…" else "Searching the guide…"), 15, color = text(.8f))
        }
        // With nothing to list, the list (which keeps its full height) would push the message out of sight.
        if (results.isNotEmpty()) SlidingList(
            results.size, q.r, SEARCH_ROWS, 50, gap = 8, lead = 4, cursor = q.z == "res",
            onTap = { i -> app.touch(false, press = true) { app.search = q.copy(z = "res", r = i) } }, onDrag = { app.search = q.copy(z = "res", r = it) },
        ) { i, focused ->
            val r = results[i]
            Tint(focused) {
                Row(
                    Modifier.fillMaxSize().round(14, white(.05f)).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tx(r.tag, 14, 800, LocalSub.current, Modifier.width(84.dp), spacing = .04f)
                    Tx(r.title, 18, 700, modifier = Modifier.weight(1f))
                    Tx(r.sub, 16, color = LocalSub.current)
                }
            }
        }
        // "Nothing matches" waits for the guide to have been searched too.
        val short = q.q.trim().length < 2
        if (results.isEmpty() && (short || inGuide == 0)) {
            Tx(
                tr(if (short) "Type the name of a channel, a programme, a movie or a series." else "Nothing matches. Try a channel name or a title."),
                17, color = text(.85f), modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            )
        }
    }
}

// ------------------------------------------------------------------ Setup

@Composable
fun SetupScreen(app: AppState) {
    val u = app.setup
    when (u.step) {
        1 -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Ic(Icons.Logo, 42)
                Tx(tr("Add a playlist"), 34, 800, spacing = -.02f)
                Tx(tr("Step 1 of 3 · How does your provider deliver channels?"), 18, color = text(.85f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                SETUP_TYPES.forEachIndexed { i, t ->
                    val focused = u.type == i
                    Tint(focused) {
                        Column(
                            Modifier.tap { app.touch(focused, press = true) { app.setup = u.copy(type = i) } }.scale(1f + .04f * focusFraction(focused)).glow(focused, 24).width(290.dp).height(210.dp).panel(24).focusFill(focused).padding(26.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Ic(t.icon, 34)
                            Tx(t.name, 22, 800)
                            Tx(t.desc, 16, color = LocalSub.current, maxLines = 4, lineHeight = 1.5f)
                        }
                    }
                }
            }
            Tx(tr("Tuner plays channels from a provider you already use. It comes with no content of its own."), 15, color = text(.8f))
        }
        2 -> { SetupForm(app); if (u.editing) EditOverlay(app) }
        else -> SetupSync(app)
    }
}

@Composable
private fun SetupForm(app: AppState) {
    val u = app.setup
    val type = SETUP_TYPES[u.type]
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(Modifier.width(1000.dp).panel(28)) {
            Column(Modifier.weight(1f).padding(32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Tx(tr("Step 2 of 3 · %s", type.name), 16, color = text(.85f))
                    Tx(tr("Provider details"), 26, 800)
                }
                type.fields.forEachIndexed { i, f ->
                    val focused = u.i == i
                    val value = u.values.getOrElse(i) { "" }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Tx(f.label, 15, 700, text(.85f))
                        Box(Modifier.fillMaxWidth().height(50.dp).tap { app.touch(focused, press = true) { app.setup = u.copy(i = i) } }.glow(focused, 14).round(14, fill(focused, white(.08f))).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                            val shown = if (f.secret) "•".repeat(value.length) else value
                            Tx(shown.ifEmpty { f.hint }, 17, color = if (shown.isEmpty()) text(if (focused) .65f else .5f) else T.Text)
                        }
                    }
                }
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val onButtons = u.i == type.fields.size
                    fun button(b: Int): () -> Unit = { app.touch(false, press = true) { app.setup = u.copy(i = type.fields.size, bi = b) } }
                    PillButton(tr("Back"), onButtons && u.bi == 0, idle = white(.12f), padH = 28, bordered = false, onTap = button(0))
                    PillButton(tr("Connect"), onButtons && u.bi == 1, idle = white(.12f), padH = 28, bordered = false, onTap = button(1))
                    if (u.error != null) Tx(u.error, 15, 700, T.Warn, Modifier.padding(start = 8.dp).weight(1f), maxLines = 2)
                }
            }
            Column(
                Modifier.width(340.dp).height(470.dp).background(white(.05f)).padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Tx(tr("Typing on a TV"), 18, 800)
                Tx(tr("Press OK on a field to edit it. The keyboard's ↵ key moves on to the next field."), 16, color = text(.85f), maxLines = 5, lineHeight = 1.5f)
                Tx(tr("Easier: open the Google TV app on your phone, tap Remote, and type with the phone keyboard while a field is being edited."), 16, color = text(.85f), maxLines = 6, lineHeight = 1.5f)
                Tx(tr("Your login is stored encrypted on this TV and only ever sent to your provider."), 15, color = text(.7f), maxLines = 4, lineHeight = 1.5f)
            }
        }
    }
}

/**
 * The TV keyboard covers the bottom half of the screen, so the field being edited is shown
 * on its own in the top half, over the dimmed form.
 */
@Composable
private fun EditOverlay(app: AppState) {
    val u = app.setup
    val type = SETUP_TYPES[u.type]
    val field = type.fields.getOrNull(u.i) ?: return
    Box(Modifier.fillMaxSize().tap { app.endEdit() }.background(Color(0xFF06080C).copy(alpha = .8f)), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.padding(top = 70.dp).width(820.dp).tap { }.solidPanel(28).padding(32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Tx(tr("%s · %d of %d", type.name, u.i + 1, type.fields.size), 16, color = text(.85f))
            Tx(field.label, 26, 800)
            Box(Modifier.fillMaxWidth().height(60.dp).round(14, Color.White).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
                // Keyed on the field so that moving to the next one starts a fresh editor.
                androidx.compose.runtime.key(u.i) {
                    FieldEditor(app, u.i, u.values.getOrElse(u.i) { "" }, field, last = u.i == type.fields.size - 1)
                }
            }
            Tx(tr("↵ on the keyboard for the next field · Back when you are done"), 15, color = text(.8f))
        }
    }
}

/** The real text field, only in the tree while a field is being edited so the remote keeps driving everything else. */
@Composable
private fun FieldEditor(app: AppState, index: Int, initial: String, field: SetupField, last: Boolean) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        requester.requestFocus()
        keyboard?.show()
    }
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    BasicTextField(
        value = value,
        onValueChange = { value = it; app.setField(index, it.text) },
        modifier = Modifier.fillMaxWidth().focusRequester(requester),
        singleLine = true,
        textStyle = TextStyle(color = T.Ink, fontSize = 22.sp, fontFamily = Manrope, fontWeight = FontWeight(600)),
        cursorBrush = SolidColor(T.Ink),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = if (field.secret) KeyboardType.Password else if (index == 0) KeyboardType.Text else KeyboardType.Uri,
            imeAction = if (last) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onAny = { app.nextField() }),
    )
}

@Composable
private fun SetupSync(app: AppState) {
    val s = app.repo.sync
    val name = app.setup.values.firstOrNull()?.ifBlank { null } ?: tr("your playlist")
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(540.dp).panel(28, T.Surface, white(.16f)).padding(32.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Tx(if (s.error != null) tr("Couldn't set up %s", name) else tr("Setting up %s", name), 26, 800)
                Tx(s.error ?: tr("You can start watching once channels are loaded."), 16, color = if (s.error != null) T.Warn else text(.85f), maxLines = 4, lineHeight = 1.4f)
            }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SyncRow(tr("Connected to provider"), "", s.connected)
                SyncRow(tr("Folders"), s.folders?.toString() ?: "…", s.folders != null)
                SyncRow(tr("Channels"), s.channels?.toString() ?: "…", s.channels != null)
                SyncRow(tr("Guide (EPG)"), if (s.done) tr("loads per folder") else "…", s.done)
                if (app.setup.type == 1) {
                    val v = app.repo.vodSync
                    val loaded = s.done && !v.running && v.error == null
                    SyncRow(
                        tr("Movies & series"),
                        when {
                            !s.done -> "…"
                            v.error != null -> tr("couldn't be loaded")
                            v.running -> listOfNotNull(v.movies?.toString(), tr("loading in the background")).joinToString(" · ")
                            else -> "${app.repo.vod.movies} · ${app.repo.vod.series}"
                        },
                        loaded,
                    )
                }
            }
            val fraction = when {
                s.done -> 1f
                s.channels != null -> .9f
                s.folders != null -> .45f
                s.connected -> .2f
                else -> .05f
            }
            Bar(fraction, 6, white(.2f), if (s.error != null) T.Warn else null, modifier = Modifier.fillMaxWidth())
            Row {
                when {
                    s.error != null -> PillButton(tr("Back to details"), true, Icons.ChevronLeft, bordered = false, onTap = { app.key(Key.Ok) })
                    s.done -> PillButton(tr("Start watching"), true, Icons.Play, bordered = false, onTap = { app.key(Key.Ok) })
                    else -> PillButton(tr("Loading…"), false, Icons.Sync, idle = white(.12f), bordered = false)
                }
            }
        }
    }
}

@Composable
private fun SyncRow(label: String, value: String, done: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Ic(if (done) Icons.CheckCircle else Icons.Sync, 24, text(if (done) 1f else .75f))
        Tx(label, 17, 700, text(if (done) 1f else .75f), Modifier.weight(1f))
        Tx(value, 16, color = text(if (done) 1f else .75f))
    }
}

// ------------------------------------------------------------------ Overlays

@Composable
fun SaveDialog(app: AppState, m: ModalState) {
    val favs = app.repo.favs
    Box(Modifier.fillMaxSize().tap { app.key(Key.Back) }.background(Color(0xFF06080C).copy(alpha = .55f)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(480.dp).tap { }.then(if (app.screen == Screen.Play) Modifier.panel(28, T.Surface, white(.18f)) else Modifier.solidPanel(28)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Tx(tr("Save to folder"), 22, 800)
                Tx(tr("%s · can be in several folders", m.label), 16, color = text(.85f))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val top = windowTop(m.i, favs.size + 1, 7)
                for (i in top until minOf(favs.size + 1, top + 7)) {
                    val focused = m.i == i
                    val f = favs.getOrNull(i)
                    Tint(focused) {
                        Row(
                            Modifier.fillMaxWidth().tap { app.touch(false, press = true) { app.modal = m.copy(i = i) } }
                                .then(if (f == null && !focused) Modifier.panel(14, Color.Transparent, white(.3f)) else Modifier.glow(focused, 14).round(14, fill(focused)))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (f != null) {
                                val on = m.key in f.keys
                                Ic(if (on) Icons.BoxChecked else Icons.Box, 24)
                                Column(Modifier.weight(1f)) {
                                    Tx(f.name, 17, 700)
                                    val n = f.keys.size
                                    Tx(folderSummary(f.keys), 15, color = LocalSub.current)
                                }
                            } else {
                                Ic(Icons.FolderAdd, 24)
                                Column(Modifier.weight(1f)) {
                                    Tx(tr("New folder"), 17, 700)
                                    Tx(tr("Creates a folder with this in it"), 15, color = LocalSub.current)
                                }
                            }
                        }
                    }
                }
            }
            Tx(tr("OK toggles · Back closes"), 15, color = text(.8f), modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

/** "3 channels · 2 movies · 1 series" */
fun folderSummary(keys: List<String>): String {
    fun count(prefix: String) = keys.count { it.startsWith(prefix) }.takeIf { it > 0 }
    return listOfNotNull(
        count("c:")?.let { plural(it, "%d channel", "%d channels") },
        count("m:")?.let { plural(it, "%d movie", "%d movies") },
        // "1 series", "3 series": one word in English, two in French.
        count("s:")?.let { if (it == 1) trc("one", "%d series", it) else tr("%d series", it) },
    ).joinToString(" · ").ifEmpty { tr("Empty") }
}

@Composable
fun NumberOverlay(app: AppState, digits: String) {
    Box(Modifier.fillMaxSize().padding(top = 24.dp, end = 32.dp), contentAlignment = Alignment.TopEnd) {
        Column(Modifier.width(260.dp).panel(20, T.Surface, white(.18f)).padding(horizontal = 22.dp, vertical = 14.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row {
                Tx(digits, 40, 800, spacing = .08f)
                Tx("_", 40, 800, text(.4f))
            }
            Tx(app.numName, 16, color = text(.88f))
        }
    }
}

@Composable
fun Toast(message: String) {
    Box(Modifier.fillMaxSize().padding(top = 24.dp), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.round(999, Color(0xFFFAFBFD).copy(alpha = .95f)).padding(horizontal = 22.dp, vertical = 12.dp)) {
            Tx(message, 17, 800, T.Ink, align = TextAlign.Center)
        }
    }
}
