package com.perso.tuner.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.perso.tuner.BuildConfig
import android.util.Log
import com.perso.tuner.data.AppRelease
import com.perso.tuner.data.Catchup
import com.perso.tuner.data.CatchupUrl
import com.perso.tuner.data.Category
import com.perso.tuner.data.Channel
import com.perso.tuner.data.LIVE
import com.perso.tuner.data.SERIES
import com.perso.tuner.data.UserFolder
import com.perso.tuner.data.VOD
import com.perso.tuner.data.Epg
import com.perso.tuner.data.Fixture
import com.perso.tuner.data.FolderRef
import com.perso.tuner.data.Football
import com.perso.tuner.data.NATIONAL_IDS
import com.perso.tuner.data.NATIONAL_TABLES
import com.perso.tuner.data.TABLE_COMPETITIONS
import com.perso.tuner.data.Playlist
import com.perso.tuner.data.Sniff
import com.perso.tuner.data.guideName
import com.perso.tuner.data.Prog
import com.perso.tuner.data.Reminder
import com.perso.tuner.data.decodeReminders
import com.perso.tuner.data.encodeReminders
import com.perso.tuner.data.reminderDue
import com.perso.tuner.data.Repo
import com.perso.tuner.data.UpdateState
import com.perso.tuner.data.Updater
import com.perso.tuner.data.normalizeServer
import com.perso.tuner.data.at
import com.perso.tuner.data.looksLikeFootball
import com.perso.tuner.data.label
import com.perso.tuner.data.teamName
import com.perso.tuner.player.PlayStatus
import com.perso.tuner.player.TunerPlayer
import com.perso.tuner.text.Lang
import com.perso.tuner.text.plural
import com.perso.tuner.text.tr
import com.perso.tuner.text.trc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Screen { Home, Guide, Channels, Movies, Series, MovieDetail, SeriesDetail, Football, Search, Play, Settings, Setup }
enum class Key { Up, Down, Left, Right, Ok, Back, Menu, ChUp, ChDown, PlayPause }

data class FolderEntry(val ref: FolderRef, val name: String, val count: Int)

data class HomeState(val z: String = "hero", val i: Int = 0, val nav: Int = 0)
/**
 * [z]: "grid", "folders" (the folder panel) or "eve" (the "Tonight" line at the top of that panel).
 * [sent]: what sent the grid to another time than now, "eve" for "Tonight" and "find" for a programme
 * found in Search; empty when the viewer scrolled there, and again once the grid is back at now.
 */
data class GuideState(val folder: FolderRef = FolderRef.All, val r: Int = 0, val t: Long = 0, val win: Long = 0, val z: String = "grid", val fi: Int = 0, val sent: String = "")
data class ChannelsState(val z: String = "list", val tree: Int = 0, val i: Int = 0)
data class PlayState(
    val ch: String? = null,
    val folder: FolderRef = FolderRef.All,
    val btn: Int = 1,
    val osd: Boolean = true,
    val sw: Boolean = false,
    val swFolder: FolderRef = FolderRef.All,
    val swI: Int = 0,
    /** The switcher shows the channels watched last instead of a folder. */
    val swRecent: Boolean = false,
    val ei: Int = 0,
    val alt: Boolean = false,
    /** Set while a movie or an episode is playing; null for live TV. */
    val vod: VodPlay? = null,
    /** On demand only: the focus is on the progress bar (◀ ▶ scrub) rather than on the buttons. */
    val bar: Boolean = false,
    /** The line in focus of the "More" panel (sound delay, playback info, other scores); -1 while it is closed. */
    val more: Int = -1,
    /** The strip of the other matches' scores is up, on its page [scoresPage]. */
    val scores: Boolean = false,
    val scoresPage: Int = 0,
    /** The list of sound tracks ("aud") or of subtitles ("sub") is up, with the focus on its line [pickI]; null while neither is. */
    val pick: String? = null,
    val pickI: Int = 0,
    /** Set while the channel plays a past programme from the provider's archive (catch-up); null for live. */
    val shift: Shift? = null,
)

/**
 * A past programme of the channel being played (catch-up, see data/Catchup.kt): asked for from [from] (the moment, to
 * the minute), the programme on then being [start] to [end], [title]. What plays is [from] plus the player's position.
 */
data class Shift(val from: Long, val start: Long, val end: Long, val title: String)

/** One line of the player's "More" panel. [adjust]: ◀ ▶ change its value. */
data class MoreRow(val icon: ImageVector, val label: String, val value: String, val hint: String, val act: String, val adjust: Boolean = false)

const val SCORES_PER_PAGE = 8

/**
 * The shapes a picture can be given: as the stream declares it; enlarged until it fills the screen (what
 * sticks out is cut: the sides of an old 4:3 programme, the bars of a film file wider than the screen);
 * enlarged by a third, for a wide film a channel broadcasts with its black bars inside the picture; or
 * held to one of the two TV shapes, for a channel whose stream declares the wrong one and shows everybody
 * too thin or too wide.
 */
val PICTURE_MODES = listOf("As sent", "Fill the screen", "Zoom", "16:9", "4:3")

/**
 * [page]: a page inside a section (Settings › Folders has one per folder of the viewer's, "u:<id>", and one per kind
 * of provider folder, LIVE, VOD and SERIES); "" for the section itself. [back] is the row the page was opened from.
 * [sure]: the folder whose "Delete" has been pressed once, waiting for the second press.
 */
data class SettingsState(val z: String = "cat", val nav: Int = 0, val cat: Int = 0, val i: Int = 0, val page: String = "", val back: Int = 0, val sure: Long = 0)
data class SetupState(
    val step: Int = 1,
    val type: Int = 1,
    val i: Int = 0,
    val bi: Int = 1,
    val editing: Boolean = false,
    val values: List<String> = emptyList(),
    val error: String? = null,
)

data class SearchState(val z: String = "kb", val nav: Int = 0, val i: Int = 0, val q: String = "", val r: Int = 0)
data class SearchResult(val tag: String, val title: String, val sub: String, val go: () -> Unit)

const val SEARCH_KEYS = "abcdefghijklmnopqrstuvwxyz1234567890"
const val SEARCH_ROWS = 9

/**
 * [tab]: matches, tables or scorers. [comp] and [row] are the competition and the line in the last two.
 * [side]: the line of the focused match's own menu (its channels, its details, its reminder) when [z] is "side";
 * -1 is the heading above them, where [team] (0 or 1) is the club that OK follows or stops following.
 */
data class FootballState(val z: String = "list", val nav: Int = 0, val i: Int = 0, val tab: Int = 0, val comp: Int = 0, val row: Int = 0, val side: Int = 0, val team: Int = 0, val club: Int = 0, val cr: Int = 0, val cc: Int = 0, val live: Boolean = false)

/** The picture Home shows while nothing plays: a match of the followed clubs, or a poster. */
data class HomeArt(val match: Fixture? = null, val poster: String? = null)

/** The reminder on screen: [fixture] is about to start (or has), [channel] shows it, and it appeared at [at]. */
data class MatchPrompt(val fixture: Fixture, val channel: Channel?, val at: Long)

val HUB_TABS = listOf("Matches", "Tables", "Top scorers", "My teams")

/** One line of a followed club's page: a heading, or one of its matches with how it ended for the club ('W', 'D', 'L'; null when not played yet). */
sealed interface ClubLine {
    data class Head(val title: String) : ClubLine
    data class Match(val line: com.perso.tuner.data.ScoreLine, val result: Char?) : ClubLine
}
/** [head]: the focus is on the match itself (◀ ▶ go to the other matches) rather than on its tabs. */
data class MatchPanelState(val id: Int, val tab: Int = 0, val scroll: Int = 0, val head: Boolean = false)

/** One line of the football hub: a day heading or a match. */
sealed interface HubLine {
    data class Head(val title: String) : HubLine
    data class Match(val fixture: Fixture) : HubLine
}

/** A single text field asked over whatever is on screen (the football key, for one). */
data class Prompt(val title: String, val label: String, val value: String, val hint: String, val onDone: (String) -> Unit)

val FOOTBALL_DELAYS = listOf(0, 15, 30, 45, 60, 90, 120)
val MATCH_TABS = listOf("Summary", "Stats", "Line-ups", "Players", "Form")

data class ModalState(val key: String, val label: String, val i: Int = 0)

data class OsdButton(val icon: ImageVector, val label: String, val act: String)
data class ErrorRow(val icon: ImageVector, val label: String, val hint: String, val act: String)
data class SetRow(
    val label: String,
    val desc: String,
    val kind: String,
    val value: String = "",
    val on: Boolean = false,
    val act: () -> Unit = {},
)

data class SetCategory(val name: String, val icon: ImageVector)
data class SetupField(val label: String, val hint: String, val secret: Boolean = false)
data class SetupType(val icon: ImageVector, val name: String, val desc: String, val fields: List<SetupField>)

/** One cell of the guide grid. [none] marks the stand-in shown for a channel without guide data. */
data class GuideCell(val prog: Prog, val none: Boolean = false)

/** Built each time it is asked for: its texts follow the interface's language. */
val SETUP_TYPES get() = listOf(
    SetupType(
        Icons.Link, tr("M3U playlist"), tr("Paste a playlist URL. Add an XMLTV link for the guide."),
        listOf(SetupField(tr("Playlist name"), tr("My playlist")), SetupField(tr("Playlist URL"), "http://…"), SetupField(tr("Guide (XMLTV) URL · optional"), "http://…")),
    ),
    SetupType(
        Icons.Key, "Xtream Codes", tr("Server, username and password from your provider. Guide included."),
        listOf(SetupField(tr("Playlist name"), tr("My provider")), SetupField(tr("Server URL"), "http://host:port"), SetupField(tr("Username"), ""), SetupField(tr("Password"), "", secret = true)),
    ),
)

/** The screens that used to stop live TV and keep it now in a small window (see [AppState.miniWindow]). */
val MINI_SCREENS = setOf(Screen.Football, Screen.Movies, Screen.Series, Screen.MovieDetail, Screen.SeriesDetail, Screen.Search, Screen.Settings)

val SET_CATEGORIES = listOf(
    SetCategory("Playlist", Icons.Library),
    SetCategory("Folders", Icons.Folder),
    SetCategory("Playback", Icons.PlayCircle),
    SetCategory("Football", Icons.Football),
    SetCategory("Appearance", Icons.Palette),
    SetCategory("About", Icons.Info),
)

/** "50", "59.94": a refresh rate without the decimals it doesn't need. */
fun hz(rate: Float): String = if (kotlin.math.abs(rate - Math.round(rate)) < 0.01f) Math.round(rate).toString() else "%.2f".format(java.util.Locale.US, rate)

val LANGUAGES = listOf("fr", "en", "es", "de", "it", "pt", "ar")
fun languageName(code: String): String = java.util.Locale(code).let { it.getDisplayLanguage(it) }.replaceFirstChar { c -> c.uppercase() }

const val MINUTE = 60_000L

/** The log tag of catch-up: what was asked of the archive, and how it went (never an address: they hold the login). */
private const val CATCHUP_TAG = "TunerCatchup"
const val GUIDE_WINDOW = 150 * MINUTE
const val GUIDE_ROWS = 7
const val CHANNEL_ROWS = 8
const val SWITCHER_ROWS = 7
const val RECENT_COUNT = 5
const val TREE_ROWS = 16
const val SETTINGS_ROWS = 6

/** How long after a key the things that move by themselves wait before moving again (see [AppState.keysBusy]). */
const val KEYS_REST = 1_000L

/** First visible index of a list that keeps the focused row [lead] rows from the top while scrolling. */
fun windowTop(focus: Int, total: Int, visible: Int, lead: Int = 3): Int = (focus - lead).coerceIn(0, maxOf(0, total - visible))

/**
 * All navigation and focus logic, driven by remote keys. It mirrors the state machine of the HTML
 * prototype: every screen keeps a "zone" and an index, and the composables only draw that state.
 * Nothing here relies on Compose focus, which keeps long lists cheap and focus memory trivial.
 */
class AppState(val repo: Repo, val epg: Epg, val player: TunerPlayer, val football: Football, val updater: Updater, internal val scope: CoroutineScope) {
    val vod = Vod(this)
    val programmes = Programmes(this)

    /** The top navigation. Movies and Series only show up when the playlist has some. */
    val nav: List<Pair<String, Screen>> by derivedStateOf {
        buildList {
            add(tr("Home") to Screen.Home); add(tr("Football") to Screen.Football); add(tr("Channels") to Screen.Channels)
            if (repo.vod.movies > 0) add(tr("Movies") to Screen.Movies)
            if (repo.vod.series > 0) add(tr("Series") to Screen.Series)
            add(tr("Guide") to Screen.Guide)
            add(tr("Search") to Screen.Search)
            add(tr("Settings") to Screen.Settings)
            // The small window, last of the bar: OK on it brings the picture back full screen.
            if (miniWindow) add(tr("Picture") to Screen.Play)
        }
    }

    /**
     * True while a live channel goes on in a small window: on one of [MINI_SCREENS], with the setting on and
     * something playing. Starting a film or an episode takes the connection, and the window with it.
     */
    val miniWindow: Boolean get() = miniOn && screen in MINI_SCREENS && play.vod == null && play.ch != null && player.status != PlayStatus.Idle

    /** Where the small window sits on this screen: a corner the screen leaves free (see [MiniPicture]). */
    fun miniSpot(): MiniSpot = when {
        // A series' episodes fill the right of its page.
        screen == Screen.SeriesDetail -> MiniSpot.BottomStart
        screen == Screen.MovieDetail -> MiniSpot.TopEnd
        // Large is too wide for the bar: it stays in the bottom corner, over the screen.
        miniSize >= 2 -> MiniSpot.BottomEnd
        // The lists of films and series fold their bar away: the window waits under the posters, and joins the bar when it comes down.
        screen == Screen.Movies || screen == Screen.Series -> if (dock != null) MiniSpot.Bar else MiniSpot.BottomEnd
        else -> MiniSpot.Bar
    }

    /** The window steps aside (the sound goes on) for what slides in over its corner: the match panel, a match's own menu in Football. */
    fun miniAside(): Boolean = matchPanel != null || (screen == Screen.Football && foot.z == "side")

    /** The window has the focus: it is the entry of the top bar the screen's focus is on. */
    fun miniFocused(): Boolean {
        val i = nav.indexOfFirst { it.second == Screen.Play }
        if (i < 0) return false
        return when (screen) {
            Screen.Football -> foot.z == "nav" && foot.nav == i
            Screen.Search -> search.z == "nav" && search.nav == i
            Screen.Settings -> settings.z == "nav" && settings.nav == i
            else -> dock == i
        }
    }

    /** Back to the picture the small window shows, full screen with its bar; Back returns here. */
    fun openPicture() {
        if (!miniWindow) return
        matchPanel = null
        dock = null
        go(Screen.Play)
        play = play.copy(osd = true, btn = homeButton(), sw = false, more = -1, pick = null, scores = false)
        armOsd()
    }

    /** Hold OK on the small window: the channel stops, and the screen stays as it is. */
    private fun closePicture() {
        streamJob?.cancel()
        player.stop()
        listening = false
    }

    /** The live channel has been watched full screen since it started: the small window then plays it with the sound. */
    private var listening = false
    private fun navIndex(s: Screen) = nav.indexOfFirst { it.second == s }.coerceAtLeast(0)

    var booted by mutableStateOf(false)
        private set
    var screen by mutableStateOf(Screen.Home)
        private set
    private var hist = emptyList<Screen>()

    var now by mutableLongStateOf(System.currentTimeMillis())
        private set

    /**
     * Brings [now] up to date for a key, when it is more than a few seconds old (it moves on by itself every 15).
     * Not at every key: everything on screen that shows a time or a "live" badge is drawn again when it changes,
     * and set at every key it rebuilt every card of the football hub and every row of the guide at each step.
     * Nothing shown is finer than the minute.
     */
    private fun freshNow(t: Long) {
        if (t - now >= 5_000) now = t
    }
    var home by mutableStateOf(HomeState())
        internal set
    var guide by mutableStateOf(GuideState())
        internal set
    var ch by mutableStateOf(ChannelsState())
        internal set
    var play by mutableStateOf(PlayState())
        internal set
    var settings by mutableStateOf(SettingsState())
        internal set
    var setup by mutableStateOf(SetupState())
        internal set
    var search by mutableStateOf(SearchState())
        internal set
    var searchResults by mutableStateOf(emptyList<SearchResult>())
        private set
    private var searchJob: Job? = null
    var modal by mutableStateOf<ModalState?>(null)
        internal set
    var toast by mutableStateOf("")
        private set
    var num by mutableStateOf("")
        private set
    var lastCh by mutableStateOf<String?>(null)
        private set
    var showClock by mutableStateOf(true)

    /** The viewer's folders kept off Home (Settings › Folders › a folder › Show on Home). */
    var offHome by mutableStateOf(emptySet<Long>())

    /** Settings › Playback: live TV goes on in a small window on the screens that used to stop it (see [miniWindow]). */
    var miniOn by mutableStateOf(true)

    /** And its size: 0 small, 1 medium, 2 large (see [miniWidth]). */
    var miniSize by mutableStateOf(1)
        private set
    var glass by mutableStateOf(true)
        private set
    var glassClear by mutableStateOf(true)
        private set
    var footballCards by mutableStateOf(true)
        private set
    var autoUpdate by mutableStateOf(true)
        private set
    var glassBlur by mutableStateOf(1)
        private set
    var motion by mutableStateOf(true)
        private set
    /** The viewer's own choices about reminders, match by match (a followed club's matches need none while [remindOurs] is on). */
    var reminders by mutableStateOf(emptyList<Reminder>())
        private set
    var remindOurs by mutableStateOf(true)
        private set
    var matchPrompt by mutableStateOf<MatchPrompt?>(null)
        private set
    private var reminded = emptySet<Int>()
    private var promptJob: Job? = null

    /** The background's style and colour, as indices into [BACKDROPS] and [BACKDROP_HUES]. */
    var backdrop by mutableStateOf(0)
        private set
    var backdropHue by mutableStateOf(0)
        private set
    var audioLanguage by mutableStateOf(java.util.Locale.getDefault().language)
        private set
    var subtitleMode by mutableStateOf(0)
        private set
    var footballDelay by mutableStateOf(60)
        private set
    var goalAlerts by mutableStateOf(1)
        private set
    var foot by mutableStateOf(FootballState())
        internal set
    var matchPanel by mutableStateOf<MatchPanelState?>(null)
        internal set
    var prompt by mutableStateOf<Prompt?>(null)
        private set

    /** How far the match panel can scroll; set by the panel, which knows how much it has to show. */
    var matchScrollMax = 0
    private var matchSwitchedAt = 0L
    private var matchJob: Job? = null

    /** A match the viewer chose to follow from a channel Tuner didn't recognise as showing it: channel key and fixture. */
    private var pinned by mutableStateOf<Pair<String, Int>?>(null)

    /** The channels left most recently (with the folder each was watched in), newest first. */
    private var recents by mutableStateOf(emptyList<Pair<String, String?>>())

    /** When the channel on screen was tuned to; 0 for the one inherited from the last session. */
    private var watchSince = 0L
    private var lastAutoTry = 0L
    var startOnLast by mutableStateOf(true)
        private set
    var liveFormat by mutableStateOf("ts")
        private set

    /** The sound's delay on the picture in ms, and whether the screen follows the video's rhythm (see MainActivity). */
    var soundDelay by mutableStateOf(0)
        private set
    var matchRate by mutableStateOf(true)
        private set

    var closeToLive by mutableStateOf(false)
        private set
    var nightSound by mutableStateOf(false)
        private set
    private var pictureModes by mutableStateOf(emptyMap<String, Int>())

    /** What the picture's shape is remembered under: the channel, or one choice for every film and episode. */
    private fun pictureKey(): String? = if (play.vod != null) "vod" else play.ch

    /** The shape chosen for what is on screen: an index into [PICTURE_MODES]. */
    fun pictureMode(): Int = pictureKey()?.let { pictureModes[it] } ?: 0

    private fun stepPicture(step: Int) {
        val key = pictureKey() ?: return
        val mode = (pictureMode() + step + PICTURE_MODES.size) % PICTURE_MODES.size
        // Only the channels that were changed are kept, the last three hundred of them.
        pictureModes = ((pictureModes - key).entries.map { it.key to it.value } + if (mode != 0) listOf(key to mode) else emptyList()).takeLast(300).toMap()
        repo.prefs.pictureModes = pictureModes.entries.joinToString("\n") { "${it.key}=${it.value}" }
    }

    private fun toggleNightSound() {
        nightSound = !nightSound
        player.nightSound = nightSound
        repo.prefs.nightSound = nightSound
    }

    /** The playback-info panel is up. It stays up from one channel to the next, to compare them. */
    var playInfo by mutableStateOf(false)
        private set

    /** The refresh rates this screen offers at its present size, and the one it runs at now; set by the activity, which owns the screen. */
    var screenRates: () -> List<Float> = { emptyList() }
    var screenRate: () -> Float = { 0f }

    /** When the remote was last used. The glass only refreshes itself while this is a moment ago. */
    @Volatile
    var lastKeyAt = 0L
        private set

    /**
     * The remote is being used: keys came within the last second. What moves by itself (the background's drift, the
     * glass's slow fades, the LIVE badges) holds still meanwhile, so that every frame goes to what the keys move.
     * All of it is slow enough that nobody sees it pause.
     */
    fun keysBusy(): Boolean = System.currentTimeMillis() - lastKeyAt < KEYS_REST

    private var osdJob: Job? = null
    private var toastJob: Job? = null
    private var numJob: Job? = null
    private var streamJob: Job? = null

    /** True while a text field has the keys (setup form): the activity then leaves typing to the system. */
    val editing get() = (screen == Screen.Setup && setup.editing) || prompt != null

    // ---------------------------------------------------------------- folders

    /** The user's folders first, then "All channels", then the provider folders that aren't hidden. */
    val folders: List<FolderEntry> by derivedStateOf {
        val lib = repo.library
        buildList {
            repo.favs.forEach { f -> add(FolderEntry(FolderRef.User(f.id), f.name, f.keys.count { it.startsWith("c:") && lib.byKey.containsKey(it.drop(2)) })) }
            add(FolderEntry(FolderRef.All, tr("All channels"), lib.visibleChannels.size))
            lib.visibleCategories.forEach { add(FolderEntry(FolderRef.Cat(it.key), it.name, lib.byCategory[it.key]?.size ?: 0)) }
        }
    }

    val userFolderCount get() = repo.favs.size

    fun channelsIn(ref: FolderRef): List<Channel> {
        val lib = repo.library
        return when (ref) {
            FolderRef.All -> lib.visibleChannels
            is FolderRef.Cat -> lib.byCategory[ref.key].orEmpty()
            is FolderRef.User -> repo.favs.firstOrNull { it.id == ref.id }?.keys.orEmpty()
                .mapNotNull { if (it.startsWith("c:")) lib.byKey[it.drop(2)] else null }
        }
    }

    fun folderName(ref: FolderRef): String = when (ref) {
        FolderRef.All -> tr("All channels")
        is FolderRef.Cat -> repo.library.categoryByKey[ref.key]?.name ?: tr("Folder")
        is FolderRef.User -> repo.favs.firstOrNull { it.id == ref.id }?.name ?: tr("Folder")
    }

    private fun folderIndex(ref: FolderRef) = folders.indexOfFirst { it.ref == ref }
    fun isFavourite(ch: Channel) = repo.favs.any { ("c:" + ch.key) in it.keys }
    fun channel(key: String?): Channel? = key?.let { repo.library.byKey[it] }

    // ---------------------------------------------------------------- start-up

    fun boot(fromIntent: Playlist?) {
        scope.launch {
            repo.load()
            Lang.choice = repo.prefs.language
            showClock = repo.prefs.showClock
            offHome = repo.prefs.offHome
            miniOn = repo.prefs.miniWindow
            miniSize = repo.prefs.miniSize
            motion = repo.prefs.motion
            glass = repo.prefs.glass
            glassClear = repo.prefs.glassClear
            footballCards = repo.prefs.footballCards
            autoUpdate = repo.prefs.autoUpdate
            glassBlur = repo.prefs.glassBlur
            backdrop = repo.prefs.backdrop.coerceIn(0, BACKDROPS.size - 1)
            remindOurs = repo.prefs.remindOurs
            // Yesterday's reminders have had their day.
            reminders = decodeReminders(repo.prefs.matchReminders).filter { it.fixture.kickoff > System.currentTimeMillis() - 24 * 60 * MINUTE }
            reminded = repo.prefs.reminded.split(',').mapNotNull { it.toIntOrNull() }.toSet()
            backdropHue = repo.prefs.backdropHue.coerceIn(0, BACKDROP_HUES.size - 1)
            audioLanguage = repo.prefs.audioLanguage.ifBlank { java.util.Locale.getDefault().language }
            subtitleMode = repo.prefs.subtitleMode
            applyTrackPreferences()
            footballDelay = repo.prefs.footballDelay
            goalAlerts = repo.prefs.goalAlerts
            football.onGoal = ::announceGoal
            startOnLast = repo.prefs.startOnLastChannel
            liveFormat = repo.prefs.liveFormat
            soundDelay = repo.prefs.soundDelay
            player.soundDelay = soundDelay
            matchRate = repo.prefs.matchRate
            closeToLive = repo.prefs.closeToLive
            player.closeToLive = closeToLive
            nightSound = repo.prefs.nightSound
            player.nightSound = nightSound
            pictureModes = repo.prefs.pictureModes.split('\n').mapNotNull { l -> l.substringAfterLast('=').toIntOrNull()?.takeIf { it in 1 until PICTURE_MODES.size }?.let { l.substringBeforeLast('=') to it } }.toMap()
            lastCh = repo.prefs.lastChannel
            recents = repo.prefs.recentChannels.map { it.substringBefore('\t') to it.substringAfter('\t', "").ifEmpty { null } }
            when {
                fromIntent != null -> importPlaylist(fromIntent)
                repo.playlist == null || repo.library.isEmpty -> openSetup(clearHistory = true)
                else -> {
                    enterApp(autoPlay = true)
                    // A playlist set up before movies and series existed in the app: get them now.
                    if (repo.playlist?.isXtream == true && repo.vod.movies == 0 && repo.vod.series == 0) syncVod()
                }
            }
            booted = true
            lookForUpdate()
        }
        scope.launch {
            while (true) { delay(15_000); now = System.currentTimeMillis() }
        }
        scope.launch {
            while (true) {
                delay(1000)
                if (screen == Screen.Play && play.vod != null) vod.tick()
                // A past programme: where it has got to, for its progress line.
                if (screen == Screen.Play && play.shift != null) player.tick()
            }
        }
        scope.launch {
            delay(4000)
            while (true) { footballTick(); delay(15_000) }
        }
        scope.launch {
            // Not at launch, when the app has better things to do; then a look every half hour,
            // since a TV app can stay open for days.
            delay(30_000)
            while (true) { autoUpdateIfDue(); delay(30 * MINUTE) }
        }
    }

    /**
     * Refreshes channels, then movies and series, when the last update is over a day old. Silent, and it
     * leaves the screen alone: what is playing keeps playing and the focus stays where it is.
     */
    private fun autoUpdateIfDue() {
        val p = repo.playlist ?: return
        val t = System.currentTimeMillis()
        if (!autoUpdate || !booted || screen == Screen.Setup || repo.sync.running || repo.vodSync.running) return
        if (t - p.updatedAt < 24 * 60 * MINUTE || t - lastAutoTry < 2 * 60 * MINUTE) return
        lastAutoTry = t
        scope.launch {
            if (!repo.sync(p)) return@launch // provider unreachable: the next look is in two hours
            if (folderIndex(guide.folder) < 0) setGuideFolder(folders.firstOrNull { it.ref != FolderRef.All && it.count > 0 }?.ref ?: FolderRef.All)
            if (folderIndex(play.folder) < 0) play = play.copy(folder = FolderRef.All)
            ch = ch.copy(tree = ch.tree.coerceIn(0, maxOf(0, folders.size - 1)))
            repo.syncVod()
        }
    }

    /** Fetches the movie and series catalogues in the background (Xtream only). */
    private fun syncVod() {
        scope.launch {
            repo.syncVod()
            repo.vodSync.error?.let { toast(tr("Movies and series couldn't be loaded: %s", it)) }
        }
    }

    /** A playlist handed over from outside (adb): skip the form and go straight to the download. */
    fun importPlaylist(p: Playlist) {
        player.stop()
        hist = emptyList()
        show(Screen.Setup)
        setup = SetupState(step = 3, type = if (p.isXtream) 1 else 0, values = valuesOf(p))
        runSync(p)
    }

    /** The app was closed with Back and opened again while still in memory: behave like a fresh start. */
    fun relaunch() {
        if (!booted || repo.playlist == null || repo.library.isEmpty || screen == Screen.Setup) return
        enterApp(autoPlay = true)
    }

    /** Puts every screen in a sane starting state for the current playlist. */
    private fun enterApp(autoPlay: Boolean) {
        hist = emptyList()
        show(Screen.Home)
        val last = channel(lastCh)
        val playFolder = FolderRef.decode(repo.prefs.playFolder)?.takeIf { folderIndex(it) >= 0 }
            ?: last?.let { FolderRef.Cat(it.categoryKey) }?.takeIf { folderIndex(it) >= 0 } ?: FolderRef.All
        play = PlayState(ch = last?.key, folder = playFolder)
        // The guide opens on a folder, never on the whole playlist.
        val guideFolder = FolderRef.decode(repo.prefs.guideFolder)?.takeIf { folderIndex(it) >= 0 && channelsIn(it).isNotEmpty() }
            ?: playFolder.takeIf { it != FolderRef.All }
            ?: folders.firstOrNull { it.ref != FolderRef.All && it.count > 0 }?.ref ?: FolderRef.All
        guide = GuideState(folder = guideFolder, t = now, win = guideBase())
        val treeFolder = if (playFolder == FolderRef.All) guideFolder else playFolder
        ch = ChannelsState(
            z = "list",
            tree = folderIndex(treeFolder).coerceAtLeast(0),
            i = channelsIn(treeFolder).indexOfFirst { it.key == last?.key }.coerceAtLeast(0),
        )
        home = HomeState()
        if (autoPlay && startOnLast && last != null) playLive(last, playFolder)
    }

    // ---------------------------------------------------------------- navigation

    private fun show(s: Screen) {
        screen = s
        dock = null
        // Live TV keeps running behind Home (muted), the channel list and the guide, and in a small window on the
        // screens of MINI_SCREENS. Anywhere else it is stopped: most accounts allow a single connection, and a movie needs it.
        val liveScreen = s == Screen.Play || s == Screen.Channels || s == Screen.Guide || s == Screen.Home || (miniOn && s in MINI_SCREENS)
        if (!liveScreen && play.vod == null) { streamJob?.cancel(); player.stop(); listening = false }
        // The small window has the sound once the channel has been watched full screen (Back from it goes by Home,
        // which is silent); a channel that only started by itself behind Home at launch stays silent there too.
        if (s == Screen.Play && play.vod == null) listening = true
        player.setMuted(if (miniOn && s in MINI_SCREENS) !listening else s == Screen.Home)
    }

    internal fun go(s: Screen) {
        if (s == screen) return
        hist = hist + screen
        show(s)
    }

    private fun top(s: Screen) {
        hist = if (s == Screen.Home) emptyList() else listOf(Screen.Home)
        show(s)
    }

    /**
     * Channels, Movies, Series and Guide give the whole screen to their lists and keep the top menu
     * folded away: ▲ from the top of a list unfolds it. This is the entry it has in focus while open,
     * null while folded.
     */
    var dock by mutableStateOf<Int?>(null)
        private set
    val docked get() = screen == Screen.Channels || screen == Screen.Guide || screen == Screen.Movies || screen == Screen.Series

    internal fun openDock() { if (docked) dock = navIndex(screen) }

    /** Touch: the little handle at the top of the screen. */
    fun toggleDock() { if (dock == null) openDock() else dock = null }

    private fun kDock(at: Int, k: Key): Boolean {
        when (k) {
            Key.Down -> dock = null
            // Back a second time leaves the screen, as it did before the menu could fold.
            Key.Back -> { dock = null; return back() }
            Key.Ok -> if (nav[at].second == screen) dock = null else navKey(at, k) {}
            Key.Left, Key.Right, Key.Menu -> navKey(at, k) { dock = it }
            else -> Unit
        }
        return true
    }

    /**
     * Back on a screen whose menu is folded away: the menu comes down, wherever the focus is in the
     * lists. With the menu already down, Back leaves the screen (see [kDock]).
     */
    internal fun backOrDock(): Boolean {
        if (docked && dock == null) { openDock(); return true }
        return back()
    }

    /** Returns false when there is nowhere left to go back to (the activity then closes). */
    internal fun back(): Boolean {
        val prev = hist.lastOrNull() ?: return false
        hist = hist.dropLast(1)
        show(prev)
        return true
    }

    fun toast(text: String, millis: Long = 2600) {
        toastJob?.cancel()
        toast = text
        toastJob = scope.launch { delay(millis); toast = "" }
    }

    /** A key from the remote. Returns false only for Back with nothing left to close. */
    fun key(k: Key): Boolean {
        if (!booted) return true
        lastKeyAt = System.currentTimeMillis()
        freshNow(lastKeyAt)
        if (num.isNotEmpty() && k == Key.Back) { numJob?.cancel(); num = ""; return true }
        if (prompt != null) { if (k == Key.Back || k == Key.Ok || k == Key.Down) closePrompt(); return true }
        if (modal != null) { kModal(k); return true }
        // A reminder takes OK and Back, once it has been up long enough to have been seen; the rest goes on underneath.
        matchPrompt?.let { p ->
            // (The key's own time: [now] may be a few seconds behind.)
            if (lastKeyAt - p.at > 1200) {
                if (k == Key.Ok) { closeMatchPrompt(); goToMatch(football.fixture(p.fixture.id) ?: p.fixture, watch = true); return true }
                if (k == Key.Back) { closeMatchPrompt(); return true }
            }
        }
        // ▶‖ brings back the picture the small window shows, wherever the focus is.
        if (k == Key.PlayPause && miniWindow) { openPicture(); return true }
        if (matchPanel != null) { kMatch(k); return true }
        dock?.let { if (docked) return kDock(it.coerceIn(0, nav.size - 1), k) }
        return when (screen) {
            Screen.Home -> kHome(k)
            Screen.Guide -> kGuide(k)
            Screen.Channels -> kChannels(k)
            Screen.Play -> if (play.vod != null) vod.kPlay(k) else kPlay(k)
            Screen.Movies -> vod.kBrowse(true, k)
            Screen.Series -> vod.kBrowse(false, k)
            Screen.MovieDetail -> vod.kMovie(k)
            Screen.SeriesDetail -> vod.kSeries(k)
            Screen.Football -> kFootball(k)
            Screen.Search -> kSearch(k)
            Screen.Settings -> kSettings(k)
            Screen.Setup -> kSetup(k)
        }
    }

    // ---------------------------------------------------------------- number entry

    val numName: String get() = num.toIntOrNull()?.let { repo.library.byNumber(it)?.name } ?: tr("No match yet")

    fun digit(d: Char): Boolean {
        val liveScreen = screen == Screen.Home || screen == Screen.Guide || screen == Screen.Channels || (screen == Screen.Play && play.vod == null)
        if (!booted || modal != null || !liveScreen) return false
        num = (num + d).take(5)
        numJob?.cancel()
        numJob = scope.launch { delay(1500); jump() }
        return true
    }

    private fun jump() {
        val n = num.toIntOrNull()
        num = ""
        val target = n?.let { repo.library.byNumber(it) } ?: return toast(tr("No channel %s in this playlist", n.toString()))
        val own = FolderRef.Cat(target.categoryKey).let { if (folderIndex(it) >= 0) it else FolderRef.All }
        when (screen) {
            Screen.Guide -> {
                val folder = if (channelsIn(guide.folder).any { it.key == target.key }) guide.folder else own
                setGuideFolder(folder, channelsIn(folder).indexOfFirst { it.key == target.key }.coerceAtLeast(0))
            }
            Screen.Channels -> {
                val current = folders.getOrNull(ch.tree)?.ref
                val folder = if (current != null && channelsIn(current).any { it.key == target.key }) current else own
                ch = ChannelsState("list", folderIndex(folder).coerceAtLeast(0), channelsIn(folder).indexOfFirst { it.key == target.key }.coerceAtLeast(0))
            }
            else -> playLive(target, if (channelsIn(play.folder).any { it.key == target.key }) play.folder else own)
        }
    }

    // ---------------------------------------------------------------- playback

    val failed get() = player.status is PlayStatus.Failed
    private val hasAltFormat get() = repo.playlist?.isXtream == true
    private val otherFormat get() = if (liveFormat == "ts") "m3u8" else "ts"

    fun osdButtons(): List<OsdButton> = if (play.vod != null) vod.osdButtons() else if (play.shift != null) listOfNotNull(
        // A past programme: a minute back or on, pause, back to live.
        OsdButton(Icons.Rewind, tr("1 min"), "back1"),
        OsdButton(if (player.paused) Icons.Play else Icons.Pause, "", "pause"),
        OsdButton(Icons.Forward, tr("1 min"), "fwd1"),
        OsdButton(Icons.Tv, tr("Live"), "live"),
        OsdButton(Icons.Subtitles, player.subtitleLabel ?: tr("Subtitles off"), "sub"),
        OsdButton(Icons.Audio, player.audioLabel ?: tr("Audio"), "aud"),
        OsdButton(Icons.Tune, "", "more"),
    ) else listOfNotNull(
        OsdButton(Icons.Prev, "", "prev"),
        OsdButton(if (player.paused) Icons.Play else Icons.Pause, "", "pause"),
        OsdButton(Icons.Next, "", "next"),
        // The programme on now, from its beginning, when the provider keeps this channel.
        OsdButton(Icons.Replay, tr("From the start"), "restart").takeIf { restartable(channel(play.ch)) != null },
        // Only while this channel is showing football (see matchOnOffer).
        OsdButton(Icons.Football, tr("Match"), "match").takeIf { matchOnOffer() != null },
        OsdButton(Icons.Clock, tr("Recent"), "recent"),
        OsdButton(Icons.List, tr("Channels"), "sw"),
        OsdButton(Icons.Subtitles, player.subtitleLabel ?: tr("Subtitles off"), "sub"),
        OsdButton(Icons.Audio, player.audioLabel ?: tr("Audio"), "aud"),
        OsdButton(Icons.FolderAdd, trc("button", "Save"), "save"),
        OsdButton(Icons.Tune, "", "more"),
    )

    // ---------------------------------------------------------------- the player's "More" panel, its info and the other scores

    /** Sound delay and playback info for anything that plays; the other matches' scores for live TV. */
    fun moreRows(): List<MoreRow> = listOfNotNull(
        MoreRow(
            Icons.Audio, tr("Sound delay"), soundDelayLabel(),
            tr("◀ ▶  Move the sound until lips and voices agree      OK  Back to none"), "delay", adjust = true,
        ),
        MoreRow(Icons.Tv, tr("Picture"), tr(PICTURE_MODES[pictureMode()]), tr("◀ ▶  The picture's shape, remembered for this channel"), "picture", adjust = true),
        MoreRow(Icons.Audio, tr("Night sound"), tr(if (nightSound) "On" else "Off"), tr("OK  Voices lifted, loud passages held down"), "night"),
        MoreRow(
            Icons.Info, tr("Playback info"), tr(if (playInfo) "On" else "Off"),
            tr(if (playInfo) "OK  Hide what is playing and how: format, decoder, bitrate" else "OK  Show what is playing and how: format, decoder, bitrate"), "info",
        ),
        MoreRow(Icons.Football, tr("Other scores"), "", tr("OK  The other matches of the day, over the picture"), "scores").takeIf { play.vod == null && football.hasKey },
    )

    /** What the list on screen offers: the sound tracks, or the subtitles with "off" first. */
    fun pickChoices(): List<com.perso.tuner.player.TrackChoice> = if (play.pick == "sub") player.subtitleChoices() else player.soundChoices()

    /**
     * The sound and subtitle buttons open a list to choose from, with the focus on what is in use. (They used
     * to step to the next track at each press: with five tracks, finding one meant hearing or reading them all.)
     */
    internal fun openPick(what: String) {
        osdJob?.cancel()
        play = play.copy(pick = what, osd = false, sw = false, more = -1, scores = false)
        play = play.copy(pickI = pickChoices().indexOfFirst { it.chosen }.coerceAtLeast(0))
    }

    internal fun aimPick(i: Int) { play = play.copy(pickI = i.coerceIn(0, maxOf(0, pickChoices().size - 1))) }

    internal fun kPick(k: Key): Boolean {
        val choices = pickChoices()
        val i = play.pickI.coerceIn(0, maxOf(0, choices.size - 1))
        when (k) {
            Key.Up, Key.Down -> play = play.copy(pickI = (i + if (k == Key.Up) -1 else 1).coerceIn(0, maxOf(0, choices.size - 1)))
            Key.Ok -> {
                if (play.pick == "sub") player.pickSubtitles(i) else player.pickSound(i)
                play = play.copy(pick = null)
                showOsd()
            }
            Key.Back, Key.Menu -> { play = play.copy(pick = null); showOsd() }
            else -> Unit
        }
        return true
    }

    internal fun openMore() {
        osdJob?.cancel()
        play = play.copy(more = 0, osd = false, sw = false, scores = false)
    }

    private fun closeMore() {
        play = play.copy(more = -1)
        showOsd()
    }

    internal fun aimMore(i: Int) { play = play.copy(more = i.coerceIn(0, moreRows().size - 1)) }

    /** "None", "75 ms later", "50 ms earlier": the sound's delay as the panels and Settings show it. */
    fun soundDelayLabel(): String = if (soundDelay == 0) trc("delay", "None") else tr(if (soundDelay > 0) "%d ms later" else "%d ms earlier", kotlin.math.abs(soundDelay))

    /** ◀ ▶ on the sound delay: 25 ms at a time, as far as the player allows either way. */
    private fun nudgeSound(steps: Int) {
        val max = TunerPlayer.MAX_SOUND_DELAY
        soundDelay = if (steps == 0) 0 else (soundDelay + steps * 25).coerceIn(-max, max)
        player.soundDelay = soundDelay
        repo.prefs.soundDelay = soundDelay
    }

    internal fun kMore(k: Key): Boolean {
        val rows = moreRows()
        val i = play.more.coerceIn(0, rows.size - 1)
        val row = rows[i]
        when (k) {
            Key.Up, Key.Down -> play = play.copy(more = (i + if (k == Key.Up) -1 else 1).coerceIn(0, rows.size - 1))
            Key.Left, Key.Right -> if (row.act == "picture") stepPicture(if (k == Key.Left) -1 else 1) else if (row.adjust) nudgeSound(if (k == Key.Left) -1 else 1)
            Key.Ok -> when (row.act) {
                "delay" -> nudgeSound(0)
                "picture" -> stepPicture(1)
                "night" -> toggleNightSound()
                "info" -> playInfo = !playInfo
                "scores" -> { play = play.copy(more = -1); openScores() }
            }
            Key.Back, Key.Menu -> closeMore()
            else -> Unit
        }
        return true
    }

    /**
     * The other matches for the strip over the picture: those being played first, then today's still to
     * come, then today's results; the followed clubs' first in each. The match on this channel isn't among them.
     */
    fun otherScores(): List<Fixture> {
        // Not before the match on this channel is known: listed among the others, it would show its score
        // as it stands in the stadium, ahead of the picture.
        if (!football.matched) return emptyList()
        val mine = watchedFixture()?.id
        val today = formatDay(now)
        fun rank(f: Fixture) = if (football.inPlay(f, now) || f.live) 0 else if (!f.settled) 1 else 2
        return football.fixtures.filter { it.id != mine && (rank(it) == 0 || formatDay(it.kickoff) == today) }
            .sortedWith(compareBy<Fixture>({ rank(it) }, { if (football.ours(it)) 0 else 1 }, { it.kickoff }))
    }

    private var scoresJob: Job? = null

    private fun openScores() {
        football.refresh()
        if (otherScores().isEmpty()) {
            toast(tr(if (football.fixtures.isEmpty()) "No match listed today" else if (!football.matched) "The scores will be there in a moment" else "No other match today"))
            showOsd()
            return
        }
        osdJob?.cancel()
        play = play.copy(scores = true, scoresPage = 0, osd = false, sw = false, more = -1)
        armScores()
        footballTick()
    }

    /** The strip goes away by itself after a while without the remote. */
    private fun armScores() {
        scoresJob?.cancel()
        scoresJob = scope.launch { delay(30_000); play = play.copy(scores = false) }
    }

    internal fun closeScores() {
        scoresJob?.cancel()
        play = play.copy(scores = false)
    }

    /** The strip only takes ◀ ▶ (its pages) and what closes it; every other key acts on the picture as usual. */
    private fun kScores(k: Key): Boolean {
        val pages = (otherScores().size + SCORES_PER_PAGE - 1) / SCORES_PER_PAGE
        when (k) {
            Key.Left, Key.Right -> if (pages > 1) { play = play.copy(scoresPage = (play.scoresPage + (if (k == Key.Left) -1 else 1) + pages) % pages); armScores() } else closeScores()
            Key.Back, Key.Down -> closeScores()
            else -> { closeScores(); return false }
        }
        return true
    }

    /** The followed match on the channel being watched (found by Tuner, chosen by the viewer from here, or a past one shown again), if any. */
    fun watchedFixture(): Fixture? {
        if (play.vod != null) return null
        val c = channel(play.ch) ?: return null
        // A match chosen from here holds only while it can be on air: once over, the channel has moved on to something else.
        val chosen = pinned?.takeIf { it.first == c.key }?.let { football.fixture(it.second) }?.takeIf { football.onAir(it, now) }
        return football.fixtureOn(c, now) ?: chosen ?: rerun()
    }

    /** A past match this channel is showing again, by its guide (Canal+ the day after); the player treats it as the match on the channel, its score kept out of sight. */
    fun rerun(): Fixture? {
        if (play.vod != null || !football.hasKey) return null
        val c = channel(play.ch) ?: return null
        return football.shownAgain(epg.cache[c.key]?.at(now))
    }

    /**
     * The match the "Match" button and ▶ open, and that lets ▼ bring the other scores: only while this
     * channel is showing football. That is the match Tuner knows to be on it; or, where the guide says the
     * programme is football but Tuner couldn't tell which match, one being played now, to pick from.
     * On any other programme the player has nothing of football's.
     */
    private fun matchOnOffer(): Fixture? {
        if (play.vod != null || !football.hasKey) return null
        watchedFixture()?.let { return it }
        val c = channel(play.ch) ?: return null
        val on = epg.cache[c.key]?.at(now) ?: return null
        if (!looksLikeFootball(on.title, on.desc)) return null
        return football.fixtures.filter { football.inPlay(it, now) }.let { played -> played.firstOrNull { it.live } ?: played.firstOrNull() }
    }

    /** Where the focus starts in the playback bar: on "Match" when this channel is showing one, else on pause. */
    private fun homeButton(): Int =
        if (play.vod != null || watchedFixture() == null) 1 else osdButtons().indexOfFirst { it.act == "match" }.coerceAtLeast(1)

    /** Up to five channels to go back to, most recent first. The one being watched isn't among them. */
    fun recentChannels(): List<Channel> = recents.mapNotNull { channel(it.first) }.filter { it.key != play.ch }.take(RECENT_COUNT)

    private fun openSwitcher(recent: Boolean) {
        play = play.copy(
            sw = true, osd = false, swRecent = recent, swFolder = play.folder,
            swI = if (recent) 0 else channelsIn(play.folder).indexOfFirst { it.key == play.ch }.coerceAtLeast(0),
        )
    }

    fun errorRows(): List<ErrorRow> = buildList {
        add(ErrorRow(Icons.Sync, tr("Retry"), "", "retry"))
        if (play.shift != null) add(ErrorRow(Icons.Tv, tr("Back to live"), "", "live"))
        else if (hasAltFormat && play.vod == null) {
            val next = if (play.alt) liveFormat else otherFormat
            add(ErrorRow(Icons.Shuffle, tr("Try the %s stream", if (next == "ts") "MPEG-TS" else "HLS"), tr("other format"), "alt"))
        }
        add(ErrorRow(Icons.Return, tr("Back"), "", "back"))
    }

    private fun streamUrl(c: Channel, alt: Boolean) = repo.streamUrl(c, if (alt) otherFormat else liveFormat)

    private fun applyTrackPreferences() {
        player.audioLanguage = audioLanguage
        player.subtitleMode = com.perso.tuner.player.SubtitleMode.entries[subtitleMode.coerceIn(0, 2)]
    }

    private fun startStream(c: Channel, alt: Boolean, debounce: Boolean, force: Boolean = false) {
        val url = streamUrl(c, alt)
        streamJob?.cancel()
        if (url == null) { toast(tr("This channel has no stream address")); return }
        // Already on it (coming back from Home, say): don't reconnect.
        if (!force && player.currentUrl == url && player.status != PlayStatus.Idle && !failed) return
        streamJob = scope.launch {
            // Holding CH± flips through channels; only connect to the one we stop on.
            if (debounce) { player.stop(); delay(350) }
            // The other container format is handed over too: the player falls back to it by itself.
            player.play(url, alternate = if (hasAltFormat) streamUrl(c, !alt) else null)
        }
    }

    fun playLive(c: Channel, folder: FolderRef? = null, zapping: Boolean = false) {
        var f = folder ?: play.folder
        if (channelsIn(f).none { it.key == c.key }) f = FolderRef.Cat(c.categoryKey).let { if (channelsIn(it).any { x -> x.key == c.key } && folderIndex(it) >= 0) it else FolderRef.All }
        // The channel being left goes into the "Recent" list, unless it was only zapped through.
        val prev = play.ch
        val t = System.currentTimeMillis()
        if (prev != null && prev != c.key && (watchSince == 0L || t - watchSince >= 8_000)) {
            recents = (listOf(prev to play.folder.encode()) + recents).distinctBy { it.first }.take(RECENT_COUNT + 1)
            repo.prefs.recentChannels = recents.map { "${it.first}\t${it.second.orEmpty()}" }
        }
        if (prev != c.key || watchSince == 0L) watchSince = t
        play = play.copy(ch = c.key, folder = f, osd = true, sw = false, ei = 0, alt = false, vod = null, more = -1, scores = false, pick = null, shift = null)
        if (!zapping) play = play.copy(btn = homeButton())
        lastCh = c.key
        repo.prefs.lastChannel = c.key
        repo.prefs.playFolder = f.encode()
        if (f != FolderRef.All) {
            guide = guide.copy(folder = f, r = channelsIn(f).indexOfFirst { it.key == c.key }.coerceAtLeast(0), z = "grid")
            repo.prefs.guideFolder = f.encode()
        }
        go(Screen.Play)
        startStream(c, alt = false, debounce = zapping)
        armOsd()
    }

    /**
     * Plays an arbitrary live address on the player screen, without touching the playlist. Only reachable
     * from adb; it exists to point the player at streams that fail on purpose (tools/fake_provider.py).
     */
    fun playTest(url: String, alternate: String?) {
        scope.launch {
            while (!booted) delay(200)
            streamJob?.cancel()
            play = play.copy(ch = null, vod = null, osd = false, sw = false, ei = 0)
            go(Screen.Play)
            player.play(url, alternate = alternate)
        }
    }

    // ---------------------------------------------------------------- catch-up (the provider's archive, see data/Catchup.kt)

    /** The zone the provider's server counts in, as it said; this device's when it didn't. */
    private val catchupZone: java.util.TimeZone
        get() = repo.prefs.catchupZone.takeIf { it.isNotBlank() }?.let { java.util.TimeZone.getTimeZone(it) } ?: java.util.TimeZone.getDefault()

    /**
     * True when what [c] showed from [start] can be played again: the provider says it keeps it, catch-up works with
     * this provider, and the channel's archive hasn't been found empty.
     */
    fun canReplay(c: Channel?, start: Long): Boolean =
        c != null && repo.playlist != null && c.key !in noArchive && Catchup.keeps(c, start, System.currentTimeMillis(), repo.catchupForm)

    /** The programme on [c] now, when it can be started again from its beginning (begun two minutes ago at least). */
    fun restartable(c: Channel?): Prog? {
        val t = System.currentTimeMillis()
        val p = c?.let { epg.cache[it.key]?.at(t) } ?: return null
        return p.takeIf { t - it.start >= 2 * MINUTE && canReplay(c, it.start) }
    }

    /** The addresses tried for the past programme playing, to tell which way of asking worked. */
    private var catchupTried = emptyList<CatchupUrl>()
    private var catchupWatch: Job? = null

    /** Past programmes that didn't come since Tuner started, while catch-up had never worked with this provider. */
    private var catchupMisses = 0

    /** Times the past programme playing was cut and asked for again. */
    private var archiveCuts = 0

    /**
     * Channels the provider says it keeps but whose archive sent nothing, since Tuner started: not offered again.
     * And channels whose past came from the same channel in another quality instead (FHD's from HD's, say).
     */
    private var noArchive by mutableStateOf(emptySet<String>())
    private val archiveVia = HashMap<String, String>()

    /**
     * [c] in its other qualities (HD, FHD, SD…: the same name once those are left out, in the same provider folder)
     * whose archive reaches [from], the one kept longest first. A provider may keep one and not the others.
     */
    private fun archiveSiblings(c: Channel, from: Long): List<Channel> {
        val name = guideName(c.name)
        if (name.isEmpty()) return emptyList()
        return repo.library.channels.filter { it.key != c.key && it.categoryKey == c.categoryKey && guideName(it.name) == name && canReplay(it, from) }
            .sortedByDescending { it.archiveDays }
    }

    /** What the search of the archive found: the channel and address to play, or why there is none. */
    private sealed interface Found {
        data class Stream(val via: Channel, val way: CatchupUrl) : Found
        /** [empty]: the archive answered, with nothing (rather than not at all). */
        data class Missing(val empty: Boolean) : Found
    }

    /**
     * The detector: asks the archive for [c] from [from], each way the provider may take, and looks at what comes
     * back before anything plays. A provider's word about a channel's archive isn't always good: when [c]'s sends
     * nothing, the same channel in another quality is asked. A few checks at most; the line must be free.
     */
    private suspend fun findArchive(p: Playlist, c: Channel, from: Long, minutes: Int): Found {
        val via = archiveVia[c.key]
        val candidates = (listOf(c) + archiveSiblings(c, from)).sortedBy { if (it.key == via) 0 else 1 }
        var checks = 0
        var answered = false
        for (ch in candidates) for (u in Catchup.urls(p, ch, from, minutes, catchupZone, repo.catchupForm)) {
            if (checks++ >= 6) return Found.Missing(answered)
            val sniff = repo.sniff(u.url)
            Log.i(CATCHUP_TAG, "asked ${if (ch.key == c.key) "the channel" else "it in another quality"} the '${u.form}' way: $sniff")
            when (sniff) {
                Sniff.MEDIA -> return Found.Stream(ch, u)
                Sniff.EMPTY -> answered = true
                Sniff.FAILED -> Unit
            }
        }
        return Found.Missing(answered)
    }

    /**
     * Plays [c] from [at] (to the minute) out of the provider's archive, the programme on then being [prog] (or, without
     * a guide, the hours around). Its end, or a moment that is no longer past, brings the live channel back. With
     * [settle], the stream waits for the keys to rest (◀◀ ▶▶ pressed several times): one connection, not one a press.
     */
    fun playFrom(c: Channel, at: Long, prog: Prog? = null, settle: Boolean = false, cut: Boolean = false) {
        val p = repo.playlist ?: return
        val t = System.currentTimeMillis()
        if (at >= t - MINUTE) { backToLive(); return }
        val from = at / MINUTE * MINUTE
        val shown = prog ?: epg.cache[c.key]?.at(from)
        val end = maxOf(shown?.end ?: (from + 2 * 60 * MINUTE), from + 30 * MINUTE)
        // Asked for to the end of the programme and a little more; the server stops at what it has.
        fun minutes(start: Long) = ((end + 15 * MINUTE - start) / MINUTE).toInt().coerceIn(10, 6 * 60)
        // What catch-up was asked, without the addresses (they hold the login).
        Log.i(CATCHUP_TAG, "from ${(t - from) / MINUTE} min ago, ${minutes(from)} min: days=${c.archiveDays} form='${repo.catchupForm}' zone=${catchupZone.id}")
        if (!canReplay(c, from)) { toast(tr("This programme can't be played again")); return }
        if (!cut) archiveCuts = 0
        play = play.copy(
            ch = c.key, vod = null, osd = true, sw = false, ei = 0, more = -1, scores = false, pick = null,
            // Entering the archive, the focus goes to pause, between a minute back and a minute on.
            btn = if (play.shift != null) play.btn else 1,
            shift = Shift(from, shown?.start ?: from, shown?.end ?: end, shown?.title ?: c.name),
        )
        go(Screen.Play)
        streamJob?.cancel()
        catchupWatch?.cancel()
        player.onEnded = {
            // A stream that stops before its programme is over, and short of the present, was cut: asked for again from there.
            player.tick()
            val reached = shiftNow()
            val sh = play.shift
            if (reached != null && sh != null && reached < minOf(sh.end, System.currentTimeMillis() - 3 * MINUTE) && archiveCuts++ < 3) playFrom(c, reached, prog, cut = true)
            else backToLive()
        }
        player.onArchivePlaying = { url ->
            catchupTried.firstOrNull { it.url == url }?.form?.let { if (repo.catchupForm != it) repo.catchupForm = it }
        }
        streamJob = scope.launch {
            // The line is freed first: providers take one connection, and the archive is looked at before it plays.
            player.stop(loading = true)
            delay(if (settle) 700 else 300)
            // A server's zone not known yet: asked first.
            if (p.isXtream && repo.prefs.catchupZone.isBlank()) repo.ensureCatchupZone()
            when (val found = findArchive(p, c, from, minutes(from))) {
                is Found.Missing -> archiveMissing(c, found.empty)
                is Found.Stream -> {
                    val via = found.via
                    if (via.key != c.key) archiveVia[c.key] = via.key
                    // The way that answered is the provider's: it comes first from now on.
                    if (repo.catchupForm != found.way.form) repo.catchupForm = found.way.form
                    catchupTried = Catchup.urls(p, via, from, minutes(from), catchupZone, found.way.form)
                    player.playArchive(catchupTried.map { it.url }) { reached ->
                        // After a cut: asked for again from the minute reached.
                        val again = (from + reached) / MINUTE * MINUTE
                        Catchup.urls(p, via, again, minutes(again), catchupZone, repo.catchupForm).takeIf { it.isNotEmpty() }?.let { urls ->
                            catchupTried = urls
                            urls.map { it.url } to (again - from)
                        }
                    }
                    watchCatchup()
                }
            }
        }
        armOsd()
    }

    /**
     * Nothing to play for [c]'s past: an archive that answered empty is this channel's (not offered again while Tuner
     * runs); when catch-up has never worked with this provider and two programmes have come to nothing, it is taken
     * not to work at all, and no longer offered. Either way the live channel takes over.
     */
    private fun archiveMissing(c: Channel, empty: Boolean) {
        Log.i(CATCHUP_TAG, "nothing to play (${if (empty) "the archive answered empty" else "no answer"}), form '${repo.catchupForm}', misses $catchupMisses")
        if (empty) noArchive = noArchive + c.key
        if (repo.catchupForm.isEmpty() && ++catchupMisses >= 2) {
            repo.catchupForm = Catchup.NONE
            toast(tr("Your provider's archive doesn't answer: catch-up is off"))
        } else toast(tr(if (empty) "Your provider's archive has nothing for this channel" else "This programme can't be played again"))
        backToLive()
    }

    /** A past programme that began to play and then failed for good: the live channel takes over. */
    private fun watchCatchup() {
        catchupWatch?.cancel()
        catchupWatch = scope.launch {
            androidx.compose.runtime.snapshotFlow { player.status }.collect { status ->
                if (play.shift == null) { catchupWatch?.cancel(); return@collect }
                if (status !is PlayStatus.Failed) return@collect
                Log.i(CATCHUP_TAG, "failed: ${status.detail ?: "-"}")
                toast(tr("This programme can't be played again"))
                backToLive()
            }
        }
    }

    /**
     * The channel to see [f] again from its kick-off: the first of its channels whose archive still holds it, once it
     * has begun. Null for a match to come, or none kept.
     */
    fun kickoffReplay(f: Fixture): Channel? {
        if (f.kickoff > System.currentTimeMillis() - MINUTE) return null
        return football.channels[f.id].orEmpty().firstOrNull { canReplay(it, f.kickoff - 2 * MINUTE) }
    }

    /** [f] from just before its kick-off, out of [c]'s archive. */
    fun playFromKickoff(f: Fixture, c: Channel) {
        val from = f.kickoff - 2 * MINUTE
        val prog = epg.cache[c.key]?.at(f.kickoff) ?: Prog(from, f.kickoff + 130 * MINUTE, "${f.home.label} – ${f.away.label}", null)
        playFrom(c, from, prog)
    }

    /**
     * What was found out about the provider's catch-up, in Settings › Playlist: how many channels it keeps and how far
     * back, and whether its archive answered. OK on it, after it didn't, tries again at the next past programme.
     */
    private fun catchupRow(channels: List<Channel>): SetRow {
        val kept = channels.filter { it.archive }
        val form = repo.catchupForm
        val value = when {
            kept.isEmpty() -> tr("None")
            form == Catchup.NONE -> tr("Not answering")
            else -> plural(kept.size, "%d channel", "%d channels") + " · " + tr("up to %s", plural(kept.maxOf { maxOf(1, it.archiveDays) }, "%d day", "%d days"))
        }
        val about = when {
            kept.isEmpty() -> tr("Your provider keeps no channel's past programmes")
            form == Catchup.NONE -> tr("Your provider lists past programmes but didn't send them. OK tries again.")
            form.isEmpty() -> tr("Your provider's archive, checked the first time a past programme is played")
            else -> tr("From the start, a minute back, from kick-off")
        }
        return SetRow(tr("Catch-up"), about, "value", value) {
            if (form == Catchup.NONE) { repo.catchupForm = ""; catchupMisses = 0; toast(tr("Catch-up will be tried again")) }
        }
    }

    /** Test hook (adb): the channel being watched, from [minutes] ago. */
    fun testShift(minutes: Int) {
        scope.launch {
            while (!booted) delay(200)
            Log.i(CATCHUP_TAG, "test: $minutes min back on ${if (channel(play.ch) == null) "no channel" else "the channel watched"}")
            channel(play.ch)?.let { playFrom(it, System.currentTimeMillis() - minutes * MINUTE) }
        }
    }

    /** Test hook (adb): what the archive sends for the channel watched, for each "minutesAgo:length" in [spec]. */
    fun testWindows(spec: String) {
        scope.launch {
            while (!booted) delay(200)
            val c = channel(play.ch) ?: return@launch
            val p = repo.playlist ?: return@launch
            val api = repo.xtream() ?: return@launch
            // The provider takes one connection.
            player.stop()
            delay(1500)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                for (w in spec.split(' ').filter { ':' in it }) {
                    val (ago, length) = w.split(':').map { it.toInt() }
                    val from = (System.currentTimeMillis() - ago * MINUTE) / MINUTE * MINUTE
                    for (u in Catchup.urls(p, c, from, length, catchupZone, "")) Log.i(CATCHUP_TAG, "$ago min ago for $length min, ${u.form}: ${api.sniff(u.url)}")
                }
            }
            Log.i(CATCHUP_TAG, "windows done")
        }
    }

    /** What is playing out of the archive, as a moment (ms). */
    fun shiftNow(): Long? = play.shift?.let { it.from + player.position }

    /** Back to the live channel from its archive. */
    fun backToLive() {
        catchupWatch?.cancel()
        player.onEnded = null
        val c = channel(play.ch)
        play = play.copy(shift = null)
        // The focus goes back to pause: where it was is another button on the live bar.
        play = play.copy(btn = homeButton())
        if (c != null) startStream(c, alt = false, debounce = false, force = true) else player.stop()
        armOsd()
    }

    /** Moves through the archive by [minutes] (to the minute); past the present, back to live. */
    fun shiftBy(minutes: Int) {
        val c = channel(play.ch) ?: return
        val at = (shiftNow() ?: System.currentTimeMillis()) + minutes * MINUTE
        if (at >= System.currentTimeMillis() - MINUTE) { backToLive(); return }
        if (!canReplay(c, at)) { toast(tr("The archive doesn't reach further back")); return }
        playFrom(c, at, epg.cache[c.key]?.at(at), settle = true)
    }

    /** When live TV was paused on a channel whose archive keeps it: playing on starts there again. */
    private var pausedAt = 0L

    /**
     * ▶‖ on live TV. On a channel with an archive, a pause of more than a minute carries on from where it stopped, out
     * of the archive (a shorter one plays on from what the player holds).
     */
    private fun pauseLive() {
        val c = channel(play.ch)
        val t = System.currentTimeMillis()
        if (play.shift != null || c == null || !canReplay(c, t - 5 * MINUTE)) { player.togglePause(); return }
        if (!player.paused) { pausedAt = t; player.togglePause(); return }
        if (t - pausedAt < 70_000) { player.togglePause(); return }
        playFrom(c, pausedAt)
    }

    /** A movie or an episode takes over the player screen. */
    internal fun startVod(v: VodPlay) {
        streamJob?.cancel()
        play = play.copy(vod = v, btn = 1, osd = true, sw = false, ei = 0, bar = false, more = -1, scores = false, pick = null, shift = null)
        go(Screen.Play)
        armOsd()
    }

    /** Back from a movie to the page it was started from. */
    internal fun endVod(): Boolean {
        play = play.copy(vod = null)
        return back()
    }

    internal fun showOsd() {
        if (!play.osd) play = play.copy(osd = true)
        armOsd()
    }

    internal fun hideOsd() {
        osdJob?.cancel()
        play = play.copy(osd = false)
    }

    internal fun setOsdButton(i: Int) { play = play.copy(btn = i) }
    internal fun setOsdBar(on: Boolean) { play = play.copy(bar = on) }
    internal fun setErrorIndex(i: Int) { play = play.copy(ei = i) }

    private fun armOsd() {
        osdJob?.cancel()
        osdJob = scope.launch {
            while (true) {
                delay(5000)
                // Keep the OSD up while the channel is still connecting: it is the only sign of life.
                if (player.status != PlayStatus.Loading) break
            }
            // A paused movie keeps its OSD, so you can see where you stopped.
            if (screen == Screen.Play && !play.sw && !failed && modal == null && !(play.vod != null && player.paused)) play = play.copy(osd = false)
        }
    }

    private fun zap(dir: Int) {
        val list = channelsIn(play.folder)
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.key == play.ch }
        playLive(list[(idx + dir + list.size) % list.size], play.folder, zapping = true)
    }

    private fun osdAct(act: String) {
        val c = channel(play.ch)
        when (act) {
            "prev" -> zap(-1)
            "next" -> zap(1)
            "pause" -> pauseLive()
            "restart" -> if (c != null) restartable(c)?.let { playFrom(c, it.start, it) }
            "back1" -> shiftBy(-1)
            "fwd1" -> shiftBy(1)
            "live" -> backToLive()
            "sub" -> if (player.subtitleCount == 0) toast(tr("No subtitles on this channel")) else openPick("sub")
            "aud" -> if (player.audioCount < 2) toast(tr("No other audio track on this channel")) else openPick("aud")
            "sw" -> openSwitcher(recent = false)
            "recent" -> openSwitcher(recent = true)
            "save" -> if (c != null) openSave(c)
            "more" -> openMore()
            // On a channel Tuner doesn't know to be showing a match, the panel opens ready to pick one.
            "match" -> matchOnOffer()?.let { openMatch(it.id, head = watchedFixture() == null) }
        }
    }

    private fun kPlay(k: Key): Boolean {
        val p = play
        val c = channel(p.ch)
        if (failed) {
            val rows = errorRows()
            when (k) {
                Key.Up, Key.Down -> play = p.copy(ei = (p.ei + if (k == Key.Up) -1 else 1).coerceIn(0, rows.size - 1))
                Key.Ok -> when (rows[p.ei.coerceIn(0, rows.size - 1)].act) {
                    "retry" -> { player.retryNow(); armOsd() }
                    "live" -> backToLive()
                    "alt" -> if (c != null) {
                        play = p.copy(alt = !p.alt, ei = 0, osd = true)
                        startStream(c, !p.alt, debounce = false, force = true); armOsd()
                    }
                    else -> { player.stop(); return back() }
                }
                Key.Back -> { player.stop(); return back() }
                Key.ChUp -> zap(1)
                Key.ChDown -> zap(-1)
                else -> Unit
            }
            return true
        }
        if (p.sw) {
            val fl = folders
            val fi = fl.indexOfFirst { it.ref == p.swFolder }.coerceAtLeast(0)
            val list = if (p.swRecent) recentChannels() else channelsIn(p.swFolder)
            when (k) {
                Key.Up, Key.Down -> play = p.copy(swI = (p.swI + if (k == Key.Up) -1 else 1).coerceIn(0, maxOf(0, list.size - 1)))
                Key.Left, Key.Right -> {
                    // The pages go round: "Recent", then every folder.
                    val pages = fl.size + 1
                    val at = if (p.swRecent) 0 else fi + 1
                    val next = (at + (if (k == Key.Left) -1 else 1) + pages) % pages
                    play = if (next == 0) p.copy(swRecent = true, swI = 0) else fl[next - 1].ref.let { ref ->
                        // Landing on the folder being watched puts the highlight back on the current channel.
                        p.copy(swRecent = false, swFolder = ref, swI = channelsIn(ref).indexOfFirst { it.key == p.ch }.coerceAtLeast(0))
                    }
                }
                Key.Ok -> list.getOrNull(p.swI)?.let { x ->
                    if (!p.swRecent) playLive(x, p.swFolder)
                    else playLive(x, recents.firstOrNull { it.first == x.key }?.second?.let { FolderRef.decode(it) }?.takeIf { folderIndex(it) >= 0 })
                }
                Key.Menu -> list.getOrNull(p.swI)?.let { openSave(it) }
                Key.Back -> { play = p.copy(sw = false, osd = true); armOsd() }
                else -> Unit
            }
            return true
        }
        if (p.pick != null) return kPick(k)
        if (p.more >= 0) return kMore(k)
        if (p.scores && kScores(k)) return true
        when (k) {
            Key.Back -> return back()
            Key.ChUp -> { zap(1); return true }
            Key.ChDown -> { zap(-1); return true }
            Key.PlayPause -> { pauseLive(); play = play.copy(osd = true); armOsd(); return true }
            Key.Menu -> { if (c != null) openSave(c); return true }
            else -> Unit
        }
        if (!p.osd) {
            // Straight from the picture: ◀ pulls out the channels watched last, ▶ the match on this channel.
            if (k == Key.Left) { openSwitcher(recent = true); return true }
            if (k == Key.Right) matchOnOffer()?.let { openMatch(it.id, head = watchedFixture() == null); return true }
            // ▼ has no bar to put away: on a match, while others are being played, it brings their scores up instead.
            if (k == Key.Down) { if (matchOnOffer() != null && otherScores().any { football.inPlay(it, now) || it.live }) openScores(); return true }
            // ▲ or OK brings the bar up.
            play = play.copy(osd = true, btn = homeButton()); armOsd()
            return true
        }
        val buttons = osdButtons()
        when (k) {
            // ▲ ▼ show and put away the bar. Channels are changed from the lists (Channels, Recent) or with CH±.
            Key.Up -> armOsd()
            Key.Down -> hideOsd()
            Key.Left, Key.Right -> { play = play.copy(btn = (p.btn + if (k == Key.Left) -1 else 1).coerceIn(0, buttons.size - 1)); armOsd() }
            Key.Ok -> { osdAct(buttons[p.btn.coerceIn(0, buttons.size - 1)].act); armOsd() }
            else -> Unit
        }
        return true
    }

    // ---------------------------------------------------------------- home

    private fun navKey(nav: Int, k: Key, setNav: (Int) -> Unit): Boolean {
        when (k) {
            Key.Left, Key.Right -> setNav((nav + if (k == Key.Left) -1 else 1).coerceIn(0, this.nav.size - 1))
            Key.Ok -> when (val target = this.nav[nav.coerceIn(0, this.nav.size - 1)].second) {
                screen -> Unit
                Screen.Guide -> openGuide()
                Screen.Channels -> go(Screen.Channels)
                Screen.Movies -> vod.open(true)
                Screen.Series -> vod.open(false)
                Screen.Home -> { top(Screen.Home); home = home.copy(z = "nav", nav = 0) }
                Screen.Search -> { top(Screen.Search); search = search.copy(z = "kb", nav = nav) }
                Screen.Football -> {
                    top(Screen.Football)
                    football.refresh()
                    // (Back on every match: "Live" left on from an earlier visit would open the screen empty.)
                    foot = foot.copy(z = if (foot.tab == 0) "list" else "comp", nav = nav, live = false, i = hubLines().indexOfFirst { it is HubLine.Match }.coerceAtLeast(0))
                    loadHubTab()
                    // As cards, the screen opens on the match put forward, not on the first of the day's list.
                    if (footballCards && foot.tab == 0) aimCard(hubCardRows(), 0, 0)
                }
                Screen.Play -> openPicture()
                else -> { top(target); settings = settings.copy(z = "cat", nav = nav) }
            }
            // Held OK on the small window closes it; the focus goes back to the entry before it.
            Key.Menu -> if (this.nav.getOrNull(nav)?.second == Screen.Play) { closePicture(); setNav(nav - 1) }
            Key.Back -> if (screen != Screen.Home) { top(Screen.Home); home = home.copy(z = "nav", nav = 0) } else return false
            else -> Unit
        }
        return true
    }

    /** The user's folders (counting everything in them, not only channels) but those kept off Home, and "All channels". */
    fun homeFolders(): List<FolderEntry> =
        repo.favs.filter { it.id !in offHome }.map { FolderEntry(FolderRef.User(it.id), it.name, it.keys.size) } + folders.drop(userFolderCount).take(1)

    fun homeContinue() = repo.continueWatching.take(4)

    private fun openHomeFolder(ref: FolderRef) {
        val keys = (ref as? FolderRef.User)?.let { u -> repo.favs.firstOrNull { it.id == u.id }?.keys }.orEmpty()
        when {
            ref !is FolderRef.User || keys.isEmpty() || keys.any { it.startsWith("c:") } -> openChannels(ref)
            keys.any { it.startsWith("m:") } -> vod.open(true, "u:${ref.id}")
            else -> vod.open(false, "u:${ref.id}")
        }
    }

    private fun kHome(k: Key): Boolean {
        val h = home
        val cont = homeContinue()
        val zones = if (cont.isEmpty()) listOf("nav", "hero", "folders") else listOf("nav", "hero", "cont", "folders")
        val match = homeMatch()
        val len = mapOf("hero" to if (match != null) 3 else 2, "cont" to cont.size, "folders" to homeFolders().size)
        if (h.z !in zones) { home = h.copy(z = "hero", i = 0); return true }
        if (h.z == "nav" && k != Key.Up && k != Key.Down) return navKey(h.nav, k) { home = h.copy(nav = it) }
        when (k) {
            Key.Up, Key.Down -> {
                val zi = zones.indexOf(h.z) + if (k == Key.Up) -1 else 1
                if (zi in zones.indices) {
                    val z = zones[zi]
                    home = h.copy(z = z, i = if (z == "nav") h.i else h.i.coerceIn(0, len.getValue(z) - 1), nav = 0)
                }
            }
            Key.Left, Key.Right -> home = h.copy(i = (h.i + if (k == Key.Left) -1 else 1).coerceIn(0, len.getValue(h.z) - 1))
            Key.Ok -> when (h.z) {
                "hero" -> when (h.i) {
                    0 -> channel(lastCh)?.let { playLive(it) } ?: go(Screen.Channels)
                    1 -> openGuide()
                    else -> match?.let { goToMatch(it, watch = false) }
                }
                "cont" -> cont.getOrNull(h.i)?.let { vod.openProgress(it) }
                "folders" -> homeFolders().getOrNull(h.i)?.let { openHomeFolder(it.ref) }
            }
            Key.Back -> return false
            else -> Unit
        }
        return true
    }

    // ---------------------------------------------------------------- guide

    /** The guide window starts on the half hour before now. */
    fun guideBase(): Long = now - now % (30 * MINUTE)

    private fun openGuide() {
        guide = guide.copy(t = now, win = guideBase(), z = "grid", r = guide.r.coerceIn(0, maxOf(0, channelsIn(guide.folder).size - 1)))
        go(Screen.Guide)
    }

    private fun setGuideFolder(ref: FolderRef, row: Int = 0, zone: String = "grid") {
        // A different folder starts again from what is on now.
        val changed = ref != guide.folder
        guide = guide.copy(
            folder = ref, r = row, z = zone, fi = folderIndex(ref).coerceAtLeast(0),
            t = if (changed) now else guide.t, win = if (changed) guideBase() else guide.win,
        )
        if (ref != FolderRef.All) repo.prefs.guideFolder = ref.encode()
    }

    /** Programmes of a channel that are wide enough to show in the window starting at [win]. */
    fun guideCells(c: Channel, win: Long): List<GuideCell> {
        val progs = epg.cache[c.key]
        if (progs.isNullOrEmpty()) {
            return listOf(GuideCell(Prog(win, win + GUIDE_WINDOW, tr(if (progs == null) "Loading…" else "No guide data"), null), none = true))
        }
        val end = win + GUIDE_WINDOW
        val cells = progs.filter { minOf(it.end, end) - maxOf(it.start, win) >= GUIDE_WINDOW / 10 }.map { GuideCell(it) }
        return cells.ifEmpty { listOf(GuideCell(Prog(win, end, tr("No guide data"), null), none = true)) }
    }

    fun focusedCell(cells: List<GuideCell>, t: Long, win: Long): Int {
        var i = cells.indexOfFirst { maxOf(it.prog.start, win) <= t && it.prog.end > t }
        if (i < 0) { i = cells.indexOfFirst { it.prog.start >= t }; if (i < 0) i = cells.size - 1 }
        return i
    }

    private fun kGuide(k: Key): Boolean {
        val g = guide
        // Back at now (scrolled back, another folder, or the clock caught up): nothing sent the grid anywhere any more.
        if (g.sent.isNotEmpty() && g.win <= guideBase()) { guide = g.copy(sent = ""); return kGuide(k) }
        if (g.z == "eve") return programmes.kEve(k)
        val rows = channelsIn(g.folder)
        val c = rows.getOrNull(g.r)
        val fl = folders
        if (g.z == "folders") {
            when (k) {
                Key.Up, Key.Down -> {
                    val fi = (g.fi + if (k == Key.Up) -1 else 1).coerceIn(0, fl.size - 1)
                    if (fi != g.fi) setGuideFolder(fl[fi].ref, 0, "folders")
                    // "Tonight" sits above the first folder.
                    else if (k == Key.Up) programmes.aimTonight()
                }
                // ◀ again reaches it from any folder. It only takes the focus: a held ◀ must not send the grid away.
                Key.Left -> programmes.aimTonight()
                Key.Right, Key.Ok -> if (rows.isNotEmpty()) guide = g.copy(z = "grid")
                Key.Back -> if (rows.isNotEmpty()) guide = g.copy(z = "grid") else return back()
                else -> Unit
            }
            return true
        }
        fun openFolders() { guide = g.copy(z = "folders", fi = folderIndex(g.folder).coerceAtLeast(0)) }
        // After "Tonight", Back first undoes the jump.
        if (k == Key.Back) return programmes.backToNow() || backOrDock()
        if (c == null) { if (k == Key.Left) openFolders() else if (k == Key.Up) openDock(); return true }
        when (k) {
            Key.Up, Key.Down -> if (k == Key.Up && g.r == 0) openDock() else guide = g.copy(r = (g.r + if (k == Key.Up) -1 else 1).coerceIn(0, rows.size - 1))
            Key.Left, Key.Right -> {
                val cells = guideCells(c, g.win)
                val cur = focusedCell(cells, g.t, g.win)
                val base = guideBase()
                when {
                    k == Key.Left && cur == 0 ->
                        // Further left scrolls back to now first; from there it opens the folder list.
                        if (g.win > base) guide = g.copy(win = maxOf(base, g.win - 60 * MINUTE), t = maxOf(base, cells[0].prog.start - MINUTE))
                        else openFolders()
                    k == Key.Right && cur == cells.size - 1 ->
                        if (g.win < base + 24 * 60 * MINUTE) guide = g.copy(win = g.win + 60 * MINUTE, t = maxOf(cells[cur].prog.end, g.win + 60 * MINUTE))
                    else -> {
                        val idx = cur + if (k == Key.Left) -1 else 1
                        guide = g.copy(t = maxOf(cells[idx].prog.start, g.win))
                    }
                }
            }
            Key.Ok -> playLive(c, g.folder)
            Key.Menu -> openSave(c)
            else -> Unit
        }
        return true
    }

    // ---------------------------------------------------------------- channels

    private fun openChannels(ref: FolderRef) {
        ch = ChannelsState(z = "list", tree = folderIndex(ref).coerceAtLeast(0), i = 0)
        go(Screen.Channels)
    }

    private fun kChannels(k: Key): Boolean {
        val c = ch
        val fl = folders
        val tree = c.tree.coerceIn(0, maxOf(0, fl.size - 1))
        val ref = fl.getOrNull(tree)?.ref ?: FolderRef.All
        val list = channelsIn(ref)
        if (k == Key.Back) return backOrDock()
        if (c.z == "tree") {
            when (k) {
                Key.Up, Key.Down -> if (k == Key.Up && tree == 0) openDock() else ch = c.copy(tree = (tree + if (k == Key.Up) -1 else 1).coerceIn(0, maxOf(0, fl.size - 1)), i = 0)
                Key.Right, Key.Ok -> if (list.isNotEmpty()) ch = c.copy(z = "list")
                else -> Unit
            }
            return true
        }
        when (k) {
            Key.Up, Key.Down -> if (k == Key.Up && c.i == 0) openDock() else ch = c.copy(i = (c.i + if (k == Key.Up) -1 else 1).coerceIn(0, maxOf(0, list.size - 1)))
            Key.Left -> ch = c.copy(z = "tree")
            Key.Ok -> list.getOrNull(c.i)?.let { playLive(it, ref) }
            Key.Menu -> list.getOrNull(c.i)?.let { openSave(it) }
            else -> Unit
        }
        return true
    }

    // ---------------------------------------------------------------- save to folder

    private fun openSave(c: Channel) = openSave("c:" + c.key, c.name)

    internal fun openSave(key: String, label: String) {
        modal = ModalState(key, label)
    }

    private fun kModal(k: Key) {
        val m = modal ?: return
        val favs = repo.favs
        when (k) {
            Key.Back -> { modal = null; if (screen == Screen.Play) armOsd() }
            Key.Up, Key.Down -> modal = m.copy(i = (m.i + if (k == Key.Up) -1 else 1).coerceIn(0, favs.size))
            Key.Ok -> scope.launch {
                if (m.i < favs.size) {
                    val f = favs[m.i]
                    val added = repo.toggleFav(f.id, m.key)
                    toast(tr(if (added) "Saved to %s" else "Removed from %s", f.name))
                } else {
                    val used = favs.mapTo(HashSet()) { it.name }
                    val name = generateSequence(1) { it + 1 }.map { tr("My folder %d", it) }.first { it !in used }
                    // A new folder lands above the provider folders: keep the channels screen on the same one.
                    val shift = ch.tree >= favs.size
                    repo.createFolder(name, m.key)
                    if (shift) ch = ch.copy(tree = ch.tree + 1)
                    toast(tr("Created %s", name))
                }
            }
            else -> Unit
        }
    }

    // ---------------------------------------------------------------- football

    /** Today's and tomorrow's matches under a heading per day. */
    fun hubLines(): List<HubLine> {
        val today = formatDay(now)
        val fixtures = football.fixtures
        val favourites = football.favourites
        // Kept from one redraw to the next until the matches, the followed clubs or the day change: it was worked out
        // three or four times for every key (a date written out for each of a hundred matches, the clubs' names
        // compared), which a weak TV felt on each step through the cards.
        linesMemo?.let { if (it.fixtures === fixtures && it.favourites === favourites && it.today == today && it.french == Lang.french) return it.lines }
        val tomorrow = formatDay(now + 24 * 60 * MINUTE)
        val yesterday = formatDay(now - 24 * 60 * MINUTE)
        // What you can watch comes first; last night's results sit at the bottom.
        val order = listOf(today, tomorrow, yesterday)
        return fixtures.groupBy { formatDay(it.kickoff) }.entries
            .sortedBy { (day, _) -> order.indexOf(day).let { if (it < 0) order.size else it } }
            .flatMap { (day, list) ->
                val title = when (day) { today -> tr("TODAY · %s", day); tomorrow -> tr("TOMORROW · %s", day); yesterday -> tr("YESTERDAY · RESULTS"); else -> day }.uppercase()
                // The followed clubs' matches open each day.
                listOf(HubLine.Head(title)) + list.sortedByDescending { football.ours(it) }.map { HubLine.Match(it) }
            }
            .also { linesMemo = LinesMemo(fixtures, favourites, today, Lang.french, it) }
    }

    private class LinesMemo(val fixtures: List<Fixture>, val favourites: List<Any>, val today: String, val french: Boolean, val lines: List<HubLine>)
    private var linesMemo: LinesMemo? = null

    private class CardsMemo(val lines: List<HubLine>, val channels: Map<Int, List<Channel>>, val live: Boolean, val minute: Long, val rows: List<Pair<String, List<Fixture>>>)
    private var cardsMemo: CardsMemo? = null

    // ---------------------------------------------------------------- the matches as cards

    /**
     * The Matches tab laid out as cards: a first row without a title, the featured matches (the first of
     * them shown large, four more beside it), then one row for each day of [hubLines]. Featured are the
     * matches worth looking at now: those being played, the followed clubs' first, then the next to kick off.
     */
    fun hubCardRows(): List<Pair<String, List<Fixture>>> {
        // Kept like [hubLines], and for the same minute: whether a match is on, and the featured order, go by the clock.
        val lines = hubLines()
        val channels = football.channels
        val live = foot.live
        val minute = now / MINUTE
        cardsMemo?.let { if (it.lines === lines && it.channels === channels && it.live == live && it.minute == minute) return it.rows }
        return cardRows(lines).also { cardsMemo = CardsMemo(lines, channels, live, minute, it) }
    }

    private fun cardRows(lines: List<HubLine>): List<Pair<String, List<Fixture>>> {
        // With "Live" chosen above the cards, only the matches being played are left, in the same layout.
        val wanted = { f: Fixture -> !foot.live || football.inPlay(f, now) }
        fun rank(f: Fixture) = (if (football.inPlay(f, now)) 0 else 2) + if (football.ours(f)) 0 else 1
        // (By the clock, not by the status last read: a match of last night whose final whistle was never read is not "on".)
        val featured = football.fixtures.filter { wanted(it) && !it.settled && now < it.kickoff + 200 * MINUTE && it.kickoff < now + 30 * 60 * MINUTE }
            // Among those: one the viewer can watch before one they can't, the soonest first, and at the same hour the French league's (the TV listing is the French one).
            .sortedWith(compareBy<Fixture>({ rank(it) }, { if (football.channels[it.id].isNullOrEmpty()) 1 else 0 }, { it.kickoff }, { if (it.leagueId == 61) 0 else 1 })).take(5)
        // A match put forward is not shown a second time in its day's row.
        val shown = featured.mapTo(HashSet()) { it.id }
        val days = ArrayList<Pair<String, ArrayList<Fixture>>>()
        for (line in lines) when (line) {
            is HubLine.Head -> days += line.title to ArrayList()
            is HubLine.Match -> if (wanted(line.fixture) && line.fixture.id !in shown) days.lastOrNull()?.second?.add(line.fixture)
        }
        return (if (featured.isEmpty()) emptyList() else listOf("" to featured)) + days.filter { it.second.isNotEmpty() }
    }

    /** How many matches are being played now: the figure on the "Live" filter. */
    fun liveCount(): Int = football.fixtures.count { football.inPlay(it, now) }

    /** A tap on "All" or "Live" above the cards. */
    fun tapHubFilter(live: Boolean) = touch(false) { foot = foot.copy(z = "filter", live = live, cr = 0, cc = 0) }

    /**
     * Where the focus is among the cards: a place, not a match. The featured row is put in order again
     * whenever something is learnt (a channel found, a kick-off), and a focus that followed its match
     * would be carried off to another row while the viewer was only looking.
     */
    fun cardFocus(rows: List<Pair<String, List<Fixture>>>): Pair<Int, Int> {
        if (rows.isEmpty()) return 0 to 0
        val r = foot.cr.coerceIn(0, rows.size - 1)
        return r to foot.cc.coerceIn(0, maxOf(0, rows[r].second.size - 1))
    }

    /**
     * The match in focus in the Matches tab: the card at the focus's place, or the line of the list. While
     * the match's own menu is open it is the match the menu was opened on, whatever moves underneath.
     */
    fun hubFocus(): Fixture? {
        if (footballCards && foot.z != "side") hubCardRows().let { rows -> cardFocus(rows).let { (r, c) -> return rows.getOrNull(r)?.second?.getOrNull(c) } }
        return (hubLines().getOrNull(foot.i) as? HubLine.Match)?.fixture
    }

    private fun aimCard(rows: List<Pair<String, List<Fixture>>>, r: Int, c: Int) {
        val f = rows.getOrNull(r)?.second?.getOrNull(c) ?: return
        foot = foot.copy(z = "list", cr = r, cc = c, i = hubLines().indexOfFirst { it is HubLine.Match && it.fixture.id == f.id }.coerceAtLeast(0))
    }

    /** A tap on a card: the first one takes the focus, the second presses it. */
    fun tapCard(r: Int, c: Int) {
        val rows = hubCardRows()
        touch(foot.z == "list" && cardFocus(rows) == (r to c)) { aimCard(rows, r, c) }
    }

    /**
     * The arrows among the cards. The featured row is one large card (0) and a square of four beside it
     * (1 2 over 3 4); every other row is a line of cards. OK watches the match, or opens what is known
     * about it; holding OK opens its menu (its other channels, its details, its reminder, its two clubs).
     */
    private fun kCards(k: Key): Boolean {
        val st = foot
        val rows = hubCardRows()
        if (rows.isEmpty()) { if (k == Key.Up) foot = st.copy(z = "filter"); return true }
        val (r, c) = cardFocus(rows)
        val n = rows[r].second.size
        val match = rows[r].second.getOrNull(c)
        fun go(row: Int, col: Int) = aimCard(rows, row, col)
        val square = rows[0].first.isEmpty() && r == 0
        when (k) {
            Key.Ok -> if (match != null) football.channels[match.id]?.firstOrNull()?.let { playLive(it) } ?: openMatch(match.id)
            Key.Menu -> if (match != null) { aimCard(rows, r, c); foot = foot.copy(z = "side", side = 0, team = 0) }
            Key.Right -> if (square) { if (c == 0 && n > 1) go(0, 1) else if (c == 1 && n > 2) go(0, 2) else if (c == 3 && n > 4) go(0, 4) } else if (c < n - 1) go(r, c + 1)
            Key.Left -> if (square) { if (c == 1 || c == 3) go(0, 0) else if (c == 2) go(0, 1) else if (c == 4) go(0, 3) } else if (c > 0) go(r, c - 1)
            Key.Down -> when {
                square && c == 1 && n > 3 -> go(0, 3)
                square && c == 2 && n > 4 -> go(0, 4)
                r < rows.size - 1 -> go(r + 1, if (square) 0 else minOf(c, rows[r + 1].second.size - 1))
                else -> Unit
            }
            Key.Up -> when {
                square && c == 3 -> go(0, 1)
                square && c == 4 -> go(0, 2)
                r == 0 -> foot = st.copy(z = "filter")
                else -> go(r - 1, if (rows[r - 1].first.isEmpty()) 0 else minOf(c, rows[r - 1].second.size - 1))
            }
            else -> Unit
        }
        return true
    }

    /**
     * The competitions of the Tables or Top scorers tab: the leagues, then (Tables only) the national teams'
     * groups, which come from ESPN and have no scorers there.
     */
    fun hubCompetitions(): List<Pair<String, String>> = if (foot.tab == 1) TABLE_COMPETITIONS + NATIONAL_TABLES else TABLE_COMPETITIONS

    /** The code of the competition whose table or scorers are on screen. */
    fun hubCode(): String = hubCompetitions().let { it[foot.comp.coerceIn(0, it.size - 1)].first }

    /** The line of a followed team in the table [code], 0 when none: a table of fourteen groups opens on its group. */
    fun followedRow(code: String): Int = football.tables[code]?.indexOfFirst { football.follows(it) }?.takeIf { it >= 0 } ?: 0

    /** Fetches what the current hub tab shows (tables and scorers are kept for hours, so this is usually free). */
    private fun loadHubTab() {
        val code = hubCode()
        when (foot.tab) { 1 -> football.loadTable(code); 2 -> football.loadScorers(code); 3 -> clubInFocus()?.let { football.loadClub(it) } }
    }

    /** The followed club whose page the "My teams" tab is showing. */
    fun clubInFocus(): com.perso.tuner.data.FavouriteTeam? = football.favourites.let { it.getOrNull(foot.club.coerceIn(0, maxOf(0, it.size - 1))) }

    /** That club's page: what it plays next (soonest first), then how its last matches went (newest first). */
    fun clubLines(): List<ClubLine> {
        val fav = clubInFocus() ?: return emptyList()
        val id = football.pageId(fav)
        val all = football.clubMatches[id] ?: return emptyList()
        // The team's own number at the service its page comes from (a national team's page is kept under minus ESPN's).
        val team = kotlin.math.abs(id)
        val played = all.filter { com.perso.tuner.data.fixtureOf(it).finished }
        val coming = all.filter { l -> com.perso.tuner.data.fixtureOf(l).let { !it.settled } && l.kickoff > now - 3 * 60 * MINUTE }
        fun result(l: com.perso.tuner.data.ScoreLine): Char? {
            val mine = (if (l.homeId == team) l.homeGoals else l.awayGoals) ?: return null
            val theirs = (if (l.homeId == team) l.awayGoals else l.homeGoals) ?: return null
            return if (mine > theirs) 'W' else if (mine < theirs) 'L' else 'D'
        }
        return buildList {
            if (coming.isNotEmpty()) { add(ClubLine.Head(tr("COMING UP"))); coming.take(8).forEach { add(ClubLine.Match(it, null)) } }
            if (played.isNotEmpty()) { add(ClubLine.Head(tr("RESULTS"))); played.takeLast(8).reversed().forEach { add(ClubLine.Match(it, result(it))) } }
        }
    }

    /** The line in focus of the league table, when the focus is in one. */
    fun tableRow(): com.perso.tuner.data.TableRow? =
        if (screen == Screen.Football && foot.tab == 1 && foot.z == "table") football.tables[hubCode()]?.getOrNull(foot.row) else null

    private fun hubRows(): Int {
        val code = hubCode()
        return when (foot.tab) { 1 -> football.tables[code]?.size ?: 0; 3 -> clubLines().size; else -> football.scorers[code]?.size ?: 0 }
    }

    private fun kFootball(k: Key): Boolean {
        val st = foot
        val lines = hubLines()
        if (st.z == "nav") {
            if (k == Key.Down) { foot = st.copy(z = "tabs"); return true }
            return navKey(st.nav, k) { foot = st.copy(nav = it) }
        }
        if (st.z == "side") {
            // The focused match's own menu: every channel showing it, its details, its reminder; above them, its two clubs.
            val match = hubFocus() ?: run { foot = st.copy(z = "list"); return true }
            val list = football.channels[match.id].orEmpty()
            val replay = kickoffReplay(match)
            val remindAt = list.size + 1
            val last = list.size + (if (canRemind(match)) 1 else 0) + (if (replay != null) 1 else 0)
            if (st.side < 0) {
                when (k) {
                    Key.Left -> foot = if (st.team > 0) st.copy(team = 0) else st.copy(z = "list")
                    Key.Right -> foot = st.copy(team = 1)
                    Key.Down -> foot = st.copy(side = 0)
                    // The menu goes round: up from its head lands on its last line, the quick way to the reminder.
                    Key.Up -> foot = st.copy(side = last)
                    Key.Ok -> (if (st.team > 0) match.away else match.home).let { t ->
                        toast(tr(if (football.toggleFavourite(t, national = match.leagueId in NATIONAL_IDS)) "Following %s: its matches come first" else "No longer following %s", t.label))
                        // The day's matches have just been put in a new order: stay on this one.
                        hubLines().indexOfFirst { it is HubLine.Match && it.fixture.id == match.id }.takeIf { it >= 0 }?.let { foot = st.copy(i = it) }
                    }
                    Key.Back -> foot = st.copy(z = "list")
                    else -> Unit
                }
                return true
            }
            when (k) {
                Key.Up -> foot = st.copy(side = st.side - 1, team = 0)
                Key.Down -> foot = if (st.side >= last) st.copy(side = -1, team = 0) else st.copy(side = st.side + 1)
                Key.Ok -> when {
                    st.side < list.size -> playLive(list[st.side])
                    st.side == list.size -> openMatch(match.id)
                    st.side == remindAt && canRemind(match) -> toggleReminder(match)
                    else -> replay?.let { playFromKickoff(match, it) }
                }
                Key.Right, Key.Menu -> openMatch(match.id)
                Key.Left, Key.Back -> foot = st.copy(z = "list")
                else -> Unit
            }
            return true
        }
        if (k == Key.Back) { top(Screen.Home); home = home.copy(z = "nav", nav = 0); return true }
        if (st.z == "filter") {
            // "All" and "Live", between the tabs and the cards: ◀ ▶ choose, ▼ goes on to the matches.
            when (k) {
                Key.Left -> foot = st.copy(live = false, cr = 0, cc = 0)
                Key.Right -> foot = st.copy(live = true, cr = 0, cc = 0)
                Key.Up -> foot = st.copy(z = "tabs")
                Key.Down, Key.Ok -> hubCardRows().let { if (it.isNotEmpty()) aimCard(it, 0, 0) }
                else -> Unit
            }
            return true
        }
        if (st.z == "tabs") {
            when (k) {
                Key.Left, Key.Right -> { foot = st.copy(tab = (st.tab + if (k == Key.Left) -1 else 1).coerceIn(0, HUB_TABS.size - 1), row = 0); loadHubTab() }
                Key.Up -> foot = st.copy(z = "nav", nav = navIndex(Screen.Football))
                Key.Down, Key.Ok -> if (st.tab == 3 && football.favourites.isEmpty()) Unit else if (st.tab != 0) foot = st.copy(z = "comp") else if (footballCards) foot = st.copy(z = "filter") else if (lines.any { it is HubLine.Match }) foot = st.copy(z = "list")
                else -> Unit
            }
            return true
        }
        if (st.tab != 0) {
            if (st.z == "comp") when (k) {
                Key.Left, Key.Right -> {
                    val step = if (k == Key.Left) -1 else 1
                    // The row of pills under the tabs: competitions, or the followed clubs in "My teams".
                    foot = if (st.tab == 3) st.copy(club = (st.club + step).coerceIn(0, maxOf(0, football.favourites.size - 1)), row = 0)
                    else st.copy(comp = (st.comp + step).coerceIn(0, hubCompetitions().size - 1), row = 0)
                    loadHubTab()
                }
                Key.Up -> foot = st.copy(z = "tabs")
                // Into the table on the followed team's line, if there is one.
                Key.Down, Key.Ok -> if (hubRows() > 0) foot = st.copy(z = "table", row = if (st.tab == 1) followedRow(hubCode()) else 0)
                else -> Unit
            } else when (k) {
                Key.Up -> foot = if (st.row == 0) st.copy(z = "comp") else st.copy(row = st.row - 1)
                Key.Down -> foot = st.copy(row = (st.row + 1).coerceAtMost(maxOf(0, hubRows() - 1)))
                // A table is where a club can be followed on a day it doesn't play.
                Key.Ok -> tableRow()?.let { r -> toast(tr(if (football.toggleFavourite(r)) "Following %s: its matches come first" else "No longer following %s", r.team.label)) }
                else -> Unit
            }
            return true
        }
        if (footballCards) return kCards(k)
        val match = (lines.getOrNull(st.i) as? HubLine.Match)?.fixture
        when (k) {
            Key.Up, Key.Down -> {
                var t = st.i
                val step = if (k == Key.Up) -1 else 1
                do { t += step } while (t in lines.indices && lines[t] is HubLine.Head)
                if (t in lines.indices) foot = st.copy(i = t) else if (k == Key.Up) foot = st.copy(z = "tabs")
            }
            // OK goes to the channel showing it; with none in the guide, to what is known about the match.
            Key.Ok -> if (match != null) football.channels[match.id]?.firstOrNull()?.let { playLive(it) } ?: openMatch(match.id)
            // ▶ steps into the match's own menu: another of its channels, its details, a reminder, its clubs.
            Key.Right -> if (match != null) foot = st.copy(z = "side", side = 0, team = 0)
            Key.Menu -> if (match != null) openMatch(match.id)
            else -> Unit
        }
        return true
    }

    // ---------------------------------------------------------------- touch (Tuner on a phone or a tablet)

    /**
     * A tap on something that can take the focus. [aim] puts the focus on it; tapping what already has
     * the focus presses OK, as does any tap when [press] is set (buttons, tabs: things nobody selects
     * first). So a list behaves as with the remote: one tap shows what a line is about, a second opens it.
     */
    fun touch(focused: Boolean, press: Boolean = false, aim: () -> Unit) {
        if (!booted) return
        lastKeyAt = System.currentTimeMillis()
        freshNow(lastKeyAt)
        if (!focused) aim()
        if (focused || press) key(Key.Ok)
    }

    /** A tap on an entry of the top menu. */
    fun tapNav(i: Int) {
        if (!booted) return
        lastKeyAt = System.currentTimeMillis()
        if (nav.getOrNull(i)?.second == screen) { dock = null; return }
        navKey(i, Key.Ok) {}
    }

    /** A tap on the picture: brings the playback bar up, or puts it (or the channel list) away. */
    fun tapPicture() {
        if (!booted || failed) return
        lastKeyAt = System.currentTimeMillis()
        when {
            play.sw || play.more >= 0 || play.pick != null -> key(Key.Back)
            play.scores -> closeScores()
            play.osd -> hideOsd()
            else -> showOsd()
        }
    }

    /** A tap on a tab of the Football screen, or on a competition of its tables. */
    fun tapHubTab(i: Int) = touch(false) { foot = foot.copy(z = if (i == 0 && hubLines().any { it is HubLine.Match }) "list" else "tabs", tab = i, row = 0); loadHubTab() }
    fun tapHubCompetition(i: Int) = touch(false) { foot = foot.copy(z = "comp", comp = i, row = 0); loadHubTab() }
    fun tapHubClub(i: Int) = touch(false) { foot = foot.copy(z = "comp", club = i, row = 0); loadHubTab() }

    /** A tap on a line of the list of matches, or a finger dragging it: section titles can't be landed on. */
    fun aimHubLine(i: Int) {
        val lines = hubLines()
        val at = (i until lines.size).firstOrNull { lines[it] is HubLine.Match } ?: (i downTo 0).firstOrNull { lines[it] is HubLine.Match } ?: return
        foot = foot.copy(z = "list", i = at)
    }

    /** A tap on a tab of the match panel, and a finger dragging what it lists. */
    fun tapMatchTab(i: Int) { matchPanel = matchPanel?.copy(tab = i, scroll = 0, head = false); matchDemand() }
    fun scrollMatch(to: Int) { matchPanel = matchPanel?.let { it.copy(scroll = to.coerceIn(0, maxOf(0, matchScrollMax)), head = false) } }
    fun stepMatch(next: Boolean) {
        matchPanel = matchPanel?.copy(head = true)
        key(if (next) Key.Right else Key.Left)
    }

    /** A tap on a folder of the guide's folder list. */
    fun tapGuideFolder(i: Int) = touch(guide.z == "folders" && guide.fi == i) { folders.getOrNull(i)?.let { setGuideFolder(it.ref, 0, "folders") } }
    fun aimGuideFolder(i: Int) { folders.getOrNull(i)?.let { setGuideFolder(it.ref, 0, "folders") } }
    /** A finger sliding the guide sideways: half an hour of programmes for each half hour's width. */
    fun shiftGuide(halfHours: Int) {
        val base = guideBase()
        // A search result can have opened the grid further than a day ahead: sliding it must not snap it back.
        val win = (guide.win + halfHours * 30 * MINUTE).coerceIn(base, maxOf(base + 24 * 60 * MINUTE, guide.win))
        if (win != guide.win) guide = guide.copy(z = "grid", win = win, t = guide.t.coerceIn(win, win + GUIDE_WINDOW - MINUTE), sent = if (win > base) guide.sent else "")
    }

    fun openGuideFolders() { guide = guide.copy(z = "folders", fi = folderIndex(guide.folder).coerceAtLeast(0)) }

    /** A tap on a row of Settings: its category on the left, or one of its lines. */
    fun tapSettingsCategory(i: Int) { settings = settings.copy(z = "cat", cat = i, i = 0, page = "", sure = 0) }

    // ---------------------------------------------------------------- Settings › Folders

    /** What Settings' heading says: the section, and the page open in it. */
    fun settingsTitle(): String {
        val st = settings
        val section = tr(SET_CATEGORIES[st.cat].name)
        val page = when {
            st.page == LIVE -> tr("Channel folders")
            st.page == VOD -> tr("Movie folders")
            st.page == SERIES -> tr("Series folders")
            st.page.startsWith("u:") -> repo.favs.firstOrNull { "u:${it.id}" == st.page }?.name
            else -> null
        }
        return if (page == null) section else "$section › $page"
    }

    private fun openSettingsPage(page: String) { settings = settings.copy(page = page, back = settings.i, i = 0, sure = 0) }
    /** Back to the section, on the row the page was opened from: a folder moved meanwhile is followed to its new place. */
    private fun closeSettingsPage() {
        val st = settings
        val moved = if (st.page.startsWith("u:")) repo.favs.indexOfFirst { "u:${it.id}" == st.page }.takeIf { it >= 0 } else null
        settings = st.copy(page = "", i = moved ?: st.back, sure = 0)
    }

    /** "2 channels · 1 movie": what one of the viewer's folders holds. */
    private fun contentsOf(f: UserFolder): String {
        val c = f.keys.count { it.startsWith("c:") }
        val m = f.keys.count { it.startsWith("m:") }
        val x = f.keys.count { it.startsWith("s:") }
        return listOfNotNull(
            plural(c, "%d channel", "%d channels").takeIf { c > 0 },
            plural(m, "%d movie", "%d movies").takeIf { m > 0 },
            (if (x == 1) trc("one", "%d series", 1) else tr("%d series", x)).takeIf { x > 0 },
        ).joinToString(" · ").ifEmpty { tr("Empty") }
    }

    /**
     * Settings › Folders: the viewer's own folders, each opening its page (rename, Home, order, delete), then the
     * provider's folders of channels, of movies and of series, each kind on a page of switches.
     */
    private fun folderRows(): List<SetRow> {
        val page = settings.page
        val lib = repo.library
        val v = repo.vod
        val movieCats = v.movieCategories.filter { v.count(it) > 0 }
        val seriesCats = v.seriesCategories.filter { v.count(it) > 0 }
        fun seriesCount(n: Int) = if (n == 1) trc("one", "%d series", 1) else tr("%d series", n)
        fun kind(kind: String, cats: List<Category>, size: (Category) -> String, hiddenFrom: String): List<SetRow> = listOf(
            SetRow(tr("Show all folders"), plural(cats.size, "%d provider folder", "%d provider folders"), "action") { scope.launch { repo.setAllHidden(kind, false); afterFoldersChanged() } },
            SetRow(tr("Hide all folders"), tr("Then switch on only the ones you watch"), "action") { scope.launch { repo.setAllHidden(kind, true); afterFoldersChanged() } },
        ) + cats.map { c ->
            SetRow(c.name, size(c) + " · " + (if (c.hidden) hiddenFrom else tr("visible")), "toggle", on = !c.hidden) {
                scope.launch { repo.setHidden(c.key, !c.hidden); afterFoldersChanged() }
            }
        }
        when {
            page == LIVE -> return kind(LIVE, lib.categories, { plural(lib.byCategory[it.key]?.size ?: 0, "%d channel", "%d channels") }, tr("hidden from guide, channels and switcher"))
            page == VOD -> return kind(VOD, movieCats, { plural(v.count(it), "%d movie", "%d movies") }, tr("hidden from Movies, Recently added and Search"))
            page == SERIES -> return kind(SERIES, seriesCats, { seriesCount(v.count(it)) }, tr("hidden from Series, Recently added and Search"))
            page.startsWith("u:") -> return userFolderRows(page.drop(2).toLongOrNull() ?: return emptyList())
        }
        fun shown(cats: List<Category>) = tr("%d of %d shown", cats.count { !it.hidden }, cats.size)
        val mine = repo.favs.map { f ->
            SetRow(f.name, contentsOf(f) + (if (f.id in offHome) " · " + tr("not on Home") else ""), "action") { openSettingsPage("u:${f.id}") }
        }
        return mine.ifEmpty { listOf(SetRow(tr("Your folders"), tr("Hold OK on a channel, movie or series to put it in one"), "info")) } + listOfNotNull(
            SetRow(tr("Channel folders"), tr("Your provider's, in the guide, Channels and the switcher"), "value", shown(lib.categories)) { openSettingsPage(LIVE) },
            SetRow(tr("Movie folders"), tr("Your provider's, in Movies"), "value", shown(movieCats)) { openSettingsPage(VOD) }.takeIf { movieCats.isNotEmpty() },
            SetRow(tr("Series folders"), tr("Your provider's, in Series"), "value", shown(seriesCats)) { openSettingsPage(SERIES) }.takeIf { seriesCats.isNotEmpty() },
        )
    }

    /** One of the viewer's folders: its name, whether Home shows it, its place among theirs, and deleting it (OK twice). */
    private fun userFolderRows(id: Long): List<SetRow> {
        val all = repo.favs
        val at = all.indexOfFirst { it.id == id }
        val f = all.getOrNull(at) ?: return emptyList()
        val onHome = id !in offHome
        val sure = settings.sure == id
        return listOf(
            SetRow(tr("Rename"), f.name, "action") {
                prompt = Prompt(tr("Folders"), tr("Rename"), f.name, tr("The folder's new name")) { name ->
                    name.trim().takeIf { it.isNotEmpty() && it != f.name }?.let { scope.launch { repo.renameFolder(id, it) } }
                }
            },
            SetRow(tr("Show on Home"), tr("Under My folders. It stays in Channels, Movies, Series and the guide."), "toggle", on = onHome) {
                offHome = if (onHome) offHome + id else offHome - id
                repo.prefs.offHome = offHome
            },
            SetRow(tr("Move up"), tr("%d of %d", at + 1, all.size), "action") { scope.launch { if (!repo.moveFolder(id, -1)) toast(tr("Already first")) } },
            SetRow(tr("Move down"), tr("%d of %d", at + 1, all.size), "action") { scope.launch { if (!repo.moveFolder(id, 1)) toast(tr("Already last")) } },
            SetRow(
                tr(if (sure) "Press OK again to delete it" else "Delete folder"),
                if (sure) contentsOf(f) + " · " + tr("only the folder goes, not what is in it") else contentsOf(f),
                "action",
            ) {
                if (!sure) settings = settings.copy(sure = id)
                else scope.launch {
                    repo.deleteFolder(id)
                    if (id in offHome) { offHome = offHome - id; repo.prefs.offHome = offHome }
                    closeSettingsPage()
                    afterFoldersChanged()
                    toast(tr("Deleted %s", f.name))
                }
            },
        )
    }

    // ---------------------------------------------------------------- followed clubs and reminders

    /**
     * The pictures the background takes its colours from: the two crests of the match in focus, the
     * poster in focus, or the logo of the channel last watched.
     */
    fun backdropImages(): Pair<String?, String?> {
        fun crests(f: Fixture?) = f?.let { it.home.logo to it.away.logo } ?: (null to null)
        matchPanel?.let { return crests(football.fixture(it.id)) }
        return when (screen) {
            Screen.Football -> if (foot.tab == 0) crests(hubFocus()) else null to null
            Screen.Movies -> vod.items(true).getOrNull(vod.movies.i)?.poster to null
            Screen.Series -> vod.items(false).getOrNull(vod.series.i)?.poster to null
            Screen.MovieDetail -> vod.movie?.poster to null
            Screen.SeriesDetail -> vod.show?.poster to null
            // Home with nothing playing shows a picture of its own: the colours are that picture's.
            Screen.Home -> homeArt()?.let { art -> art.match?.let { crests(it) } ?: (art.poster to null) } ?: (channel(lastCh)?.logo to null)
            Screen.Channels, Screen.Guide, Screen.Play -> channel(if (screen == Screen.Play) play.ch else lastCh)?.logo to null
            else -> null to null
        }
    }

    /**
     * What Home shows where the picture would be while nothing plays: the followed clubs' match of the
     * next day or so, else the poster of what was being watched last. Null while something plays.
     */
    fun homeArt(): HomeArt? {
        if (player.status != PlayStatus.Idle) return null
        homeMatch()?.takeIf { it.kickoff - now < 36 * 60 * MINUTE }?.let { return HomeArt(match = it) }
        return homeContinue().firstOrNull()?.poster?.takeIf { it.isNotBlank() }?.let { HomeArt(poster = it) }
    }

    /** The followed clubs' match offered on Home: the one being played, else their next. */
    fun homeMatch(): Fixture? = if (football.hasKey) football.nextOurs(now) else null

    private fun playing(f: Fixture) = f.live || (now >= f.kickoff && football.inPlay(f, now))

    /** The day of [f], as far as it needs saying: nothing for today, "Tomorrow", "Sat", or "Sat 20 Dec" beyond the week (to tell two Saturdays apart). */
    private fun matchDate(f: Fixture): String = when {
        formatDay(f.kickoff) == formatDay(now) -> ""
        formatDay(f.kickoff) == formatDay(now + 24 * 60 * MINUTE) -> tr("Tomorrow")
        else -> java.text.SimpleDateFormat(if (f.kickoff - now < 6 * 24 * 60 * MINUTE) "EEE" else "EEE d MMM", Lang.locale).format(java.util.Date(f.kickoff)).replaceFirstChar { it.uppercase() }
    }

    /** "Live", "21:00", "Tomorrow 21:00" or "Sat 21:00". */
    fun matchWhen(f: Fixture): String = if (playing(f)) tr("Live") else listOf(matchDate(f), formatTime(f.kickoff)).filter { it.isNotEmpty() }.joinToString(" ")

    /** The two halves of [matchWhen] for Home's large display: "Live" or the kick-off time, and under it the day. */
    fun matchTime(f: Fixture): String = if (playing(f)) tr("Live") else formatTime(f.kickoff)
    fun matchDay(f: Fixture): String = if (playing(f)) tr("Being played now") else matchDate(f).ifEmpty { tr("Today") }

    /**
     * Goes to [f]: to the channel showing it when it is on or about to be ([watch]: whenever a channel is
     * known), else to its line in the Football screen.
     */
    private fun goToMatch(f: Fixture, watch: Boolean) {
        val c = football.channels[f.id]?.firstOrNull()
        matchPanel = null
        // A movie being watched is left the usual way, so that its place is kept.
        if (screen == Screen.Play && play.vod != null) vod.leave()
        if (c != null && !f.settled && (watch || now >= f.kickoff - 15 * MINUTE)) {
            playLive(c)
            if (football.fixtureOn(c, now) == null) pinned = c.key to f.id
            return
        }
        top(Screen.Football)
        football.refresh()
        val lines = hubLines()
        val i = lines.indexOfFirst { it is HubLine.Match && it.fixture.id == f.id }
        foot = foot.copy(z = "list", tab = 0, i = if (i >= 0) i else lines.indexOfFirst { it is HubLine.Match }.coerceAtLeast(0))
        // As cards: on that match's card, in the first row that has it.
        if (footballCards) hubCardRows().let { rows ->
            rows.forEachIndexed { r, row -> row.second.indexOfFirst { it.id == f.id }.let { if (it >= 0) { foot = foot.copy(cr = r, cc = it); return } } }
        }
    }

    /** A reminder can be asked for until kick-off. */
    fun canRemind(f: Fixture): Boolean = !f.started && !f.settled

    private fun reminderId(f: Fixture) = football.fixture(f.id)?.id ?: f.id

    /** Whether [f] will be reminded of: as the viewer chose for it, else because a followed club plays. */
    fun reminderOn(f: Fixture): Boolean = reminders.firstOrNull { reminderId(it.fixture) == f.id }?.on ?: (remindOurs && football.ours(f))

    private fun toggleReminder(f: Fixture) {
        val on = !reminderOn(f)
        reminders = reminders.filterNot { reminderId(it.fixture) == f.id } + Reminder(f, on)
        repo.prefs.matchReminders = encodeReminders(reminders)
        toast(tr(if (on) "Reminder set: 5 min before %s – %s" else "No reminder for %s – %s", f.home.label, f.away.label), 3200)
    }

    private fun closeMatchPrompt() { promptJob?.cancel(); matchPrompt = null }

    /** Puts the reminder for [f] on screen for a while; OK then goes to the match. */
    private fun remind(f: Fixture, at: Long) {
        promptJob?.cancel()
        matchPrompt = MatchPrompt(f, football.channels[f.id]?.firstOrNull(), at)
        promptJob = scope.launch { delay(25_000); matchPrompt = null }
    }

    /**
     * Shows the reminder of a match that is due one: asked for by the viewer, or played by a followed club.
     * Each match is reminded of once, and not at all when it is already the one being watched.
     */
    private fun checkReminders(t: Long) {
        if (matchPrompt != null || screen == Screen.Setup) return
        val asked = reminders.filter { it.on }.map { football.fixture(it.fixture.id) ?: it.fixture }
        val declined = reminders.filter { !it.on }.mapTo(HashSet()) { reminderId(it.fixture) }
        val ours = if (remindOurs) football.fixtures.filter { football.ours(it) && it.id !in declined } else emptyList()
        val due = (asked + ours).distinctBy { it.id }.filter { it.id !in reminded && reminderDue(it, t) }.minByOrNull { it.kickoff } ?: return
        reminded = (reminded + due.id).toList().takeLast(40).toSet()
        repo.prefs.reminded = reminded.joinToString(",")
        if (watchedFixture()?.id != due.id) remind(due, t)
    }

    /** From adb only: shows the reminder now for the next match listed, to see it without waiting for a kick-off. */
    fun testReminder() {
        scope.launch {
            while (!booted) delay(200)
            football.refresh()
            delay(3000)
            val t = System.currentTimeMillis()
            football.fixtures.filter { !it.settled }.minByOrNull { kotlin.math.abs(it.kickoff - t) }?.let { remind(it, t) } ?: toast(tr("No match listed to remind of"))
        }
    }

    /** A goal in a followed match that isn't the one on screen: say so, once the stream has had time to catch up. */
    private fun announceGoal(f: Fixture, homeScored: Boolean) {
        if (goalAlerts == 0 || screen == Screen.Setup || watchedFixture()?.id == f.id) return
        scope.launch {
            delay(footballDelay * 1000L)
            val scorer = if (homeScored) f.home.label else f.away.label
            toast(tr("GOAL %s", scorer) + "  ·  ${f.home.label} ${f.homeGoals ?: 0}–${f.awayGoals ?: 0} ${f.away.label}${football.clock(f).let { if (it.isNotEmpty()) "  $it" else "" }}", 6000)
        }
    }

    private fun startTab(id: Int): Int =
        if (football.fixture(id)?.let { !it.started && !football.inPlay(it) } == true) MATCH_TABS.indexOf("Form") else 0

    /** [head] opens the panel with the focus on the match itself, ready for ◀ ▶ to pick another one. */
    fun openMatch(id: Int, head: Boolean = false) {
        // Before kick-off there is nothing to summarise: open on what is known about the two sides.
        matchPanel = MatchPanelState(id, tab = startTab(id), head = head)
        if (screen == Screen.Play) play = play.copy(osd = false)
        pinMatch(id)
        matchDemand()
    }

    /**
     * Chosen from a channel Tuner didn't recognise as showing a match: that match is the one followed from there.
     * Not a match shown again, which the guide gives and takes away with its programme.
     */
    private fun pinMatch(id: Int) {
        if (screen != Screen.Play || play.vod != null) return
        val c = channel(play.ch) ?: return
        if (football.fixtureOn(c, now) == null && rerun() == null) pinned = c.key to id
    }

    /**
     * Asks for what the open match panel shows, no more often than it can change: a finished match once
     * (then it is kept), a match in play every two minutes, an upcoming one only for its line-ups in the last hour.
     */
    private fun matchDemand() {
        val open = matchPanel ?: return
        val f = football.fixture(open.id) ?: return
        val t = System.currentTimeMillis()
        val still = MATCH_TABS[open.tab].let { it == "Line-ups" || it == "Form" } // tabs that don't move during a match
        when {
            f.settled -> if (f.finished) football.refreshDetail(open.id, 60 * MINUTE)
            t >= f.kickoff -> football.refreshDetail(open.id, if (still) 10 * MINUTE else 2 * MINUTE)
            f.kickoff - t < 60 * MINUTE && !football.lineupsKnown(open.id) -> football.refreshDetail(open.id, 10 * MINUTE)
        }
    }

    private fun kMatch(k: Key) {
        val m = matchPanel ?: return
        if (k == Key.Back) { matchPanel = null; if (screen == Screen.Play) showOsd(); return }
        if (m.head) {
            when (k) {
                Key.Left, Key.Right -> {
                    val list = football.fixtures
                    val next = list.getOrNull(list.indexOfFirst { it.id == m.id } + if (k == Key.Left) -1 else 1) ?: return
                    val tab = startTab(next.id).let { if (it != 0 || MATCH_TABS[m.tab] == "Form") it else m.tab }
                    matchPanel = MatchPanelState(next.id, tab = tab, head = true)
                    pinMatch(next.id)
                    // Passing over a match costs nothing: its data is asked for once the viewer stops on it.
                    matchSwitchedAt = System.currentTimeMillis()
                    matchJob?.cancel()
                    matchJob = scope.launch { delay(1200); matchDemand() }
                }
                Key.Down, Key.Ok -> matchPanel = m.copy(head = false)
                else -> Unit
            }
            return
        }
        when (k) {
            Key.Left, Key.Right -> { matchPanel = m.copy(tab = (m.tab + if (k == Key.Left) -1 else 1).coerceIn(0, MATCH_TABS.size - 1), scroll = 0); matchDemand() }
            Key.Up -> matchPanel = if (m.scroll == 0 && football.fixtures.size > 1) m.copy(head = true) else m.copy(scroll = (m.scroll - 1).coerceAtLeast(0))
            Key.Down -> matchPanel = m.copy(scroll = (m.scroll + 1).coerceIn(0, maxOf(0, matchScrollMax)))
            else -> Unit
        }
    }

    /**
     * Keeps football data current while spending as few of the day's 100 free calls as it can. Nothing is
     * asked unless somebody is looking: the hub gets every score in play from one shared call, at most every
     * five minutes and only while the remote is in use; an open match panel gets that match (see [matchDemand]);
     * a match merely being watched gets a look every ten minutes, so its figures are there when asked for.
     */
    private fun footballTick() {
        if (!booted || !football.hasKey) return
        val t = System.currentTimeMillis()
        football.tick(t)
        val livePlay = screen == Screen.Play && play.vod == null
        val hub = screen == Screen.Football
        // The lists come from memory and disk: the service is only asked when a day is missing or due.
        // A followed club or a reminder is a reason to have them too, wherever the viewer is.
        val wanted = screen != Screen.Setup && (football.favourites.isNotEmpty() || reminders.any { it.on })
        // The strip of the other scores is the hub's list of matches seen from the picture: it is kept up to date the same way.
        val strip = livePlay && play.scores
        if (hub || livePlay || matchPanel != null || wanted) football.refresh(results = hub || strip)
        checkReminders(t)
        val watched = if (livePlay) watchedFixture() else null
        if (matchPanel != null) {
            if (t - matchSwitchedAt > 1500) matchDemand()
        } else if (watched != null && football.inPlay(watched, t) && t - watchSince > 20_000) {
            football.refreshDetail(watched.id, 10 * MINUTE, background = true)
        }
        if (strip || (hub && foot.tab == 0 && matchPanel == null && t - lastKeyAt < 10 * MINUTE)) football.refreshLive(5 * MINUTE, clock = true)
        // The other matches' scores, for the goal alerts: from the scores service where it follows them (free),
        // and the same shared call every ten minutes.
        else if (livePlay && (goalAlerts == 2 || (goalAlerts == 1 && watched != null))) { football.refreshScores(2 * MINUTE); football.refreshLive(10 * MINUTE) }
    }

    /** From Settings, or handed over by adb. [base] is a test hook for another data address. */
    fun setFootballKey(key: String, base: String? = null) {
        scope.launch {
            val changed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val changed = repo.prefs.footballKey != key.trim() || (base != null && repo.prefs.footballBase != base)
                repo.prefs.footballKey = key
                if (base != null) repo.prefs.footballBase = base
                changed
            }
            // The same key again must not throw the stored fixtures away: each refetch costs one of the day's calls.
            if (changed) { football.reset(); football.refresh() }
        }
    }

    fun setFootballDataKey(key: String) {
        scope.launch {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repo.prefs.footballDataKey = key }
            loadHubTab()
        }
    }

    /** The second guide's address (empty: none). What is in memory is dropped, so every screen asks for its guide afresh. */
    fun setExtraGuide(url: String) {
        if (url.trim() == repo.prefs.extraGuide) return
        repo.prefs.extraGuide = url
        epg.reset()
        toast(tr(if (url.isBlank()) "Second guide removed" else "Second guide set · it fills in as you browse"))
    }

    fun setPrompt(text: String) { prompt = prompt?.copy(value = text) }

    private fun closePrompt() {
        val p = prompt ?: return
        prompt = null
        p.onDone(p.value.trim())
    }

    // ---------------------------------------------------------------- search

    /** One key of the on-screen keyboard, a letter typed on a real one, or "DEL" / "CLEAR". */
    fun typeChar(c: String) {
        val q = search
        val text = when (c) {
            "DEL" -> q.q.dropLast(1)
            "CLEAR" -> ""
            else -> (q.q + c).take(24)
        }
        search = q.copy(q = text, r = 0, z = if (q.z == "nav") "kb" else q.z)
        runSearch(text)
    }

    private fun runSearch(text: String) {
        searchJob?.cancel()
        programmes.search(text)
        val needle = text.trim()
        if (needle.length < 2) { searchResults = emptyList(); return }
        searchJob = scope.launch {
            delay(250) // typing with a remote is slow; no point searching on every letter
            val channels = repo.library.visibleChannels.asSequence().filter { it.name.contains(needle, ignoreCase = true) }.take(5).toList()
            val like = "%" + needle.replace("%", "").replace("_", " ") + "%"
            val (movies, shows) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repo.dao.searchMovies(like, 6) to repo.dao.searchSeries(like, 6) }
            searchResults = channels.map { c -> SearchResult(tr("CHANNEL"), c.name, listOfNotNull(c.num.toString(), epg.cache[c.key]?.let { l -> l.firstOrNull { it.start <= now && it.end > now }?.title }).joinToString(" · ")) { playLive(c) } } +
                movies.map { m -> val t = com.perso.tuner.data.parseTitle(m.name); SearchResult(tr("MOVIE"), t.name, listOfNotNull(m.year ?: t.year).plus(t.tags).joinToString(" · ")) { vod.openMovie(m.id) } } +
                shows.map { s -> val t = com.perso.tuner.data.parseTitle(s.name); SearchResult(tr("SERIES"), t.name, listOfNotNull(s.year ?: t.year).plus(t.tags).joinToString(" · ")) { vod.openSeries(s.id) } }
            epg.request(channels)
        }
    }

    private fun kSearch(k: Key): Boolean {
        val q = search
        if (q.z == "nav") {
            if (k == Key.Down) { search = q.copy(z = "kb"); return true }
            return navKey(q.nav, k) { search = q.copy(nav = it) }
        }
        if (k == Key.Back) { top(Screen.Home); home = home.copy(z = "nav", nav = 0); return true }
        val res = programmes.results()
        if (q.z == "res") {
            when (k) {
                Key.Up, Key.Down -> search = q.copy(r = (q.r + if (k == Key.Up) -1 else 1).coerceIn(0, maxOf(0, res.size - 1)))
                Key.Left -> search = q.copy(z = "kb")
                Key.Ok -> res.getOrNull(q.r)?.go?.invoke()
                else -> Unit
            }
            return true
        }
        // The keyboard: six rows of six keys, then Space / Delete / Clear.
        val i = q.i
        val row = if (i < 36) i / 6 else 6
        val col = if (i < 36) i % 6 else i - 36
        when (k) {
            Key.Left -> if (col > 0) search = q.copy(i = i - 1)
            Key.Right -> if (if (row < 6) col < 5 else col < 2) search = q.copy(i = i + 1) else if (res.isNotEmpty()) search = q.copy(z = "res", r = 0)
            Key.Up -> search = when (row) {
                0 -> q.copy(z = "nav", nav = navIndex(Screen.Search))
                6 -> q.copy(i = 30 + col * 2)
                else -> q.copy(i = i - 6)
            }
            Key.Down -> if (row == 5) search = q.copy(i = 36 + col / 2) else if (row < 5) search = q.copy(i = i + 6)
            Key.Ok -> typeChar(if (i < 36) SEARCH_KEYS[i].toString() else listOf(" ", "DEL", "CLEAR")[col])
            else -> Unit
        }
        return true
    }

    // ---------------------------------------------------------------- settings

    fun settingsRows(cat: Int): List<SetRow> {
        val p = repo.playlist
        val lib = repo.library
        return when (SET_CATEGORIES[cat].name) {
            "Playlist" -> listOf(
                SetRow(
                    p?.name?.ifBlank { null } ?: tr("Playlist"),
                    listOfNotNull(
                        if (p?.isXtream == true) "Xtream Codes" else "M3U", plural(lib.channels.size, "%d channel", "%d channels"),
                        plural(repo.vod.movies, "%d movie", "%d movies").takeIf { repo.vod.movies > 0 }, (if (repo.vod.series == 1) trc("one", "%d series", 1) else tr("%d series", repo.vod.series)).takeIf { repo.vod.series > 0 },
                        tr("loading movies and series…").takeIf { repo.vodSync.running },
                    ).joinToString(" · "),
                    "info", tr("Active"),
                ),
                SetRow(tr("Update now"), tr("Last update %s", p?.updatedAt?.takeIf { it > 0 }?.let(::formatDateTime) ?: tr("never")), "action") { updatePlaylist() },
                SetRow(tr("Update automatically"), tr("Channels, movies and series, once a day in the background while Tuner is open"), "toggle", on = autoUpdate) {
                    autoUpdate = !autoUpdate; repo.prefs.autoUpdate = autoUpdate
                },
                catchupRow(lib.channels),
                SetRow(
                    tr("Second guide"), tr("A public XMLTV guide of your choice, for the channels your provider has no programmes for"),
                    "value", repo.prefs.extraGuide.let { if (it.isBlank()) tr("Not set") else it.substringAfter("://").substringBefore('/') },
                ) {
                    prompt = Prompt(tr("Playlist"), tr("Second guide"), repo.prefs.extraGuide, tr("The address of an XMLTV file (.xml or .xml.gz). Leave empty for none.")) { setExtraGuide(it) }
                },
                SetRow(tr("Replace playlist"), tr("Sign in to another provider. Your folders are kept."), "action") {
                    go(Screen.Setup); setup = SetupState(step = 1, type = if (p?.isXtream == false) 0 else 1)
                },
            )
            "Folders" -> folderRows()
            "Playback" -> listOfNotNull(
                SetRow(tr("Sound language"), tr("Chosen when a channel, movie or episode comes in several languages"), "value", languageName(audioLanguage)) {
                    audioLanguage = LANGUAGES[(LANGUAGES.indexOf(audioLanguage) + 1) % LANGUAGES.size]
                    repo.prefs.audioLanguage = audioLanguage; applyTrackPreferences()
                },
                SetRow(
                    tr("Subtitles"),
                    listOf(
                        tr("On by themselves only when the sound is in another language (original versions)"),
                        tr("Always on in %s when a video has them", languageName(audioLanguage)), tr("Never on by themselves; the player's button still works"),
                    )[subtitleMode.coerceIn(0, 2)],
                    "value", listOf(tr("Auto"), trc("subtitles", "Always"), trc("subtitles", "Off"))[subtitleMode.coerceIn(0, 2)],
                ) { subtitleMode = (subtitleMode + 1) % 3; repo.prefs.subtitleMode = subtitleMode; applyTrackPreferences() },
                SetRow(tr("Start on last channel"), tr("Open the last watched channel at launch"), "toggle", on = startOnLast) {
                    startOnLast = !startOnLast; repo.prefs.startOnLastChannel = startOnLast
                },
                SetRow(tr("Small picture while browsing"), tr("Football, films, series, search and settings: the channel goes on in a corner. OK on it brings it back full screen."), "toggle", on = miniOn) {
                    miniOn = !miniOn; repo.prefs.miniWindow = miniOn
                    // Turned off from Settings, which is one of the window's screens: the channel stops as it would have.
                    if (!miniOn && play.vod == null) closePicture()
                },
                // Seen at once: Settings is one of the window's screens.
                SetRow(tr("Small picture size"), tr("Large takes an eighth of the screen, over a corner of it."), "value", listOf(trc("size", "Small"), trc("size", "Medium"), trc("size", "Large"))[miniSize.coerceIn(0, 2)]) {
                    miniSize = (miniSize + 1) % 3; repo.prefs.miniSize = miniSize
                }.takeIf { miniOn },
                SetRow(tr("Stream format"), tr("MPEG-TS works with most providers. Try HLS if channels stutter or don't open."), "value", if (liveFormat == "ts") "MPEG-TS" else "HLS") {
                    liveFormat = otherFormat; repo.prefs.liveFormat = liveFormat
                }.takeIf { hasAltFormat },
                screenRates().let { rates ->
                    val offer = rates.joinToString(", ") { hz(it) }
                    SetRow(
                        tr("Match the screen to the video"),
                        if (rates.size < 2) tr("This screen only runs at %s Hz: there is nothing to switch to", rates.firstOrNull()?.let(::hz) ?: "?")
                        else tr("The screen takes the rhythm of what plays (50 Hz for French TV, 24 Hz for films). This screen offers %s Hz.", offer),
                        "toggle", on = matchRate,
                    ) { matchRate = !matchRate; repo.prefs.matchRate = matchRate }
                },
                SetRow(
                    tr("Close to live"),
                    tr("Live TV plays slightly faster for a minute after a channel opens, then stays about 4 s behind the provider instead of 15."),
                    "toggle", on = closeToLive,
                ) { closeToLive = !closeToLive; player.closeToLive = closeToLive; repo.prefs.closeToLive = closeToLive },
                SetRow(tr("Night sound"), tr("Lifts voices and holds loud passages down: for late evenings, and films whose dialogue is too quiet."), "toggle", on = nightSound) { toggleNightSound() },
                SetRow(
                    tr("Sound delay"), tr("For lips and voices out of step. Set it while watching, from the last button of the player's bar. OK here resets it."),
                    "value", soundDelayLabel(),
                ) { nudgeSound(0) },
            )
            "Football" -> listOf(
                SetRow(
                    tr("API-Football key"), tr("Your own free key from api-football.com: fixtures, scores, line-ups and match stats"),
                    "value", if (football.hasKey) trc("key", "Set") else trc("key", "Not set"),
                ) {
                    prompt = Prompt(tr("Football"), tr("API-Football key"), repo.prefs.footballKey, tr("Paste or type the key from your API-Football dashboard")) { setFootballKey(it) }
                },
                SetRow(
                    tr("football-data.org key"), tr("A second free key with no daily limit: tables, top scorers, and scores for five leagues and the Champions League"),
                    "value", if (football.hasTablesKey) trc("key", "Set") else trc("key", "Not set"),
                ) {
                    prompt = Prompt(tr("Football"), tr("football-data.org key"), repo.prefs.footballDataKey, tr("Paste or type the token from football-data.org's e-mail")) { setFootballDataKey(it) }
                },
                SetRow(
                    tr("Matches shown as"), tr("Cards put a featured match first, then a row for each day; the list is one line per match with its channels beside it."),
                    "value", tr(if (footballCards) "Cards" else "List"),
                ) { footballCards = !footballCards; repo.prefs.footballCards = footballCards },
                SetRow(tr("Data delay"), tr("Holds match data back so a goal isn't announced before your stream shows it"), "value", if (footballDelay == 0) trc("delay", "None") else "$footballDelay s") {
                    footballDelay = FOOTBALL_DELAYS[(FOOTBALL_DELAYS.indexOf(footballDelay) + 1) % FOOTBALL_DELAYS.size]
                    repo.prefs.footballDelay = footballDelay
                },
                SetRow(
                    tr("Goal alerts"),
                    listOf(
                        tr("No alert when another followed match scores"),
                        tr("Other matches' goals are announced while you watch a followed match (one call every 10 minutes)"),
                        tr("Other matches' goals are announced whenever live TV is on (one call every 10 minutes while matches are played)"),
                    )[goalAlerts.coerceIn(0, 2)],
                    "value", listOf(trc("alerts", "Off"), tr("During a match"), trc("alerts", "Always"))[goalAlerts.coerceIn(0, 2)],
                ) { goalAlerts = (goalAlerts + 1) % 3; repo.prefs.goalAlerts = goalAlerts },
                SetRow(tr("Calls left today"), football.error ?: football.callsToday().let { if (it.isEmpty()) tr("Of the free plan's 100 a day. Tuner keeps what it has read and only asks again while a match is played and you are looking.") else tr("Tuner's calls today: %s", it) }, "info", football.remaining?.toString() ?: "—"),
                SetRow(
                    tr("Match reminders"),
                    tr(if (remindOurs) "A prompt 5 minutes before your teams' matches, and before those you mark in Football" else "A prompt 5 minutes before the matches you mark in Football: ▶ on a match, then Remind me"),
                    "value", tr(if (remindOurs) "My teams" else "Marked only"),
                ) { remindOurs = !remindOurs; repo.prefs.remindOurs = remindOurs },
                SetRow(
                    tr("Favourite teams"),
                    tr(if (football.favourites.isEmpty()) "None yet. In Football, press OK on a team in Tables; or ▶ on a match, then ▲ to reach its two teams." else "Their matches come first in Football and on Home. OK on a team below stops following it."),
                    "info", football.favourites.size.toString(),
                ),
            ) + football.favourites.map { fav ->
                SetRow(teamName(fav.name), tr("OK to stop following"), "action") {
                    football.unfollow(fav)
                    toast(tr("No longer following %s", teamName(fav.name)))
                    settings = settings.copy(i = settings.i.coerceAtMost(settingsRows(settings.cat).size - 1))
                }
            }
            "Appearance" -> listOfNotNull(
                Lang.choice.let { choice ->
                    SetRow(tr("Language"), tr("The language of Tuner's own screens. Automatic follows the TV's language."), "value", when (choice) { "fr" -> "Français"; "en" -> "English"; else -> tr("Automatic") }) {
                        val next = when (choice) { "" -> "fr"; "fr" -> "en"; else -> "" }
                        Lang.choice = next; repo.prefs.language = next
                    }
                },
                SetRow(
                    tr("Background"),
                    listOf(
                        tr("Two soft glows in opposite corners"), tr("Four neighbouring colours, one in each corner"), tr("One colour sliding into the dark, corner to corner"),
                        tr("Dark above, light rising from the bottom"), tr("One flat dark colour"), tr("Plain black: the lightest, and the kindest to an OLED screen"),
                    )[backdrop] + ". " + tr("Shown wherever no picture plays."),
                    "value", tr(BACKDROPS[backdrop]),
                ) { backdrop = (backdrop + 1) % BACKDROPS.size; repo.prefs.backdrop = backdrop },
                SetRow(tr("Background colour"), tr("Automatic takes the colours of what is in focus (a match's two clubs, a poster), or pick one for every screen"), "value", tr(BACKDROP_HUES[backdropHue].first)) {
                    backdropHue = (backdropHue + 1) % BACKDROP_HUES.size; repo.prefs.backdropHue = backdropHue
                }.takeIf { BACKDROPS[backdrop] != "Black" },
                SetRow(
                    tr("Panel style"), tr("Glass takes the colour of what is behind it; dark glass reads better over a bright picture; solid is the lightest."),
                    "value", tr(if (!glass) "Solid" else if (glassClear) "Glass" else "Dark glass"),
                ) {
                    // Glass, then dark glass, then solid.
                    if (!glass) { glass = true; glassClear = true } else if (glassClear) glassClear = false else glass = false
                    repo.prefs.glass = glass; repo.prefs.glassClear = glassClear
                },
                SetRow(tr("Glass blur"), tr("How much the picture behind a panel is blurred"), "value", listOf(tr("Light"), tr("Medium"), tr("Strong"))[glassBlur.coerceIn(0, 2)]) {
                    glassBlur = (glassBlur + 1) % 3; repo.prefs.glassBlur = glassBlur
                }.takeIf { glass },
                SetRow(tr("Motion"), tr("The background drifts slowly and LIVE badges breathe. Off is the lightest for the TV."), "toggle", on = motion) { motion = !motion; repo.prefs.motion = motion },
                SetRow(tr("Show clock"), tr("Top-right corner"), "toggle", on = showClock) { showClock = !showClock; repo.prefs.showClock = showClock },
            )
            else -> listOf(
                SetRow(tr("Version"), tr("Tuner for Android TV"), "info", BuildConfig.VERSION_NAME),
                updateRow(),
                SetRow(tr("Device"), "", "info", android.os.Build.MODEL),
            )
        }
    }

    /** The line of Settings › About that says where the app stands with its updates, and acts on it. */
    private fun updateRow(): SetRow = when (val s = updater.state) {
        UpdateState.UpToDate -> SetRow(
            tr("Check for updates"),
            if (updater.checkedAt == 0L) tr("New versions come from the project's GitHub releases") else tr("This is the latest version · checked at %s", formatTime(updater.checkedAt)),
            "action",
        ) {
            toast(tr("Looking for a new version…"))
            scope.launch {
                when (updater.check()) {
                    true -> Unit // the line itself now offers it
                    false -> toast(tr("Tuner is up to date"))
                    null -> toast(tr("GitHub didn't answer. Try again in a moment."))
                }
            }
        }
        is UpdateState.Available -> SetRow(tr("Install version %s", s.release.version), tr("Downloads it, then Android asks you to confirm"), "action") { installUpdate(s.release) }
        is UpdateState.Downloading -> SetRow(tr("Downloading version %s", s.release.version), tr("The installer opens when it is done"), "info", "${s.percent} %")
        is UpdateState.NeedsPermission -> SetRow(tr("Allow Tuner to install updates"), tr("Android asks this once: switch Tuner on in the screen that opens, then come back"), "action") { installUpdate(s.release) }
        is UpdateState.Failed -> SetRow(tr("Try the update again"), tr("Version %s didn't download: %s", s.release.version, s.message), "action") { installUpdate(s.release) }
    }

    private fun installUpdate(release: AppRelease) {
        scope.launch { updater.install(release) }
    }

    /** At launch, then a few times a day: says once when a new version is out, and stays quiet otherwise. */
    private fun lookForUpdate() {
        if (!updater.due(System.currentTimeMillis())) return
        scope.launch {
            val before = updater.state
            if (updater.check() == true && before is UpdateState.UpToDate) {
                (updater.state as? UpdateState.Available)?.let { toast(tr("Tuner %s is out  ·  Settings › About to install it", it.release.version), 5000) }
            }
        }
    }

    /** Hiding a folder can pull the rug from under the guide, the channel list and the switcher. */
    private fun afterFoldersChanged() {
        if (folderIndex(guide.folder) < 0) setGuideFolder(folders.firstOrNull { it.ref != FolderRef.All && it.count > 0 }?.ref ?: FolderRef.All)
        if (folderIndex(play.folder) < 0) play = play.copy(folder = FolderRef.All)
        ch = ch.copy(tree = ch.tree.coerceIn(0, maxOf(0, folders.size - 1)), i = 0)
    }

    private fun updatePlaylist() {
        val p = repo.playlist ?: return
        if (repo.sync.running) return
        toast(tr("Updating playlist…"))
        scope.launch {
            if (repo.sync(p)) { epg.reset(); afterFoldersChanged(); toast(tr("Playlist updated") + " · " + plural(repo.library.channels.size, "%d channel", "%d channels")); syncVod() }
            else toast(repo.sync.error ?: tr("Update failed"))
        }
    }

    private fun kSettings(k: Key): Boolean {
        val st = settings
        if (st.z == "nav") {
            if (k == Key.Down) { settings = st.copy(z = "cat"); return true }
            return navKey(st.nav, k) { settings = st.copy(nav = it) }
        }
        // Back leaves a page of the section first (a folder, a kind of provider folder), then Settings.
        if (k == Key.Back && st.z == "rows" && st.page.isNotEmpty()) { closeSettingsPage(); return true }
        if (k == Key.Back) { top(Screen.Home); home = home.copy(z = "nav", nav = 0); return true }
        val rows = settingsRows(st.cat)
        // A folder deleted meanwhile (from here, or its page left open): back to the section.
        if (st.page.isNotEmpty() && rows.isEmpty()) { closeSettingsPage(); return true }
        if (st.z == "cat") {
            when (k) {
                Key.Up -> settings = if (st.cat == 0) st.copy(z = "nav", nav = navIndex(Screen.Settings)) else st.copy(cat = st.cat - 1, page = "", sure = 0)
                Key.Down -> settings = st.copy(cat = minOf(SET_CATEGORIES.size - 1, st.cat + 1), page = "", sure = 0)
                Key.Right, Key.Ok -> if (rows.isNotEmpty()) settings = st.copy(z = "rows", i = 0)
                else -> Unit
            }
            return true
        }
        when (k) {
            Key.Up, Key.Down -> settings = st.copy(i = (st.i + if (k == Key.Up) -1 else 1).coerceIn(0, rows.size - 1), sure = 0)
            Key.Left -> if (st.page.isNotEmpty()) closeSettingsPage() else settings = st.copy(z = "cat")
            Key.Ok -> rows.getOrNull(st.i)?.act?.invoke()
            else -> Unit
        }
        return true
    }

    // ---------------------------------------------------------------- setup

    private fun valuesOf(p: Playlist) =
        if (p.isXtream) listOf(p.name, p.server, p.user, p.pass) else listOf(p.name, p.url, p.epgUrl)

    private fun openSetup(clearHistory: Boolean) {
        if (clearHistory) hist = emptyList()
        setup = SetupState()
        show(Screen.Setup)
    }

    fun setField(index: Int, value: String) {
        val v = setup.values.toMutableList()
        if (index in v.indices) { v[index] = value; setup = setup.copy(values = v, error = null) }
    }

    /** Leaves the text field. [move] goes to the next field (IME "next"), or stays on this one. */
    fun endEdit(move: Int = 0) {
        val n = SETUP_TYPES[setup.type].fields.size
        setup = setup.copy(editing = false, i = (setup.i + move).coerceIn(0, n))
    }

    /** The keyboard's "next": carry on typing in the following field, or land on Connect after the last one. */
    fun nextField() {
        val n = SETUP_TYPES[setup.type].fields.size
        setup = if (setup.i + 1 < n) setup.copy(i = setup.i + 1) else setup.copy(editing = false, i = n, bi = 1)
    }

    private fun kSetup(k: Key): Boolean {
        val u = setup
        val type = SETUP_TYPES[u.type]
        val n = type.fields.size
        when (u.step) {
            1 -> when (k) {
                Key.Left, Key.Right -> setup = u.copy(type = (u.type + if (k == Key.Left) -1 else 1).coerceIn(0, SETUP_TYPES.size - 1))
                Key.Ok -> {
                    // Editing the provider you already have starts from what you typed last time.
                    val current = repo.playlist?.takeIf { it.isXtream == (u.type == 1) }
                    val values = current?.let(::valuesOf) ?: List(n) { i -> if (i == 0) type.fields[0].hint else "" }
                    setup = u.copy(step = 2, i = if (current == null) 1 else n, bi = 1, values = values, error = null)
                }
                Key.Back -> return back()
                else -> Unit
            }
            2 -> if (u.editing) {
                when (k) {
                    Key.Back -> endEdit()
                    Key.Up -> if (u.i > 0) setup = u.copy(i = u.i - 1)
                    Key.Down, Key.Ok -> nextField()
                    else -> Unit
                }
            } else when (k) {
                Key.Back -> setup = u.copy(step = 1)
                Key.Up, Key.Down -> setup = u.copy(i = (u.i + if (k == Key.Up) -1 else 1).coerceIn(0, n))
                Key.Left, Key.Right -> if (u.i == n) setup = u.copy(bi = if (k == Key.Left) 0 else 1)
                Key.Ok -> when {
                    u.i < n -> setup = u.copy(editing = true)
                    u.bi == 0 -> setup = u.copy(step = 1)
                    else -> submitSetup()
                }
                else -> Unit
            }
            else -> {
                val s = repo.sync
                when {
                    s.error != null && (k == Key.Ok || k == Key.Back) -> setup = u.copy(step = 2, i = n, bi = 1)
                    s.done && k == Key.Ok -> {
                        epg.reset()
                        player.stop()
                        lastCh = channel(lastCh)?.key
                        enterApp(autoPlay = false)
                        toast(tr("Playlist added"))
                        // First thing to do with a new playlist is to pick something to watch.
                        hist = listOf(Screen.Home)
                        show(Screen.Channels)
                        ch = ch.copy(z = "tree")
                    }
                    else -> Unit
                }
            }
        }
        return true
    }

    private fun submitSetup() {
        val u = setup
        val v = u.values.map { it.trim() }
        val playlist = if (u.type == 1) {
            val server = normalizeServer(v[1]) ?: return fail(tr("Enter the server address, like http://host:8080"))
            if (v[2].isEmpty() || v[3].isEmpty()) return fail(tr("Enter the username and password from your provider"))
            Playlist(Playlist.XTREAM, v[0].ifEmpty { tr("My provider") }, server = server, user = v[2], pass = v[3])
        } else {
            if (!v[1].startsWith("http://", true) && !v[1].startsWith("https://", true)) return fail(tr("Enter the playlist address, starting with http:// or https://"))
            if (v[2].isNotEmpty() && !v[2].startsWith("http", true)) return fail(tr("The guide address must start with http:// or https://"))
            Playlist(Playlist.M3U, v[0].ifEmpty { tr("My playlist") }, url = v[1], epgUrl = v[2])
        }
        setup = u.copy(step = 3, error = null)
        runSync(playlist)
    }

    private fun fail(message: String) {
        setup = setup.copy(error = message)
    }

    private fun runSync(p: Playlist) {
        scope.launch {
            if (repo.sync(p)) { vod.reset(); syncVod() }
        }
    }

    // ---------------------------------------------------------------- lifecycle

    /** The app left the screen: free the provider connection. */
    fun onStop() {
        streamJob?.cancel()
        if (play.vod != null) { vod.save(); resumeAt = player.position }
        player.stop()
    }

    private var resumeAt = 0L

    /** Back on screen: pick the channel up again if we were watching. */
    fun onStart() {
        now = System.currentTimeMillis()
        if (!booted) return
        scope.launch { updater.resume() }
        lookForUpdate()
        play.vod?.let { v ->
            if (screen == Screen.Play) { player.play(v.url, live = false, startAt = resumeAt); showOsd() }
            return
        }
        val c = channel(play.ch) ?: return
        if (screen == Screen.Play || screen == Screen.Channels || screen == Screen.Guide) {
            startStream(c, play.alt, debounce = false)
            if (screen == Screen.Play) { play = play.copy(osd = true); armOsd() }
        }
    }
}
