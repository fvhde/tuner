package com.perso.tuner

import android.content.Intent
import kotlinx.coroutines.launch
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.perso.tuner.data.Playlist
import com.perso.tuner.data.normalizeServer
import com.perso.tuner.text.tr
import com.perso.tuner.ui.AppState
import com.perso.tuner.ui.Key
import com.perso.tuner.ui.T
import com.perso.tuner.ui.TunerRoot

class MainActivity : ComponentActivity() {
    private lateinit var app: AppState

    /** OK acts on release so that holding it can mean "save to folder" instead. */
    private var okArmed = false
    private var okHeld = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val holder = application as TunerApp
        app = holder.state
        if (!holder.started) {
            holder.started = true
            app.boot(playlistFrom(intent))
        } else if (savedInstanceState == null) {
            playlistFrom(intent)?.let(app::importPlaylist) ?: app.relaunch()
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        // On a phone, the picture and the background run under the camera's notch; the screens keep clear of it (see TunerRoot).
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        app.screenRates = { screenModes().map { it.refreshRate }.distinct().sorted() }
        app.screenRate = { screen()?.refreshRate ?: 0f }

        setContent {
            // The screen stays on while something plays; idle on a menu, the TV may start its screensaver.
            val playing = app.player.status != com.perso.tuner.player.PlayStatus.Idle && !app.player.paused
            androidx.compose.runtime.LaunchedEffect(playing) {
                if (playing) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            // The screen takes the rhythm of what plays, and goes back to its own once nothing has played for
            // a moment (changing channel is not "nothing playing": the screen would blink twice for it).
            val rate = app.player.frameRate
            val idle = app.player.status == com.perso.tuner.player.PlayStatus.Idle
            androidx.compose.runtime.LaunchedEffect(rate, idle, app.matchRate) {
                when {
                    !app.matchRate -> preferMode(0)
                    idle -> { kotlinx.coroutines.delay(2500); preferMode(0) }
                    rate > 0f -> followVideo(rate)
                }
            }
            // The mocks are drawn at 1280×720. Scaling the density instead of every number keeps
            // the UI code in the mock's own units, on a 1080p panel as on a 4K one. A TV is exactly
            // that shape; a screen of another shape (a phone is wider) gets a stage that is wider or
            // taller than the mock, never smaller, and the screens stretch into it.
            BoxWithConstraints(Modifier.fillMaxSize().background(T.Base), contentAlignment = Alignment.Center) {
                val scale = minOf(constraints.maxWidth / 1280f, constraints.maxHeight / 720f)
                CompositionLocalProvider(LocalDensity provides Density(scale, 1f)) {
                    Box(Modifier.fillMaxSize()) { TunerRoot(app) }
                }
            }
        }
    }

    private fun screen(): android.view.Display? =
        if (android.os.Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay

    /** The modes this screen offers at the size it is running at now: they differ only by their refresh rate. */
    private fun screenModes(): List<android.view.Display.Mode> {
        val d = screen() ?: return emptyList()
        val now = d.mode
        return d.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
    }

    /** Asks for the mode whose refresh rate shows video of [rate] pictures a second evenly, when the present one doesn't and the screen has one. */
    private fun followVideo(rate: Float) {
        val now = screen()?.refreshRate ?: return
        val modes = screenModes()
        val wanted = com.perso.tuner.player.refreshRateFor(rate, now, modes.map { it.refreshRate }) ?: return
        modes.firstOrNull { it.refreshRate == wanted }?.let {
            android.util.Log.i("Tuner", "screen: ${now} Hz -> ${it.refreshRate} Hz for video at $rate a second")
            preferMode(it.modeId)
        }
    }

    /** [id] 0 hands the choice of mode back to the system. */
    private fun preferMode(id: Int) {
        if (window.attributes.preferredDisplayModeId == id) return
        window.attributes = window.attributes.apply { preferredDisplayModeId = id }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        playlistFrom(intent)?.let(app::importPlaylist)
    }

    override fun onStart() {
        super.onStart()
        app.onStart()
    }

    override fun onStop() {
        super.onStop()
        app.onStop()
        // A key let go of in another app never reaches this one.
        com.perso.tuner.ui.KeyHold.on = false
    }

    /**
     * Holds an arrow down for a while ("DOWN 3000"), as a remote held down would: the first press, then its
     * repeats at the pace the system gives them. Each is queued on the main thread for its own time, so like
     * real ones they wait behind a frame that runs long.
     */
    private fun holdKey(spec: String) {
        val parts = spec.trim().split(' ')
        val name = parts[0].uppercase()
        // "DOWN" as well as Android's own "DPAD_DOWN".
        val code = listOf("KEYCODE_$name", "KEYCODE_DPAD_$name").map(KeyEvent::keyCodeFromString).firstOrNull { it != KeyEvent.KEYCODE_UNKNOWN } ?: return
        val length = parts.getOrNull(1)?.toLongOrNull() ?: 2_000L
        val main = android.os.Handler(mainLooper)
        val start = android.os.SystemClock.uptimeMillis() + 300
        var at = start
        var n = 0
        while (at < start + length) {
            val time = at
            val count = n
            main.postAtTime({ dispatchKeyEvent(KeyEvent(start, time, KeyEvent.ACTION_DOWN, code, count)) }, time)
            at = if (n == 0) start + android.view.ViewConfiguration.getKeyRepeatTimeout() else at + android.view.ViewConfiguration.getKeyRepeatDelay()
            n++
        }
        // Marked in a system trace, to measure what goes on moving after the key is let go.
        main.postAtTime({
            android.os.Trace.beginSection("test_hold release")
            dispatchKeyEvent(KeyEvent(start, start + length, KeyEvent.ACTION_UP, code, 0))
            android.os.Trace.endSection()
        }, start + length)
    }

    /**
     * Lets a playlist be handed over from a computer instead of typed with the remote:
     *   adb shell am start -n com.perso.tuner/.MainActivity --es server http://host:8080 --es user NAME --es pass SECRET
     *   adb shell am start -n com.perso.tuner/.MainActivity --es m3u http://host/list.m3u [--es epg http://host/guide.xml]
     */
    private fun playlistFrom(intent: Intent?): Playlist? {
        val extras = intent?.extras ?: return null
        // adb shell am start -n com.perso.tuner/.MainActivity --es football_key KEY   (the free API-Football key)
        extras.getString("football_key")?.let { app.setFootballKey(it, extras.getString("football_base")) }
        extras.getString("football_data_key")?.let { app.setFootballDataKey(it) }
        // adb shell am start -n com.perso.tuner/.MainActivity --es guide URL   (a second guide, an XMLTV address; "" removes it)
        extras.getString("guide")?.let { app.setExtraGuide(it) }
        // adb shell am start -n com.perso.tuner/.MainActivity --es test_url http://host/stream.ts [--es test_alt http://host/stream.m3u8]
        // adb shell am start -n com.perso.tuner/.MainActivity --ez test_reminder true   (shows a match reminder now)
        if (extras.getBoolean("test_reminder")) app.testReminder()
        // … --es test_no_decoder video/hevc   (plays as a TV with no decoder of its own for that kind of video would; "none" undoes it)
        extras.getString("test_no_decoder")?.let { app.player.hiddenDecoder = it.takeIf { m -> '/' in m } }
        extras.getString("test_url")?.let { app.playTest(it, extras.getString("test_alt")) }
        // … --es test_hold "DOWN 3000"   (holds an arrow that long: `input keyevent` can't hold a key down)
        extras.getString("test_hold")?.let(::holdKey)
        // … --ez test_reinstall true   (installs this version again the way an update is, compile profile and all)
        if (extras.getBoolean("test_reinstall")) app.scope.launch { app.updater.testReinstall() }
        // … --ez test_archive true   (says in the log, tag TunerArchive, what the provider keeps for catch-up)
        if (extras.getBoolean("test_archive")) app.scope.launch {
            // The provider takes one connection: the channel opened at launch would have it.
            kotlinx.coroutines.delay(3_000)
            app.player.stop()
            kotlinx.coroutines.delay(1_000)
            runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.repo.xtream()?.probeArchive { android.util.Log.i("TunerArchive", it) } } }
                .onFailure { android.util.Log.i("TunerArchive", "failed: ${it.javaClass.simpleName}") }
                // And the programme it found, on screen, to see that it plays.
                .getOrNull()?.let { app.playTest(it, null) }
        }
        // … --ei test_shift 20   (the channel being watched, from that many minutes ago, out of the provider's archive)
        if (extras.containsKey("test_shift")) app.testShift(extras.getInt("test_shift"))
        // … --es test_windows "20:45 20:15 120:30"   (what the archive sends for the channel watched, minutes ago:length, in the log)
        extras.getString("test_windows")?.let { app.testWindows(it) }
        val name = extras.getString("name").orEmpty()
        extras.getString("m3u")?.let { return Playlist(Playlist.M3U, name.ifEmpty { tr("My playlist") }, url = it, epgUrl = extras.getString("epg").orEmpty()) }
        val server = extras.getString("server")?.let(::normalizeServer) ?: return null
        val user = extras.getString("user") ?: return null
        val pass = extras.getString("pass") ?: return null
        return Playlist(Playlist.XTREAM, name.ifEmpty { tr("My provider") }, server = server, user = user, pass = pass)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        val isOk = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER

        if (app.editing) {
            // A text field has the keys. Only the ones that mean "I'm done here" are ours.
            val k = when {
                code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE -> Key.Back
                code == KeyEvent.KEYCODE_DPAD_UP -> Key.Up
                code == KeyEvent.KEYCODE_DPAD_DOWN -> Key.Down
                isOk -> Key.Ok
                else -> return super.dispatchKeyEvent(event)
            }
            if (down && event.repeatCount == 0) app.key(k)
            okArmed = false
            return true
        }

        // A keyboard plugged into the TV (or a phone acting as one) types straight into Search.
        if (app.screen == com.perso.tuner.ui.Screen.Search) {
            val ch = event.unicodeChar.toChar()
            if (ch.isLetterOrDigit() || (ch == ' ' && code == KeyEvent.KEYCODE_SPACE)) {
                if (down) app.typeChar(ch.lowercase())
                return true
            }
            if (code == KeyEvent.KEYCODE_DEL) {
                if (down) app.typeChar("DEL")
                return true
            }
        }

        if (isOk) {
            if (down) {
                if (event.repeatCount == 0) { okArmed = true; okHeld = false }
                else if (okArmed && !okHeld) { okHeld = true; app.key(Key.Menu) }
            } else {
                if (okArmed && !okHeld) app.key(Key.Ok)
                okArmed = false
            }
            return true
        }

        if (code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 || code in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9) {
            val digit = '0' + if (code <= KeyEvent.KEYCODE_9) code - KeyEvent.KEYCODE_0 else code - KeyEvent.KEYCODE_NUMPAD_0
            if (down && event.repeatCount == 0 && !app.digit(digit)) return super.dispatchKeyEvent(event)
            return true
        }

        val k = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> Key.Up
            KeyEvent.KEYCODE_DPAD_DOWN -> Key.Down
            KeyEvent.KEYCODE_DPAD_LEFT -> Key.Left
            KeyEvent.KEYCODE_DPAD_RIGHT -> Key.Right
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> Key.Back
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BOOKMARK -> Key.Menu
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> Key.ChUp
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> Key.ChDown
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> Key.PlayPause
            else -> return super.dispatchKeyEvent(event)
        }
        // Back and the channel keys act once per press; the arrows repeat while held.
        val repeats = k == Key.Up || k == Key.Down || k == Key.Left || k == Key.Right
        // Held from its first repeat to its release: what follows the focus jumps meanwhile (see KeyHold).
        val held = down && repeats && event.repeatCount > 0
        if (com.perso.tuner.ui.KeyHold.on != held) com.perso.tuner.ui.KeyHold.on = held
        if (down) {
            if (event.repeatCount == 0 || repeats) {
                if (!app.key(k) && k == Key.Back) finish()
            }
        }
        return true
    }
}
