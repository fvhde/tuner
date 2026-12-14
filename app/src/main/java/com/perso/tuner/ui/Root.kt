package com.perso.tuner.ui

import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.perso.tuner.player.PlayStatus

/**
 * Works out the background's colours from what is in focus and reports them. It is a composable of its
 * own so that moving the focus recomposes this and nothing else; the colours only follow once the focus
 * has rested a moment, so a held arrow doesn't drag a rainbow behind it.
 */
@Composable
private fun ToneTracker(app: AppState, ownHue: Float, report: (Tones) -> Unit) {
    val fixed = BACKDROP_HUES[app.backdropHue].second
    val (first, second) = settled(app.backdropImages(), 220)
    val a = imageHues(first)
    val b = imageHues(second)
    val tones = when {
        fixed >= 0f -> Tones(fixed)
        // Two pictures (a match's crests): one colour from each. One picture: its two colours.
        second != null -> if (a != null) Tones(a.main, b?.main) else Tones(b?.main ?: ownHue)
        a != null -> Tones(a.main, a.second)
        else -> Tones(ownHue)
    }
    SideEffect { report(tones) }
}

/** The whole UI: placeholder art or live video at the back, the current screen, then the overlays. */
@Composable
fun TunerRoot(app: AppState) {
    val glass = remember { Glass() }
    val watching = app.channel(if (app.screen == Screen.Play) app.play.ch else app.lastCh)
    val ownHue = when (app.screen) {
        Screen.Settings -> 220f
        Screen.Movies -> 30f
        Screen.Search -> 260f
        Screen.Football -> 145f
        Screen.Series -> 280f
        Screen.Setup -> 280f
        else -> watching?.let { hueOf(it.name) } ?: 150f
    }
    // The colours of the background and of the accent: those of what is in focus, unless one colour is chosen in Settings.
    var tones by remember { mutableStateOf(Tones(ownHue)) }
    ToneTracker(app, ownHue) { tones = it }
    val accent = animateColorAsState(vivid(tones.main), tween(480), label = "accent")
    val status = app.player.status
    val videoScreen = app.screen == Screen.Play || app.screen == Screen.Home || app.screen == Screen.Channels || app.screen == Screen.Guide
    // The picture's surface stays in place for as long as the player has something to play, error card or
    // not: a stream that comes back by itself behind the card must find somewhere to draw.
    val video = videoScreen && status != PlayStatus.Idle
    // Blurred frames are only worth grabbing while a panel is actually over the picture.
    val panelsOverVideo = app.screen != Screen.Play || app.play.osd || app.play.sw || app.play.more >= 0 || app.play.pick != null || app.play.scores || app.modal != null || app.num.isNotEmpty() || app.matchPanel != null || app.matchPrompt != null
    // The guide keeps the picture in a small window of its own and sits on the background like a screen without video.
    val windowed = app.screen == Screen.Guide
    SideEffect {
        glass.on = app.glass
        glass.clear = app.glassClear
        // Light glass shows what is behind it much more than the dark pane did, and the copy it shows can be three
        // seconds old: blurred as little as before, a shape from the previous shot stood in the panel like a ghost.
        glass.radius = (if (app.glassClear) intArrayOf(5, 9, 13) else intArrayOf(2, 4, 8))[app.glassBlur.coerceIn(0, 2)]
        glass.videoIsBehind(video && !windowed)
    }

    // One slow clock for everything that moves by itself (the background's drift, the LIVE badges): a
    // dozen steps a second are enough for motion this slow, and cost a fraction of animating every frame.
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(app.motion) {
        while (app.motion) {
            delay(80)
            // It stands still while the remote is in use (see AppState.keysBusy): those frames are the keys'.
            if (app.keysBusy()) continue
            clock.floatValue += .08f
        }
    }
    // The glass's slow fades step on the same ticks, so that one redraw serves both, and pause with them.
    SideEffect {
        glass.clock = if (app.motion) clock else null
        glass.keysBusy = app::keysBusy
    }
    // Behind the small window the menus come first (see SmallPicture.kt).
    SideEffect { app.player.small = app.miniWindow }
    CompositionLocalProvider(LocalGlass provides glass, LocalAccent provides accent, LocalMotion provides (if (app.motion) clock else null)) {
        Box(
            Modifier.fillMaxSize().onGloballyPositioned {
                glass.origin = it.positionInRoot()
                glass.stage = it.size
            },
        ) {
            // No point painting the art under a picture that covers it.
            if (!video || windowed) ArtLayer(tones, app.backdrop)
            if (video) VideoSurface(app.player, frost = app.glass && panelsOverVideo && !windowed && status == PlayStatus.Playing, window = windowed, shape = app.pictureMode()) { app.lastKeyAt }
            // Everything else keeps clear of a phone's camera notch (a TV has none).
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)) {
            if (!app.booted) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                    Ic(Icons.Logo, 54)
                    Tx("Tuner", 30, 800)
                }
                return@Box
            }
            // Screens dissolve into one another with a hint of depth; quick, so it never holds the remote up.
            AnimatedContent(
                targetState = app.screen,
                transitionSpec = { (fadeIn(tween(200)) + scaleIn(tween(240), initialScale = .985f)) togetherWith fadeOut(tween(120)) },
                label = "screen",
            ) { screen ->
                Box(Modifier.fillMaxSize()) {
                    when (screen) {
                        Screen.Home -> HomeScreen(app)
                        Screen.Guide -> GuideScreen(app)
                        Screen.Channels -> ChannelsScreen(app)
                        Screen.Movies -> BrowseScreen(app, isMovies = true)
                        Screen.Series -> BrowseScreen(app, isMovies = false)
                        Screen.MovieDetail -> MovieDetailScreen(app)
                        Screen.SeriesDetail -> SeriesDetailScreen(app)
                        Screen.Football -> FootballScreen(app)
                        Screen.Search -> SearchScreen(app)
                        Screen.Play -> PlayScreen(app)
                        Screen.Settings -> SettingsScreen(app)
                        Screen.Setup -> SetupScreen(app)
                    }
                }
            }

            if (app.docked) Dock(app)

            // Live TV goes on in a corner of the screens that used to stop it; out of the way of what slides in over that corner.
            if (app.miniWindow && !app.miniAside()) MiniPicture(app)

            // The match panel slides in from the right, over the picture or over the hub.
            var lastMatch by remember { mutableStateOf<MatchPanelState?>(null) }
            app.matchPanel?.let { lastMatch = it }
            AnimatedVisibility(
                app.matchPanel != null,
                enter = slideInHorizontally(tween(240)) { it / 4 } + fadeIn(tween(180)),
                exit = slideOutHorizontally(tween(200)) { it / 4 } + fadeOut(tween(160)),
            ) { lastMatch?.let { MatchPanel(app, app.matchPanel ?: it) } }

            // Overlays keep showing their last content while they animate away.
            var lastModal by remember { mutableStateOf<ModalState?>(null) }
            app.modal?.let { lastModal = it }
            AnimatedVisibility(app.modal != null, enter = fadeIn(tween(160)) + scaleIn(tween(200), initialScale = .96f), exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = .98f)) {
                lastModal?.let { SaveDialog(app, app.modal ?: it) }
            }
            var lastDigits by remember { mutableStateOf("") }
            if (app.num.isNotEmpty()) lastDigits = app.num
            AnimatedVisibility(app.num.isNotEmpty(), enter = fadeIn(tween(120)), exit = fadeOut(tween(200))) {
                NumberOverlay(app, app.num.ifEmpty { lastDigits })
            }
            var lastPrompt by remember { mutableStateOf<MatchPrompt?>(null) }
            app.matchPrompt?.let { lastPrompt = it }
            AnimatedVisibility(
                app.matchPrompt != null,
                enter = slideInVertically(tween(220)) { -it } + fadeIn(tween(160)),
                exit = slideOutVertically(tween(220)) { -it } + fadeOut(tween(200)),
            ) { lastPrompt?.let { MatchPromptCard(app, app.matchPrompt ?: it) } }
            var lastToast by remember { mutableStateOf("") }
            if (app.toast.isNotEmpty()) lastToast = app.toast
            AnimatedVisibility(
                app.toast.isNotEmpty(),
                enter = slideInVertically(tween(220)) { -it } + fadeIn(tween(160)),
                exit = slideOutVertically(tween(220)) { -it } + fadeOut(tween(200)),
            ) { Toast(app.toast.ifEmpty { lastToast }) }
            app.prompt?.let { PromptOverlay(app, it) }
            }
        }
    }
}
