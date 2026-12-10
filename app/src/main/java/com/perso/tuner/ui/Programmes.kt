package com.perso.tuner.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.perso.tuner.data.Channel
import com.perso.tuner.data.FolderRef
import com.perso.tuner.data.FoundProgramme
import com.perso.tuner.data.foldGuideTitle
import com.perso.tuner.data.providerGuideUrl
import com.perso.tuner.text.Lang
import com.perso.tuner.text.tr
import com.perso.tuner.text.trc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/** Prime time: the guide's "Tonight" opens on the window that starts at 20:30. */
const val EVENING_HOUR = 20
const val EVENING_MINUTE = 30

/** The guide search waits longer than the rest of Search: it reads a file of tens of MB. */
const val GUIDE_SEARCH_WAIT = 700L
const val GUIDE_SEARCH_LETTERS = 3
const val GUIDE_SEARCH_HITS = 8

/**
 * When this evening's prime time starts: 20:30 today by the clock of [zone], and tomorrow's once it is
 * past 23:30 (the evening is over; whoever asks for "tonight" at midnight means the next one).
 */
fun tonightStart(now: Long, zone: TimeZone = TimeZone.getDefault()): Long {
    val c = Calendar.getInstance(zone)
    c.timeInMillis = now
    val over = c[Calendar.HOUR_OF_DAY] * 60 + c[Calendar.MINUTE] > 23 * 60 + 30
    c.set(Calendar.HOUR_OF_DAY, EVENING_HOUR); c.set(Calendar.MINUTE, EVENING_MINUTE); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    // A day, not 24 hours: the night the clocks change is an hour longer or shorter.
    if (over) c.add(Calendar.DAY_OF_MONTH, 1)
    return c.timeInMillis
}

/** How many days after [now] the time [at] falls, by the calendar of [zone]: 0 is today, 1 tomorrow. */
fun daysAhead(at: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): Int {
    fun day(millis: Long): Long {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = millis
        // Counted on a calendar without time zones, so that two dates are a whole number of days apart.
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        utc.clear()
        utc.set(c[Calendar.YEAR], c[Calendar.MONTH], c[Calendar.DAY_OF_MONTH])
        return utc.timeInMillis / (24 * 60 * MINUTE)
    }
    return (day(at) - day(now)).toInt()
}

/**
 * When a programme is on, as a search result says it after the channel's name: "on now", "tonight 21:10",
 * "today 16:30", "tomorrow 20:50", and the day's name beyond that. A programme in the small hours that
 * follow this evening is still "tonight" in English; French has its own word for it.
 */
fun whenLabel(start: Long, end: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
    if (start <= now && end > now) return tr("on now")
    val c = Calendar.getInstance(zone)
    c.timeInMillis = start
    val hour = c[Calendar.HOUR_OF_DAY]
    val time = "%02d:%02d".format(hour, c[Calendar.MINUTE])
    c.timeInMillis = now
    val evening = c[Calendar.HOUR_OF_DAY] >= 18
    return when (daysAhead(start, now, zone)) {
        0 -> if (hour >= 18) tr("tonight %s", time) else tr("today %s", time)
        1 -> if (hour < 5 && evening) trc("night", "tonight %s", time) else tr("tomorrow %s", time)
        else -> SimpleDateFormat("EEEE", Lang.locale).apply { timeZone = zone }.format(Date(start)) + " " + time
    }
}

/**
 * What the guide knows beyond "what is on this channel": the jump to tonight's programmes, and the
 * search through the titles of the next two days. Like [Vod], it is a part of [AppState] kept in a
 * file of its own; the keys still arrive through `AppState.kGuide` and `kSearch`.
 */
class Programmes(private val app: AppState) {

    // ---------------------------------------------------------------- tonight

    /**
     * Where "Tonight" would take the grid: the start of the evening's window. Null once prime time is
     * what the grid shows at "now" anyway (from 20:30 to 23:30), when there is nowhere to jump to.
     */
    fun tonight(): Long? = tonightStart(app.now).takeIf { it > app.guideBase() }

    /** "Tonight", or what it is called after 23:30, when it leads to tomorrow's evening. */
    fun tonightName(): String = if (daysAhead(tonightStart(app.now), app.now) > 0) tr("Tomorrow evening") else tr("Tonight")

    /** The grid is where "Tonight" sent it, or further on from there: Back returns to now. */
    val away: Boolean get() = app.guide.sent == "eve" && app.guide.win > app.guideBase()

    /** Sends the grid of the folder in view to this evening, with the focus on what is on at a quarter past nine. */
    fun jump() {
        val at = tonight() ?: return
        app.guide = app.guide.copy(z = "grid", win = at, t = at + 45 * MINUTE, sent = "eve")
    }

    /** Back to what is on now, when the grid is away at tonight; false when it isn't. */
    fun backToNow(): Boolean {
        if (!away) return false
        app.guide = app.guide.copy(win = app.guideBase(), t = app.now, sent = "")
        return true
    }

    /** ◀ in the guide's folder list, or ▲ from its first folder: the focus goes to "Tonight" above it, when that line is there. */
    fun aimTonight() {
        if (tonight() != null || away) app.guide = app.guide.copy(z = "eve")
    }

    /** The keys while the focus is on "Tonight", at the top of the guide's folder panel. */
    fun kEve(k: Key): Boolean {
        val g = app.guide
        val rows = app.channelsIn(g.folder)
        when (k) {
            // The line reads "Now" when the grid is at tonight already. And the evening may have begun while
            // the focus sat here: there is then nothing left to press.
            Key.Ok -> if (backToNow()) app.guide = app.guide.copy(z = "grid") else if (tonight() != null) jump() else app.guide = g.copy(z = "folders")
            Key.Down -> app.guide = g.copy(z = "folders")
            Key.Right -> if (rows.isNotEmpty()) app.guide = g.copy(z = "grid")
            Key.Back -> if (rows.isNotEmpty()) app.guide = g.copy(z = "grid") else return app.back()
            else -> Unit
        }
        return true
    }

    /** Opens the guide on [c] at [start]: in the folder the guide is on when the channel is in it, else in the channel's own. */
    fun openAt(c: Channel, start: Long) {
        val folder = listOf(app.guide.folder, FolderRef.Cat(c.categoryKey), FolderRef.All)
            .firstOrNull { ref -> app.folders.any { it.ref == ref } && app.channelsIn(ref).any { it.key == c.key } } ?: return
        val base = app.guideBase()
        // The half hour it starts in, or the one before when it starts on the half hour: a little of what precedes it shows.
        val lead = start - 15 * MINUTE
        val win = maxOf(base, lead - lead % (30 * MINUTE))
        app.guide = GuideState(
            folder = folder, r = app.channelsIn(folder).indexOfFirst { it.key == c.key }.coerceAtLeast(0), t = maxOf(start, win), win = win,
            z = "grid", fi = app.folders.indexOfFirst { it.ref == folder }.coerceAtLeast(0), sent = if (win > base) "find" else "",
        )
        if (folder != FolderRef.All) app.repo.prefs.guideFolder = folder.encode()
        app.go(Screen.Guide)
    }

    // ---------------------------------------------------------------- the search through the guide

    /** The programmes found for what is typed in Search, as lines that follow the channels, movies and series. */
    var found by mutableStateOf(emptyList<SearchResult>())
        private set

    /** 0: nothing going on. 1: the guide is being searched (or is about to be). 2: it is being downloaded first. */
    var searching by mutableIntStateOf(0)
        private set
    private var job: Job? = null

    /** Everything Search lists: what it always found, then the programmes. */
    fun results(): List<SearchResult> = if (found.isEmpty()) app.searchResults else app.searchResults + found

    /**
     * Called for every change of the text typed in Search. The guide is a file of tens of MB, so it is
     * only read from three letters, once the typing has paused, away from the main thread, and the
     * reading under way for the letters before is dropped.
     */
    fun search(text: String) {
        job?.cancel()
        found = emptyList()
        val needle = foldGuideTitle(text)
        if (needle.count { it != ' ' } < GUIDE_SEARCH_LETTERS || providerGuideUrl(app.repo.playlist) == null) { searching = 0; return }
        searching = 1
        job = app.scope.launch {
            delay(GUIDE_SEARCH_WAIT)
            val hits = try {
                app.epg.searchProgrammes(needle, GUIDE_SEARCH_HITS) { searching = 2 }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            val label = tr("Guide").uppercase(Lang.locale)
            found = hits.map { hit -> SearchResult(label, hit.title, hit.channel.name + " · " + whenLabel(hit.start, hit.end, app.now)) { open(hit) } }
            searching = 0
        }
    }

    /** OK on a programme: the channel when it is on (or was, since the list was made), else the guide at its time. */
    private fun open(hit: FoundProgramme) {
        val c = app.channel(hit.channel.key) ?: return
        if (hit.start <= System.currentTimeMillis()) app.playLive(c) else openAt(c, hit.start)
    }
}
