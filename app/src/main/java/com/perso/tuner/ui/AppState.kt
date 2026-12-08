package com.perso.tuner.ui

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.perso.tuner.BuildConfig
import com.perso.tuner.data.AppRelease
import com.perso.tuner.data.Channel
import com.perso.tuner.data.Epg
import com.perso.tuner.data.Fixture
import com.perso.tuner.data.FolderRef
import com.perso.tuner.data.Football
import com.perso.tuner.data.TABLE_COMPETITIONS
import com.perso.tuner.data.Playlist
import com.perso.tuner.data.Prog
import com.perso.tuner.data.Reminder
import com.perso.tuner.data.decodeReminders
import com.perso.tuner.data.encodeReminders
import com.perso.tuner.data.reminderDue
import com.perso.tuner.data.Repo
import com.perso.tuner.data.UpdateState
import com.perso.tuner.data.Updater
import com.perso.tuner.data.normalizeServer
import com.perso.tuner.player.PlayStatus
import com.perso.tuner.player.TunerPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Screen { Home, Guide, Channels, Movies, Series, MovieDetail, SeriesDetail, Football, Search, Play, Settings, Setup }
enum class Key { Up, Down, Left, Right, Ok, Back, Menu, ChUp, ChDown, PlayPause }

data class FolderEntry(val ref: FolderRef, val name: String, val count: Int)

data class HomeState(val z: String = "hero", val i: Int = 0, val nav: Int = 0)
data class GuideState(val folder: FolderRef = FolderRef.All, val r: Int = 0, val t: Long = 0, val win: Long = 0, val z: String = "grid", val fi: Int = 0)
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
)

data class SettingsState(val z: String = "cat", val nav: Int = 0, val cat: Int = 0, val i: Int = 0)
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
data class FootballState(val z: String = "list", val nav: Int = 0, val i: Int = 0, val tab: Int = 0, val comp: Int = 0, val row: Int = 0, val side: Int = 0, val team: Int = 0)

/** The picture Home shows while nothing plays: a match of the followed clubs, or a poster. */
data class HomeArt(val match: Fixture? = null, val poster: String? = null)

/** The reminder on screen: [fixture] is about to start (or has), [channel] shows it, and it appeared at [at]. */
data class MatchPrompt(val fixture: Fixture, val channel: Channel?, val at: Long)

val HUB_TABS = listOf("Matches", "Tables", "Top scorers")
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

val SETUP_TYPES = listOf(
    SetupType(
        Icons.Link, "M3U playlist", "Paste a playlist URL. Add an XMLTV link for the guide.",
        listOf(SetupField("Playlist name", "My playlist"), SetupField("Playlist URL", "http://…"), SetupField("Guide (XMLTV) URL · optional", "http://…")),
    ),
    SetupType(
        Icons.Key, "Xtream Codes", "Server, username and password from your provider. Guide included.",
        listOf(SetupField("Playlist name", "My provider"), SetupField("Server URL", "http://host:port"), SetupField("Username", ""), SetupField("Password", "", secret = true)),
    ),
)

val SET_CATEGORIES = listOf(
    SetCategory("Playlist", Icons.Library),
    SetCategory("Folders", Icons.Folder),
    SetCategory("Playback", Icons.PlayCircle),
    SetCategory("Football", Icons.Football),
    SetCategory("Appearance", Icons.Palette),
    SetCategory("About", Icons.Info),
)

val LANGUAGES = listOf("fr", "en", "es", "de", "it", "pt", "ar")
fun languageName(code: String): String = java.util.Locale(code).let { it.getDisplayLanguage(it) }.replaceFirstChar { c -> c.uppercase() }

const val MINUTE = 60_000L
const val GUIDE_WINDOW = 150 * MINUTE
const val GUIDE_ROWS = 7
const val CHANNEL_ROWS = 8
const val SWITCHER_ROWS = 7
const val RECENT_COUNT = 5
const val TREE_ROWS = 16
const val SETTINGS_ROWS = 6

/** First visible index of a list that keeps the focused row [lead] rows from the top while scrolling. */
fun windowTop(focus: Int, total: Int, visible: Int, lead: Int = 3): Int = (focus - lead).coerceIn(0, maxOf(0, total - visible))

/**
 * All navigation and focus logic, driven by remote keys. It mirrors the state machine of the HTML
 * prototype: every screen keeps a "zone" and an index, and the composables only draw that state.
 * Nothing here relies on Compose focus, which keeps long lists cheap and focus memory trivial.
 */
class AppState(val repo: Repo, val epg: Epg, val player: TunerPlayer, val football: Football, val updater: Updater, internal val scope: CoroutineScope) {
    val vod = Vod(this)

    /** The top navigation. Movies and Series only show up when the playlist has some. */
    val nav: List<Pair<String, Screen>> by derivedStateOf {
        buildList {
            add("Home" to Screen.Home); add("Football" to Screen.Football); add("Channels" to Screen.Channels)
            if (repo.vod.movies > 0) add("Movies" to Screen.Movies)
            if (repo.vod.series > 0) add("Series" to Screen.Series)
            add("Guide" to Screen.Guide)
            add("Search" to Screen.Search)
            add("Settings" to Screen.Settings)
        }
    }
    private fun navIndex(s: Screen) = nav.indexOfFirst { it.second == s }.coerceAtLeast(0)

    var booted by mutableStateOf(false)
        private set
    var screen by mutableStateOf(Screen.Home)
        private set
    private var hist = emptyList<Screen>()

    var now by mutableLongStateOf(System.currentTimeMillis())
        private set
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
        private set
    var glass by mutableStateOf(true)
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

    /** When the remote was last used. The glass only refreshes itself while this is a moment ago. */
    @Volatile
    var lastKeyAt = 0L
        private set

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
            add(FolderEntry(FolderRef.All, "All channels", lib.visibleChannels.size))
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
        FolderRef.All -> "All channels"
        is FolderRef.Cat -> repo.library.categoryByKey[ref.key]?.name ?: "Folder"
        is FolderRef.User -> repo.favs.firstOrNull { it.id == ref.id }?.name ?: "Folder"
    }

    private fun folderIndex(ref: FolderRef) = folders.indexOfFirst { it.ref == ref }
    fun isFavourite(ch: Channel) = repo.favs.any { ("c:" + ch.key) in it.keys }
    fun channel(key: String?): Channel? = key?.let { repo.library.byKey[it] }

    // ---------------------------------------------------------------- start-up

    fun boot(fromIntent: Playlist?) {
        scope.launch {
            repo.load()
            showClock = repo.prefs.showClock
            motion = repo.prefs.motion
            glass = repo.prefs.glass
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
            while (true) { delay(1000); if (screen == Screen.Play && play.vod != null) vod.tick() }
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
            repo.vodSync.error?.let { toast("Movies and series couldn't be loaded: $it") }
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
        // Live TV keeps running behind Home (muted), the channel list and the guide. Anywhere else it is
        // stopped: most accounts allow a single connection, and a movie needs it.
        val liveScreen = s == Screen.Play || s == Screen.Channels || s == Screen.Guide || s == Screen.Home
        if (!liveScreen && play.vod == null) { streamJob?.cancel(); player.stop() }
        player.setMuted(s == Screen.Home)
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
            Key.Left, Key.Right -> navKey(at, k) { dock = it }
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
        now = System.currentTimeMillis()
        lastKeyAt = now
        if (num.isNotEmpty() && k == Key.Back) { numJob?.cancel(); num = ""; return true }
        if (prompt != null) { if (k == Key.Back || k == Key.Ok || k == Key.Down) closePrompt(); return true }
        if (modal != null) { kModal(k); return true }
        // A reminder takes OK and Back, once it has been up long enough to have been seen; the rest goes on underneath.
        matchPrompt?.let { p ->
            if (now - p.at > 1200) {
                if (k == Key.Ok) { closeMatchPrompt(); goToMatch(football.fixture(p.fixture.id) ?: p.fixture, watch = true); return true }
                if (k == Key.Back) { closeMatchPrompt(); return true }
            }
        }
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

    val numName: String get() = num.toIntOrNull()?.let { repo.library.byNumber(it)?.name } ?: "No match yet"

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
        val target = n?.let { repo.library.byNumber(it) } ?: return toast("No channel $n in this playlist")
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

    fun osdButtons(): List<OsdButton> = if (play.vod != null) vod.osdButtons() else listOfNotNull(
        OsdButton(Icons.Prev, "", "prev"),
        OsdButton(if (player.paused) Icons.Play else Icons.Pause, "", "pause"),
        OsdButton(Icons.Next, "", "next"),
        // Whenever a followed match is being played, on this channel or not.
        OsdButton(Icons.Football, "Match", "match").takeIf { matchOnOffer() != null },
        OsdButton(Icons.Clock, "Recent", "recent"),
        OsdButton(Icons.List, "Channels", "sw"),
        OsdButton(Icons.Subtitles, player.subtitleLabel ?: "Subtitles off", "sub"),
        OsdButton(Icons.Audio, player.audioLabel ?: "Audio", "aud"),
        OsdButton(Icons.FolderAdd, "Save", "save"),
    )

    /** The followed match on the channel being watched (found by Tuner, or chosen by the viewer from here), if any. */
    fun watchedFixture(): Fixture? {
        if (play.vod != null) return null
        val c = channel(play.ch) ?: return null
        return football.fixtureOn(c, now) ?: pinned?.takeIf { it.first == c.key }?.let { football.fixture(it.second) }
    }

    /** The match the "Match" button opens: the one on this channel, else one being played right now. */
    private fun matchOnOffer(): Fixture? =
        if (play.vod != null || !football.hasKey) null
        else watchedFixture() ?: football.fixtures.filter { football.inPlay(it, now) }.let { on -> on.firstOrNull { it.live } ?: on.firstOrNull() }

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
        add(ErrorRow(Icons.Sync, "Retry", "", "retry"))
        if (hasAltFormat && play.vod == null) {
            val next = if (play.alt) liveFormat else otherFormat
            add(ErrorRow(Icons.Shuffle, "Try the ${if (next == "ts") "MPEG-TS" else "HLS"} stream", "other format", "alt"))
        }
        add(ErrorRow(Icons.Return, "Back", "", "back"))
    }

    private fun streamUrl(c: Channel, alt: Boolean) = repo.streamUrl(c, if (alt) otherFormat else liveFormat)

    private fun applyTrackPreferences() {
        player.audioLanguage = audioLanguage
        player.subtitleMode = com.perso.tuner.player.SubtitleMode.entries[subtitleMode.coerceIn(0, 2)]
    }

    private fun startStream(c: Channel, alt: Boolean, debounce: Boolean, force: Boolean = false) {
        val url = streamUrl(c, alt)
        streamJob?.cancel()
        if (url == null) { toast("This channel has no stream address"); return }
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
        play = play.copy(ch = c.key, folder = f, osd = true, sw = false, ei = 0, alt = false, vod = null)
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

    /** A movie or an episode takes over the player screen. */
    internal fun startVod(v: VodPlay) {
        streamJob?.cancel()
        play = play.copy(vod = v, btn = 1, osd = true, sw = false, ei = 0, bar = false)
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
            "pause" -> player.togglePause()
            "sub" -> if (player.subtitleCount == 0) toast("No subtitles on this channel") else player.cycleSubtitles()
            "aud" -> if (player.audioCount < 2) toast("No other audio track on this channel") else player.cycleAudio()
            "sw" -> openSwitcher(recent = false)
            "recent" -> openSwitcher(recent = true)
            "save" -> if (c != null) openSave(c)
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
        when (k) {
            Key.Back -> return back()
            Key.ChUp -> { zap(1); return true }
            Key.ChDown -> { zap(-1); return true }
            Key.PlayPause -> { player.togglePause(); play = p.copy(osd = true); armOsd(); return true }
            Key.Menu -> { if (c != null) openSave(c); return true }
            else -> Unit
        }
        if (!p.osd) {
            // Straight from the picture: ◀ pulls out the channels watched last, ▶ the match being played.
            if (k == Key.Left) { openSwitcher(recent = true); return true }
            if (k == Key.Right) matchOnOffer()?.let { openMatch(it.id, head = watchedFixture() == null); return true }
            // ▲ or OK brings the bar up; ▼ has nothing to put away.
            if (k != Key.Down) { play = p.copy(osd = true, btn = homeButton()); armOsd() }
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
                    foot = foot.copy(z = if (foot.tab == 0) "list" else "comp", nav = nav, i = hubLines().indexOfFirst { it is HubLine.Match }.coerceAtLeast(0))
                    loadHubTab()
                }
                else -> { top(target); settings = settings.copy(z = "cat", nav = nav) }
            }
            Key.Back -> if (screen != Screen.Home) { top(Screen.Home); home = home.copy(z = "nav", nav = 0) } else return false
            else -> Unit
        }
        return true
    }

    /** The user's folders (counting everything in them, not only channels) and "All channels". */
    fun homeFolders(): List<FolderEntry> = repo.favs.map { FolderEntry(FolderRef.User(it.id), it.name, it.keys.size) } + folders.drop(userFolderCount).take(1)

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
            return listOf(GuideCell(Prog(win, win + GUIDE_WINDOW, if (progs == null) "Loading…" else "No guide data", null), none = true))
        }
        val end = win + GUIDE_WINDOW
        val cells = progs.filter { minOf(it.end, end) - maxOf(it.start, win) >= GUIDE_WINDOW / 10 }.map { GuideCell(it) }
        return cells.ifEmpty { listOf(GuideCell(Prog(win, end, "No guide data", null), none = true)) }
    }

    fun focusedCell(cells: List<GuideCell>, t: Long, win: Long): Int {
        var i = cells.indexOfFirst { maxOf(it.prog.start, win) <= t && it.prog.end > t }
        if (i < 0) { i = cells.indexOfFirst { it.prog.start >= t }; if (i < 0) i = cells.size - 1 }
        return i
    }

    private fun kGuide(k: Key): Boolean {
        val g = guide
        val rows = channelsIn(g.folder)
        val c = rows.getOrNull(g.r)
        val fl = folders
        if (g.z == "folders") {
            when (k) {
                Key.Up, Key.Down -> {
                    val fi = (g.fi + if (k == Key.Up) -1 else 1).coerceIn(0, fl.size - 1)
                    if (fi != g.fi) setGuideFolder(fl[fi].ref, 0, "folders")
                }
                Key.Right, Key.Ok -> if (rows.isNotEmpty()) guide = g.copy(z = "grid")
                Key.Back -> if (rows.isNotEmpty()) guide = g.copy(z = "grid") else return back()
                else -> Unit
            }
            return true
        }
        fun openFolders() { guide = g.copy(z = "folders", fi = folderIndex(g.folder).coerceAtLeast(0)) }
        if (k == Key.Back) return backOrDock()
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
                    toast(if (added) "Saved to ${f.name}" else "Removed from ${f.name}")
                } else {
                    val used = favs.mapTo(HashSet()) { it.name }
                    val name = generateSequence(1) { it + 1 }.map { "My folder $it" }.first { it !in used }
                    // A new folder lands above the provider folders: keep the channels screen on the same one.
                    val shift = ch.tree >= favs.size
                    repo.createFolder(name, m.key)
                    if (shift) ch = ch.copy(tree = ch.tree + 1)
                    toast("Created $name")
                }
            }
            else -> Unit
        }
    }

    // ---------------------------------------------------------------- football

    /** Today's and tomorrow's matches under a heading per day. */
    fun hubLines(): List<HubLine> {
        val today = formatDay(now)
        val tomorrow = formatDay(now + 24 * 60 * MINUTE)
        val yesterday = formatDay(now - 24 * 60 * MINUTE)
        // What you can watch comes first; last night's results sit at the bottom.
        val order = listOf(today, tomorrow, yesterday)
        return football.fixtures.groupBy { formatDay(it.kickoff) }.entries
            .sortedBy { (day, _) -> order.indexOf(day).let { if (it < 0) order.size else it } }
            .flatMap { (day, list) ->
                val title = when (day) { today -> "TODAY · $day"; tomorrow -> "TOMORROW · $day"; yesterday -> "YESTERDAY · RESULTS"; else -> day }.uppercase()
                // The followed clubs' matches open each day.
                listOf(HubLine.Head(title)) + list.sortedByDescending { football.ours(it) }.map { HubLine.Match(it) }
            }
    }

    /** Fetches what the current hub tab shows (tables and scorers are kept for hours, so this is usually free). */
    private fun loadHubTab() {
        val code = TABLE_COMPETITIONS[foot.comp.coerceIn(0, TABLE_COMPETITIONS.size - 1)].first
        when (foot.tab) { 1 -> football.loadTable(code); 2 -> football.loadScorers(code) }
    }

    private fun hubRows(): Int {
        val code = TABLE_COMPETITIONS[foot.comp.coerceIn(0, TABLE_COMPETITIONS.size - 1)].first
        return if (foot.tab == 1) football.tables[code]?.size ?: 0 else football.scorers[code]?.size ?: 0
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
            val match = (lines.getOrNull(st.i) as? HubLine.Match)?.fixture ?: run { foot = st.copy(z = "list"); return true }
            val list = football.channels[match.id].orEmpty()
            val last = list.size + if (canRemind(match)) 1 else 0
            if (st.side < 0) {
                when (k) {
                    Key.Left -> foot = if (st.team > 0) st.copy(team = 0) else st.copy(z = "list")
                    Key.Right -> foot = st.copy(team = 1)
                    Key.Down -> foot = st.copy(side = 0)
                    // The menu goes round: up from its head lands on its last line, the quick way to the reminder.
                    Key.Up -> foot = st.copy(side = last)
                    Key.Ok -> (if (st.team > 0) match.away else match.home).let { t ->
                        toast(if (football.toggleFavourite(t)) "Following ${t.name}: its matches come first" else "No longer following ${t.name}")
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
                    else -> toggleReminder(match)
                }
                Key.Right, Key.Menu -> openMatch(match.id)
                Key.Left, Key.Back -> foot = st.copy(z = "list")
                else -> Unit
            }
            return true
        }
        if (k == Key.Back) { top(Screen.Home); home = home.copy(z = "nav", nav = 0); return true }
        if (st.z == "tabs") {
            when (k) {
                Key.Left, Key.Right -> { foot = st.copy(tab = (st.tab + if (k == Key.Left) -1 else 1).coerceIn(0, HUB_TABS.size - 1), row = 0); loadHubTab() }
                Key.Up -> foot = st.copy(z = "nav", nav = navIndex(Screen.Football))
                Key.Down, Key.Ok -> if (st.tab != 0) foot = st.copy(z = "comp") else if (lines.any { it is HubLine.Match }) foot = st.copy(z = "list")
                else -> Unit
            }
            return true
        }
        if (st.tab != 0) {
            if (st.z == "comp") when (k) {
                Key.Left, Key.Right -> { foot = st.copy(comp = (st.comp + if (k == Key.Left) -1 else 1).coerceIn(0, TABLE_COMPETITIONS.size - 1), row = 0); loadHubTab() }
                Key.Up -> foot = st.copy(z = "tabs")
                Key.Down, Key.Ok -> if (hubRows() > 0) foot = st.copy(z = "table", row = 0)
                else -> Unit
            } else when (k) {
                Key.Up -> foot = if (st.row == 0) st.copy(z = "comp") else st.copy(row = st.row - 1)
                Key.Down -> foot = st.copy(row = (st.row + 1).coerceAtMost(maxOf(0, hubRows() - 1)))
                else -> Unit
            }
            return true
        }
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
        now = System.currentTimeMillis()
        lastKeyAt = now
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
            play.sw -> key(Key.Back)
            play.osd -> hideOsd()
            else -> showOsd()
        }
    }

    /** A tap on a tab of the Football screen, or on a competition of its tables. */
    fun tapHubTab(i: Int) = touch(false) { foot = foot.copy(z = if (i == 0 && hubLines().any { it is HubLine.Match }) "list" else "tabs", tab = i, row = 0); loadHubTab() }
    fun tapHubCompetition(i: Int) = touch(false) { foot = foot.copy(z = "comp", comp = i, row = 0); loadHubTab() }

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
        val win = (guide.win + halfHours * 30 * MINUTE).coerceIn(base, base + 24 * 60 * MINUTE)
        if (win != guide.win) guide = guide.copy(z = "grid", win = win, t = guide.t.coerceIn(win, win + GUIDE_WINDOW - MINUTE))
    }

    fun openGuideFolders() { guide = guide.copy(z = "folders", fi = folderIndex(guide.folder).coerceAtLeast(0)) }

    /** A tap on a row of Settings: its category on the left, or one of its lines. */
    fun tapSettingsCategory(i: Int) { settings = settings.copy(z = "cat", cat = i, i = 0) }

    // ---------------------------------------------------------------- followed clubs and reminders

    /**
     * The pictures the background takes its colours from: the two crests of the match in focus, the
     * poster in focus, or the logo of the channel last watched.
     */
    fun backdropImages(): Pair<String?, String?> {
        fun crests(f: Fixture?) = f?.let { it.home.logo to it.away.logo } ?: (null to null)
        matchPanel?.let { return crests(football.fixture(it.id)) }
        return when (screen) {
            Screen.Football -> if (foot.tab == 0) crests((hubLines().getOrNull(foot.i) as? HubLine.Match)?.fixture) else null to null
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

    /** "Live", "21:00", "Tomorrow 21:00" or "Sat 21:00". */
    fun matchWhen(f: Fixture): String = when {
        f.live || (now >= f.kickoff && football.inPlay(f, now)) -> "Live"
        formatDay(f.kickoff) == formatDay(now) -> formatTime(f.kickoff)
        formatDay(f.kickoff) == formatDay(now + 24 * 60 * MINUTE) -> "Tomorrow ${formatTime(f.kickoff)}"
        else -> java.text.SimpleDateFormat("EEE HH:mm", java.util.Locale.ENGLISH).format(java.util.Date(f.kickoff))
    }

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
        toast(if (on) "Reminder set: 5 min before ${f.home.name} – ${f.away.name}" else "No reminder for ${f.home.name} – ${f.away.name}", 3200)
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
            football.fixtures.filter { !it.settled }.minByOrNull { kotlin.math.abs(it.kickoff - t) }?.let { remind(it, t) } ?: toast("No match listed to remind of")
        }
    }

    /** A goal in a followed match that isn't the one on screen: say so, once the stream has had time to catch up. */
    private fun announceGoal(f: Fixture, homeScored: Boolean) {
        if (goalAlerts == 0 || screen == Screen.Setup || watchedFixture()?.id == f.id) return
        scope.launch {
            delay(footballDelay * 1000L)
            val scorer = if (homeScored) f.home.name else f.away.name
            toast("GOAL $scorer  ·  ${f.home.name} ${f.homeGoals ?: 0}–${f.awayGoals ?: 0} ${f.away.name}${football.clock(f).let { if (it.isNotEmpty()) "  $it" else "" }}", 6000)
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

    /** Chosen from a channel Tuner didn't recognise as showing a match: that match is the one followed from there. */
    private fun pinMatch(id: Int) {
        if (screen != Screen.Play || play.vod != null) return
        val c = channel(play.ch) ?: return
        if (football.fixtureOn(c, now) == null) pinned = c.key to id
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
        if (hub || livePlay || matchPanel != null || wanted) football.refresh(results = hub)
        checkReminders(t)
        val watched = if (livePlay) watchedFixture() else null
        if (matchPanel != null) {
            if (t - matchSwitchedAt > 1500) matchDemand()
        } else if (watched != null && football.inPlay(watched, t) && t - watchSince > 20_000) {
            football.refreshDetail(watched.id, 10 * MINUTE, background = true)
        }
        if (hub && foot.tab == 0 && matchPanel == null && t - lastKeyAt < 10 * MINUTE) football.refreshLive(5 * MINUTE, clock = true)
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
        toast(if (url.isBlank()) "Second guide removed" else "Second guide set · it fills in as you browse")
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
        val needle = text.trim()
        if (needle.length < 2) { searchResults = emptyList(); return }
        searchJob = scope.launch {
            delay(250) // typing with a remote is slow; no point searching on every letter
            val channels = repo.library.visibleChannels.asSequence().filter { it.name.contains(needle, ignoreCase = true) }.take(5).toList()
            val like = "%" + needle.replace("%", "").replace("_", " ") + "%"
            val (movies, shows) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { repo.dao.searchMovies(like, 6) to repo.dao.searchSeries(like, 6) }
            searchResults = channels.map { c -> SearchResult("CHANNEL", c.name, listOfNotNull(c.num.toString(), epg.cache[c.key]?.let { l -> l.firstOrNull { it.start <= now && it.end > now }?.title }).joinToString(" · ")) { playLive(c) } } +
                movies.map { m -> val t = com.perso.tuner.data.parseTitle(m.name); SearchResult("MOVIE", t.name, listOfNotNull(m.year ?: t.year).plus(t.tags).joinToString(" · ")) { vod.openMovie(m.id) } } +
                shows.map { s -> val t = com.perso.tuner.data.parseTitle(s.name); SearchResult("SERIES", t.name, listOfNotNull(s.year ?: t.year).plus(t.tags).joinToString(" · ")) { vod.openSeries(s.id) } }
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
        val res = searchResults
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
                    p?.name?.ifBlank { null } ?: "Playlist",
                    listOfNotNull(
                        if (p?.isXtream == true) "Xtream Codes" else "M3U", "${lib.channels.size} channels",
                        "${repo.vod.movies} movies".takeIf { repo.vod.movies > 0 }, "${repo.vod.series} series".takeIf { repo.vod.series > 0 },
                        "loading movies and series…".takeIf { repo.vodSync.running },
                    ).joinToString(" · "),
                    "info", "Active",
                ),
                SetRow("Update now", "Last update ${p?.updatedAt?.takeIf { it > 0 }?.let(::formatDateTime) ?: "never"}", "action") { updatePlaylist() },
                SetRow("Update automatically", "Channels, movies and series, once a day in the background while Tuner is open", "toggle", on = autoUpdate) {
                    autoUpdate = !autoUpdate; repo.prefs.autoUpdate = autoUpdate
                },
                SetRow(
                    "Second guide", "A public XMLTV guide of your choice, for the channels your provider has no programmes for",
                    "value", repo.prefs.extraGuide.let { if (it.isBlank()) "Not set" else it.substringAfter("://").substringBefore('/') },
                ) {
                    prompt = Prompt("Playlist", "Second guide", repo.prefs.extraGuide, "The address of an XMLTV file (.xml or .xml.gz). Leave empty for none.") { setExtraGuide(it) }
                },
                SetRow("Replace playlist", "Sign in to another provider. Your folders are kept.", "action") {
                    go(Screen.Setup); setup = SetupState(step = 1, type = if (p?.isXtream == false) 0 else 1)
                },
            )
            "Folders" -> listOf(
                SetRow("Show all folders", "${lib.categories.size} provider folders", "action") { scope.launch { repo.setAllHidden(false); afterFoldersChanged() } },
                SetRow("Hide all folders", "Then switch on only the ones you watch", "action") { scope.launch { repo.setAllHidden(true); afterFoldersChanged() } },
            ) + lib.categories.map { c ->
                val n = lib.byCategory[c.key]?.size ?: 0
                SetRow(c.name, "$n channel${if (n == 1) "" else "s"} · ${if (c.hidden) "hidden from guide, channels and switcher" else "visible"}", "toggle", on = !c.hidden) {
                    scope.launch { repo.setHidden(c.key, !c.hidden); afterFoldersChanged() }
                }
            }
            "Playback" -> listOfNotNull(
                SetRow("Sound language", "Chosen when a channel, movie or episode comes in several languages", "value", languageName(audioLanguage)) {
                    audioLanguage = LANGUAGES[(LANGUAGES.indexOf(audioLanguage) + 1) % LANGUAGES.size]
                    repo.prefs.audioLanguage = audioLanguage; applyTrackPreferences()
                },
                SetRow(
                    "Subtitles",
                    listOf(
                        "On by themselves only when the sound is in another language (original versions)",
                        "Always on in ${languageName(audioLanguage)} when a video has them", "Never on by themselves; the player's button still works",
                    )[subtitleMode.coerceIn(0, 2)],
                    "value", listOf("Auto", "Always", "Off")[subtitleMode.coerceIn(0, 2)],
                ) { subtitleMode = (subtitleMode + 1) % 3; repo.prefs.subtitleMode = subtitleMode; applyTrackPreferences() },
                SetRow("Start on last channel", "Open the last watched channel at launch", "toggle", on = startOnLast) {
                    startOnLast = !startOnLast; repo.prefs.startOnLastChannel = startOnLast
                },
                SetRow("Stream format", "MPEG-TS works with most providers. Try HLS if channels stutter or don't open.", "value", if (liveFormat == "ts") "MPEG-TS" else "HLS") {
                    liveFormat = otherFormat; repo.prefs.liveFormat = liveFormat
                }.takeIf { hasAltFormat },
            )
            "Football" -> listOf(
                SetRow(
                    "API-Football key", "Your own free key from api-football.com: fixtures, scores, line-ups and match stats",
                    "value", if (football.hasKey) "Set" else "Not set",
                ) {
                    prompt = Prompt("Football", "API-Football key", repo.prefs.footballKey, "Paste or type the key from your API-Football dashboard") { setFootballKey(it) }
                },
                SetRow(
                    "football-data.org key", "A second free key with no daily limit: league tables, top scorers, and scores and results for five leagues and the Champions League",
                    "value", if (football.hasTablesKey) "Set" else "Not set",
                ) {
                    prompt = Prompt("Football", "football-data.org key", repo.prefs.footballDataKey, "Paste or type the token from football-data.org's e-mail") { setFootballDataKey(it) }
                },
                SetRow("Data delay", "Holds match data back so a goal isn't announced before your stream shows it", "value", if (footballDelay == 0) "None" else "$footballDelay s") {
                    footballDelay = FOOTBALL_DELAYS[(FOOTBALL_DELAYS.indexOf(footballDelay) + 1) % FOOTBALL_DELAYS.size]
                    repo.prefs.footballDelay = footballDelay
                },
                SetRow(
                    "Goal alerts",
                    listOf(
                        "No alert when another followed match scores",
                        "Other matches' goals are announced while you watch a followed match (one call every 10 minutes)",
                        "Other matches' goals are announced whenever live TV is on (one call every 10 minutes while matches are played)",
                    )[goalAlerts.coerceIn(0, 2)],
                    "value", listOf("Off", "During a match", "Always")[goalAlerts.coerceIn(0, 2)],
                ) { goalAlerts = (goalAlerts + 1) % 3; repo.prefs.goalAlerts = goalAlerts },
                SetRow("Calls left today", football.error ?: football.callsToday().let { if (it.isEmpty()) "Of the free plan's 100 a day. Tuner keeps what it has read and only asks again while a match is played and you are looking." else "Tuner's calls today: $it" }, "info", football.remaining?.toString() ?: "—"),
                SetRow(
                    "Match reminders",
                    if (remindOurs) "A prompt 5 minutes before your teams' matches, and before those you mark in Football"
                    else "A prompt 5 minutes before the matches you mark in Football: ▶ on a match, then Remind me",
                    "value", if (remindOurs) "My teams" else "Marked only",
                ) { remindOurs = !remindOurs; repo.prefs.remindOurs = remindOurs },
                SetRow(
                    "Favourite teams",
                    if (football.favourites.isEmpty()) "None yet. In Football, press ▶ on a match, then ▲ to reach its two teams."
                    else "Their matches come first in Football and on Home. OK on a team below stops following it.",
                    "info", football.favourites.size.toString(),
                ),
            ) + football.favourites.map { fav ->
                SetRow(fav.name, "OK to stop following", "action") {
                    football.unfollow(fav)
                    toast("No longer following ${fav.name}")
                    settings = settings.copy(i = settings.i.coerceAtMost(settingsRows(settings.cat).size - 1))
                }
            }
            "Appearance" -> listOfNotNull(
                SetRow(
                    "Background",
                    listOf(
                        "Two soft glows in opposite corners", "Four neighbouring colours, one in each corner", "One colour sliding into the dark, corner to corner",
                        "Dark above, light rising from the bottom", "One flat dark colour", "Plain black: the lightest, and the kindest to an OLED screen",
                    )[backdrop] + ". Shown wherever no picture plays.",
                    "value", BACKDROPS[backdrop],
                ) { backdrop = (backdrop + 1) % BACKDROPS.size; repo.prefs.backdrop = backdrop },
                SetRow("Background colour", "Automatic takes the colours of what is in focus (a match's two clubs, a poster), or pick one for every screen", "value", BACKDROP_HUES[backdropHue].first) {
                    backdropHue = (backdropHue + 1) % BACKDROP_HUES.size; repo.prefs.backdropHue = backdropHue
                }.takeIf { BACKDROPS[backdrop] != "Black" },
                SetRow("Panel style", "Glass shows a blurred view of what is behind the panels. Solid is the lightest.", "value", if (glass) "Glass" else "Solid") {
                    glass = !glass; repo.prefs.glass = glass
                },
                SetRow("Glass blur", "How much the picture behind a panel is blurred", "value", listOf("Light", "Medium", "Strong")[glassBlur.coerceIn(0, 2)]) {
                    glassBlur = (glassBlur + 1) % 3; repo.prefs.glassBlur = glassBlur
                }.takeIf { glass },
                SetRow("Motion", "The background drifts slowly and LIVE badges breathe. Off is the lightest for the TV.", "toggle", on = motion) { motion = !motion; repo.prefs.motion = motion },
                SetRow("Show clock", "Top-right corner", "toggle", on = showClock) { showClock = !showClock; repo.prefs.showClock = showClock },
            )
            else -> listOf(
                SetRow("Version", "Tuner for Android TV", "info", BuildConfig.VERSION_NAME),
                updateRow(),
                SetRow("Device", "", "info", android.os.Build.MODEL),
            )
        }
    }

    /** The line of Settings › About that says where the app stands with its updates, and acts on it. */
    private fun updateRow(): SetRow = when (val s = updater.state) {
        UpdateState.UpToDate -> SetRow(
            "Check for updates",
            if (updater.checkedAt == 0L) "New versions come from the project's GitHub releases" else "This is the latest version · checked at ${formatTime(updater.checkedAt)}",
            "action",
        ) {
            toast("Looking for a new version…")
            scope.launch {
                when (updater.check()) {
                    true -> Unit // the line itself now offers it
                    false -> toast("Tuner is up to date")
                    null -> toast("GitHub didn't answer. Try again in a moment.")
                }
            }
        }
        is UpdateState.Available -> SetRow("Install version ${s.release.version}", "Downloads it, then Android asks you to confirm", "action") { installUpdate(s.release) }
        is UpdateState.Downloading -> SetRow("Downloading version ${s.release.version}", "The installer opens when it is done", "info", "${s.percent} %")
        is UpdateState.NeedsPermission -> SetRow("Allow Tuner to install updates", "Android asks this once: switch Tuner on in the screen that opens, then come back", "action") { installUpdate(s.release) }
        is UpdateState.Failed -> SetRow("Try the update again", "Version ${s.release.version} didn't download: ${s.message}", "action") { installUpdate(s.release) }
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
                (updater.state as? UpdateState.Available)?.let { toast("Tuner ${it.release.version} is out  ·  Settings › About to install it", 5000) }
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
        toast("Updating playlist…")
        scope.launch {
            if (repo.sync(p)) { epg.reset(); afterFoldersChanged(); toast("Playlist updated · ${repo.library.channels.size} channels"); syncVod() }
            else toast(repo.sync.error ?: "Update failed")
        }
    }

    private fun kSettings(k: Key): Boolean {
        val st = settings
        if (st.z == "nav") {
            if (k == Key.Down) { settings = st.copy(z = "cat"); return true }
            return navKey(st.nav, k) { settings = st.copy(nav = it) }
        }
        if (k == Key.Back) { top(Screen.Home); home = home.copy(z = "nav", nav = 0); return true }
        val rows = settingsRows(st.cat)
        if (st.z == "cat") {
            when (k) {
                Key.Up -> settings = if (st.cat == 0) st.copy(z = "nav", nav = navIndex(Screen.Settings)) else st.copy(cat = st.cat - 1)
                Key.Down -> settings = st.copy(cat = minOf(SET_CATEGORIES.size - 1, st.cat + 1))
                Key.Right, Key.Ok -> if (rows.isNotEmpty()) settings = st.copy(z = "rows", i = 0)
                else -> Unit
            }
            return true
        }
        when (k) {
            Key.Up, Key.Down -> settings = st.copy(i = (st.i + if (k == Key.Up) -1 else 1).coerceIn(0, rows.size - 1))
            Key.Left -> settings = st.copy(z = "cat")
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
                        toast("Playlist added")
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
            val server = normalizeServer(v[1]) ?: return fail("Enter the server address, like http://host:8080")
            if (v[2].isEmpty() || v[3].isEmpty()) return fail("Enter the username and password from your provider")
            Playlist(Playlist.XTREAM, v[0].ifEmpty { "My provider" }, server = server, user = v[2], pass = v[3])
        } else {
            if (!v[1].startsWith("http://", true) && !v[1].startsWith("https://", true)) return fail("Enter the playlist address, starting with http:// or https://")
            if (v[2].isNotEmpty() && !v[2].startsWith("http", true)) return fail("The guide address must start with http:// or https://")
            Playlist(Playlist.M3U, v[0].ifEmpty { "My playlist" }, url = v[1], epgUrl = v[2])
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
