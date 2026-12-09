package com.perso.tuner.ui

import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.perso.tuner.data.EpisodeInfo
import com.perso.tuner.data.Movie
import com.perso.tuner.data.MovieInfo
import com.perso.tuner.data.PosterItem
import com.perso.tuner.data.Progress
import com.perso.tuner.data.SeasonInfo
import com.perso.tuner.data.Series
import com.perso.tuner.data.SeriesInfo
import com.perso.tuner.data.parseTitle
import com.perso.tuner.player.PlayStatus
import com.perso.tuner.text.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One line of the movies / series sidebar. [head] lines are section titles and can't be focused. */
data class Shelf(val id: String, val name: String, val icon: ImageVector, val count: Int? = null, val head: Boolean = false)

data class BrowseState(val z: String = "tree", val tree: Int = 0, val i: Int = 0)
data class MovieDetailState(val id: Int = 0, val z: String = "btn", val i: Int = 0)
data class SeriesDetailState(val id: Int = 0, val z: String = "btn", val i: Int = 0, val season: Int = 0, val e: Int = 0)
data class DetailButton(val icon: ImageVector, val label: String, val act: String)

/** What is playing when it is not live TV. */
data class VodPlay(
    val key: String,
    val kind: String,
    val title: String,
    val sub: String,
    val poster: String?,
    val url: String,
    val parentId: Int,
    val ext: String,
    val season: Int = 0,
    val episode: Int = 0,
    val next: String = "",
)

const val GRID_COLS = 5
const val GRID_ROWS = 2
const val EPISODE_ROWS = 6

fun durationLabel(secs: Int): String = if (secs <= 0) "" else if (secs >= 3600) tr("%dh %sm", secs / 3600, "%02d".format(secs % 3600 / 60)) else "${secs / 60} min"

fun clock(millis: Long): String {
    val s = (millis / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * Movies and series: the two browse screens, the two detail screens, and on-demand playback
 * with resume. Same approach as [AppState]: zones and indexes moved by remote keys.
 */
class Vod(private val app: AppState) {
    private val repo get() = app.repo
    private val scope get() = app.scope

    var movies by mutableStateOf(BrowseState())
        internal set
    var series by mutableStateOf(BrowseState())
        internal set
    var movieItems by mutableStateOf(emptyList<PosterItem>())
        private set
    var seriesItems by mutableStateOf(emptyList<PosterItem>())
        private set
    var loading by mutableStateOf(false)
        private set

    /** Posters across the grid: the mock's five, more on a wider screen (the screen says how many fit). */
    var cols = GRID_COLS

    var mdet by mutableStateOf(MovieDetailState())
        internal set
    var movie by mutableStateOf<Movie?>(null)
        private set
    var movieInfo by mutableStateOf<MovieInfo?>(null)
        private set
    var movieProgress by mutableStateOf<Progress?>(null)
        private set
    var more by mutableStateOf(emptyList<PosterItem>())
        private set

    var sdet by mutableStateOf(SeriesDetailState())
        internal set
    var show by mutableStateOf<Series?>(null)
        private set
    var showInfo by mutableStateOf<SeriesInfo?>(null)
        private set
    var showLoading by mutableStateOf(false)
        private set
    var episodeProgress by mutableStateOf(emptyMap<String, Progress>())
        private set

    private var itemsJob: Job? = null
    private var detailJob: Job? = null
    private var lastSave = 0L

    // ---------------------------------------------------------------- browse

    fun shelves(isMovies: Boolean): List<Shelf> = buildList {
        val prefix = if (isMovies) "m:" else "s:"
        val kind = if (isMovies) "movie" else "episode"
        add(Shelf("", tr("LIBRARY"), Icons.Folder, head = true))
        add(Shelf("recent", tr("Recently added"), Icons.Clock))
        val started = repo.continueWatching.count { it.kind == kind }
        if (started > 0) add(Shelf("continue", tr("Continue watching"), Icons.PlayCircle, started))
        val mine = repo.favs.mapNotNull { f -> f.keys.count { it.startsWith(prefix) }.takeIf { it > 0 }?.let { Shelf("u:${f.id}", f.name, Icons.Star, it) } }
        if (mine.isNotEmpty()) { add(Shelf("", tr("MY FOLDERS"), Icons.Star, head = true)); addAll(mine) }
        val cats = (if (isMovies) repo.vod.movieCategories else repo.vod.seriesCategories).filter { !it.hidden && repo.vod.count(it) > 0 }
        if (cats.isNotEmpty()) {
            add(Shelf("", tr("PROVIDER"), Icons.Folder, head = true))
            cats.forEach { add(Shelf("c:${it.key}", it.name, Icons.Folder, repo.vod.count(it))) }
        }
    }

    fun state(isMovies: Boolean) = if (isMovies) movies else series
    fun items(isMovies: Boolean) = if (isMovies) movieItems else seriesItems
    private fun set(isMovies: Boolean, s: BrowseState) { if (isMovies) movies = s else series = s }

    /** Index of the first line that can take the focus (line 0 is a section title). */
    private fun firstShelf(list: List<Shelf>) = list.indexOfFirst { !it.head }.coerceAtLeast(0)

    fun open(isMovies: Boolean, shelfId: String? = null) {
        val list = shelves(isMovies)
        val st = state(isMovies)
        var tree = st.tree.takeIf { it in list.indices && !list[it].head } ?: firstShelf(list)
        if (shelfId != null) list.indexOfFirst { it.id == shelfId }.takeIf { it >= 0 }?.let { tree = it }
        val changed = tree != st.tree || items(isMovies).isEmpty()
        set(isMovies, st.copy(tree = tree, i = if (changed) 0 else st.i, z = if (shelfId != null) "grid" else st.z))
        app.go(if (isMovies) Screen.Movies else Screen.Series)
        if (changed) load(isMovies)
    }

    private fun load(isMovies: Boolean) {
        val shelf = shelves(isMovies).getOrNull(state(isMovies).tree) ?: return
        itemsJob?.cancel()
        loading = true
        // The old posters go at once (they belong to another folder); the new ones are only fetched
        // when the focus rests, so holding ▲▼ down the folder list doesn't build a grid per step.
        if (isMovies) movieItems = emptyList() else seriesItems = emptyList()
        itemsJob = scope.launch {
            kotlinx.coroutines.delay(180)
            val dao = repo.dao
            val list = withContext(Dispatchers.IO) {
                when {
                    shelf.id == "recent" -> if (isMovies) dao.recentMovies(120) else dao.recentSeries(120)
                    shelf.id == "continue" -> repo.continueWatching.filter { it.kind == if (isMovies) "movie" else "episode" }
                        .map { PosterItem(it.parentId, if (isMovies) it.title else it.title, it.poster, null, null) }
                    shelf.id.startsWith("u:") -> {
                        val prefix = if (isMovies) "m:" else "s:"
                        val ids = repo.favs.firstOrNull { "u:${it.id}" == shelf.id }?.keys.orEmpty()
                            .filter { it.startsWith(prefix) }.mapNotNull { it.drop(2).toIntOrNull() }
                        val found = ids.chunked(500).flatMap { if (isMovies) dao.moviesById(it) else dao.seriesById(it) }.associateBy { it.id }
                        ids.mapNotNull { found[it] }
                    }
                    else -> shelf.id.drop(2).let { if (isMovies) dao.moviesIn(it) else dao.seriesIn(it) }
                }
            }
            if (isMovies) movieItems = list else seriesItems = list
            loading = false
        }
    }

    /** Touch: the focus goes to a folder of the library ([aimShelf], a title standing for the folder after it) or to a poster. */
    fun aimShelf(isMovies: Boolean, i: Int) {
        val list = shelves(isMovies)
        val t = (i until list.size).firstOrNull { !list[it].head } ?: (i downTo 0).firstOrNull { !list[it].head } ?: return
        val st = state(isMovies)
        if (t == st.tree && st.z == "tree") return
        set(isMovies, st.copy(z = "tree", tree = t, i = if (t == st.tree) st.i else 0))
        if (t != st.tree) load(isMovies)
    }

    fun tapShelf(isMovies: Boolean, i: Int) = state(isMovies).let { st -> app.touch(st.z == "tree" && st.tree == i) { aimShelf(isMovies, i) } }

    fun aimPoster(isMovies: Boolean, i: Int) {
        val n = items(isMovies).size
        if (n > 0 && !loading) set(isMovies, state(isMovies).copy(z = "grid", i = i.coerceIn(0, n - 1)))
    }

    fun kBrowse(isMovies: Boolean, k: Key): Boolean {
        val st = state(isMovies)
        val list = shelves(isMovies)
        val items = items(isMovies)
        if (k == Key.Back) return app.backOrDock()
        if (st.z == "tree") {
            when (k) {
                Key.Up, Key.Down -> {
                    // Skip over section titles.
                    var t = st.tree
                    val step = if (k == Key.Up) -1 else 1
                    do { t += step } while (t in list.indices && list[t].head)
                    if (t in list.indices) { set(isMovies, st.copy(tree = t, i = 0)); load(isMovies) }
                    else if (k == Key.Up) app.openDock()
                }
                Key.Right, Key.Ok -> if (items.isNotEmpty() && !loading) set(isMovies, st.copy(z = "grid"))
                else -> Unit
            }
            return true
        }
        val row = st.i / cols
        val col = st.i % cols
        when (k) {
            Key.Left -> set(isMovies, if (col > 0) st.copy(i = st.i - 1) else st.copy(z = "tree"))
            Key.Right -> if (col < cols - 1 && st.i + 1 < items.size) set(isMovies, st.copy(i = st.i + 1))
            Key.Up -> if (row > 0) set(isMovies, st.copy(i = st.i - cols)) else app.openDock()
            Key.Down -> if ((row + 1) * cols < items.size) set(isMovies, st.copy(i = minOf(st.i + cols, items.size - 1)))
            Key.Ok -> items.getOrNull(st.i)?.let { if (isMovies) openMovie(it.id) else openSeries(it.id) }
            Key.Menu -> items.getOrNull(st.i)?.let { app.openSave((if (isMovies) "m:" else "s:") + it.id, parseTitle(it.name).name) }
            else -> Unit
        }
        return true
    }

    // ---------------------------------------------------------------- movie

    fun openMovie(id: Int, push: Boolean = true) {
        mdet = MovieDetailState(id)
        movie = null; movieInfo = null; movieProgress = null; more = emptyList()
        if (push) app.go(Screen.MovieDetail)
        detailJob?.cancel()
        detailJob = scope.launch {
            val dao = repo.dao
            val (m, p) = withContext(Dispatchers.IO) { dao.movie(id) to dao.progress("m:$id") }
            movie = m
            movieProgress = p?.takeIf { !it.finished && it.position > 30_000 }
            if (m != null) {
                more = withContext(Dispatchers.IO) { dao.moviesIn(m.categoryKey) }.let { all ->
                    val at = all.indexOfFirst { it.id == id }
                    (all.drop(at + 1) + all.take(maxOf(0, at))).take(4)
                }
            }
            movieInfo = repo.movieDetails(id)
            // A provider now and then fails a request: the page asks again, twice, rather than stay bare.
            for (wait in listOf(2000L, 5000L)) {
                if (movieInfo != null) break
                delay(wait)
                movieInfo = repo.movieDetails(id)
            }
        }
    }

    fun movieButtons(): List<DetailButton> = buildList {
        if (movieProgress != null) {
            add(DetailButton(Icons.Play, tr("Resume"), "resume"))
            add(DetailButton(Icons.Replay, tr("From start"), "start"))
        } else add(DetailButton(Icons.Play, tr("Play"), "start"))
        add(DetailButton(Icons.FolderAdd, tr("Save"), "save"))
    }

    private fun playMovie(fromStart: Boolean) {
        val m = movie ?: return
        val info = movieInfo
        val ext = info?.ext ?: m.ext
        val url = repo.movieUrl(m.id, ext) ?: return app.toast(tr("This movie has no stream address"))
        val t = parseTitle(m.name)
        val sub = listOfNotNull(t.year ?: m.year, info?.genre, durationLabel(info?.durationSecs ?: 0).ifEmpty { null }).joinToString(" · ")
        start(VodPlay("m:${m.id}", "movie", t.name, sub, m.poster, url, m.id, ext), if (fromStart) 0 else movieProgress?.position ?: 0)
    }

    fun kMovie(k: Key): Boolean {
        val d = mdet
        val buttons = movieButtons()
        val step = if (k == Key.Left) -1 else 1
        if (k == Key.Back) return app.back()
        if (d.z == "btn") {
            when (k) {
                Key.Left, Key.Right -> mdet = d.copy(i = (d.i + step).coerceIn(0, buttons.size - 1))
                Key.Down -> if (more.isNotEmpty()) mdet = d.copy(z = "more", i = 0)
                Key.Ok -> when (buttons[d.i.coerceIn(0, buttons.size - 1)].act) {
                    "resume" -> playMovie(fromStart = false)
                    "start" -> playMovie(fromStart = true)
                    else -> movie?.let { app.openSave("m:${it.id}", parseTitle(it.name).name) }
                }
                Key.Menu -> movie?.let { app.openSave("m:${it.id}", parseTitle(it.name).name) }
                else -> Unit
            }
            return true
        }
        when (k) {
            Key.Left, Key.Right -> mdet = d.copy(i = (d.i + step).coerceIn(0, more.size - 1))
            Key.Up -> mdet = d.copy(z = "btn", i = 0)
            Key.Ok -> more.getOrNull(d.i)?.let { openMovie(it.id, push = false) }
            else -> Unit
        }
        return true
    }

    // ---------------------------------------------------------------- series

    fun openSeries(id: Int) {
        sdet = SeriesDetailState(id)
        show = null; showInfo = null; episodeProgress = emptyMap(); showLoading = true
        app.go(Screen.SeriesDetail)
        detailJob?.cancel()
        detailJob = scope.launch {
            val dao = repo.dao
            show = withContext(Dispatchers.IO) { dao.series(id) }
            // As for a movie: a request the provider failed is asked again, twice.
            var info = repo.seriesDetails(id)
            for (wait in listOf(2000L, 5000L)) {
                if (info != null) break
                delay(wait)
                info = repo.seriesDetails(id)
            }
            val progress = withContext(Dispatchers.IO) { dao.episodeProgress(id) }
            episodeProgress = progress.associateBy { it.key }
            showInfo = info
            showLoading = false
            // Land on the episode to watch next.
            val (s, e) = resumePoint(info, progress)
            sdet = sdet.copy(season = s, e = e)
        }
    }

    private fun resumePoint(info: SeriesInfo?, progress: List<Progress>): Pair<Int, Int> {
        val seasons = info?.seasons.orEmpty()
        val last = progress.maxByOrNull { it.updatedAt } ?: return 0 to 0
        for ((si, season) in seasons.withIndex()) {
            val ei = season.episodes.indexOfFirst { "e:${it.id}" == last.key }
            if (ei < 0) continue
            if (!last.finished) return si to ei
            return when {
                ei + 1 < season.episodes.size -> si to ei + 1
                si + 1 < seasons.size -> si + 1 to 0
                else -> si to ei
            }
        }
        return 0 to 0
    }

    fun seasons(): List<SeasonInfo> = showInfo?.seasons.orEmpty()
    fun episodes(): List<EpisodeInfo> = seasons().getOrNull(sdet.season)?.episodes.orEmpty()

    /** Label of the main button: where pressing Play would take you. */
    fun seriesButtons(): List<DetailButton> {
        val seasons = seasons()
        val (s, e) = resumePoint(showInfo, episodeProgress.values.toList())
        val season = seasons.getOrNull(s)
        val ep = season?.episodes?.getOrNull(e)
        val started = episodeProgress.isNotEmpty()
        val label = if (season == null || ep == null) tr("Play") else tr(if (started) "Resume" else "Play") + " S${season.number} · E${ep.num}"
        return listOf(DetailButton(Icons.Play, label, "resume"), DetailButton(Icons.FolderAdd, tr("Save"), "save"))
    }

    private fun playEpisode(si: Int, ei: Int, fromStart: Boolean = false) {
        val s = show ?: return
        val season = seasons().getOrNull(si) ?: return
        val ep = season.episodes.getOrNull(ei) ?: return
        val url = repo.episodeUrl(ep.id, ep.ext) ?: return app.toast(tr("This episode has no stream address"))
        val nextEp = season.episodes.getOrNull(ei + 1) ?: seasons().getOrNull(si + 1)?.episodes?.firstOrNull()
        val p = episodeProgress["e:${ep.id}"]
        start(
            VodPlay(
                "e:${ep.id}", "episode", parseTitle(s.name).name, "S${season.number} · E${ep.num} · ${ep.title}", ep.image ?: s.poster, url, s.id, ep.ext,
                season = si, episode = ei, next = nextEp?.let { "E${it.num} · ${it.title}" }.orEmpty(),
            ),
            if (fromStart || p == null || p.finished) 0 else p.position,
        )
    }

    fun kSeries(k: Key): Boolean {
        val d = sdet
        val buttons = seriesButtons()
        val seasons = seasons()
        val eps = episodes()
        if (k == Key.Back) return app.back()
        when (d.z) {
            "btn" -> when (k) {
                Key.Left -> sdet = d.copy(i = maxOf(0, d.i - 1))
                Key.Right -> if (d.i < buttons.size - 1) sdet = d.copy(i = d.i + 1) else if (seasons.isNotEmpty()) sdet = d.copy(z = if (seasons.size > 1) "tabs" else "eps")
                Key.Ok -> if (buttons[d.i].act == "resume") {
                    val (s, e) = resumePoint(showInfo, episodeProgress.values.toList())
                    playEpisode(s, e)
                } else show?.let { app.openSave("s:${it.id}", parseTitle(it.name).name) }
                Key.Menu -> show?.let { app.openSave("s:${it.id}", parseTitle(it.name).name) }
                else -> Unit
            }
            "tabs" -> when (k) {
                Key.Left -> sdet = if (d.season == 0) d.copy(z = "btn", i = buttons.size - 1) else d.copy(season = d.season - 1, e = 0)
                Key.Right -> sdet = d.copy(season = minOf(seasons.size - 1, d.season + 1), e = 0)
                Key.Down, Key.Ok -> if (eps.isNotEmpty()) sdet = d.copy(z = "eps")
                else -> Unit
            }
            else -> when (k) {
                Key.Up -> sdet = if (d.e == 0) (if (seasons.size > 1) d.copy(z = "tabs") else d) else d.copy(e = d.e - 1)
                Key.Down -> sdet = d.copy(e = minOf(eps.size - 1, d.e + 1).coerceAtLeast(0))
                Key.Left -> sdet = d.copy(z = "btn", i = 0)
                Key.Ok -> playEpisode(d.season, d.e)
                else -> Unit
            }
        }
        return true
    }

    // ---------------------------------------------------------------- playback

    private fun start(v: VodPlay, position: Long) {
        app.startVod(v)
        app.player.onEnded = ::onEnded
        app.player.play(v.url, live = false, startAt = position)
        lastSave = System.currentTimeMillis()
    }

    fun osdButtons(): List<OsdButton> = listOf(
        OsdButton(Icons.Rewind, "", "rw"),
        OsdButton(if (app.player.paused) Icons.Play else Icons.Pause, "", "pause"),
        OsdButton(Icons.Forward, "", "ff"),
        OsdButton(Icons.Subtitles, app.player.subtitleLabel ?: tr("Subtitles off"), "sub"),
        OsdButton(Icons.Audio, app.player.audioLabel ?: tr("Audio"), "aud"),
        OsdButton(Icons.FolderAdd, tr("Save"), "save"),
        OsdButton(Icons.Tune, "", "more"),
    )

    /** Called once a second while something on demand is on screen. */
    fun tick() {
        app.player.tick()
        if (System.currentTimeMillis() - lastSave > 10_000 && app.player.status == PlayStatus.Playing) save()
    }

    /** Remembers where we are in the movie or episode. */
    fun save(finished: Boolean = false) {
        val v = app.play.vod ?: return
        val duration = app.player.duration
        val position = if (finished) duration else app.player.position
        if (duration <= 0 || position <= 0) return
        lastSave = System.currentTimeMillis()
        val p = Progress(v.key, v.kind, position, duration, lastSave, v.title, v.sub, v.poster, v.parentId, v.season, v.episode, v.ext)
        if (v.kind == "episode") episodeProgress = episodeProgress + (v.key to p) else movieProgress = p.takeIf { !it.finished }
        scope.launch { repo.saveProgress(p) }
    }

    private fun onEnded() {
        val v = app.play.vod ?: return
        save(finished = true)
        val season = seasons().getOrNull(v.season)
        if (v.kind == "episode" && season != null) {
            // Straight into the next episode, as on any streaming service.
            when {
                v.episode + 1 < season.episodes.size -> return playEpisode(v.season, v.episode + 1, fromStart = true)
                v.season + 1 < seasons().size -> return playEpisode(v.season + 1, 0, fromStart = true)
            }
        }
        leave()
    }

    /** Stops playback and goes back to the details page, keeping the position. */
    fun leave(): Boolean {
        if (app.player.status == PlayStatus.Playing || app.player.paused) save()
        app.player.stop()
        // Show the fresh progress on the page we return to.
        if (app.play.vod?.kind == "episode") {
            val (s, e) = resumePoint(showInfo, episodeProgress.values.toList())
            sdet = sdet.copy(season = s, e = e)
        }
        return app.endVod()
    }

    fun kPlay(k: Key): Boolean {
        val p = app.play
        val player = app.player
        if (app.failed) {
            when (k) {
                Key.Up, Key.Down -> app.setErrorIndex((p.ei + if (k == Key.Up) -1 else 1).coerceIn(0, 1))
                Key.Ok -> if (p.ei == 0) { player.retryNow(); app.showOsd() } else return leave()
                Key.Back -> return leave()
                else -> Unit
            }
            return true
        }
        if (p.more >= 0) return app.kMore(k)
        when (k) {
            Key.Back -> return leave()
            Key.PlayPause -> { player.togglePause(); app.showOsd(); return true }
            Key.Menu -> { p.vod?.let { app.openSave(saveKey(it), it.title) }; return true }
            else -> Unit
        }
        if (!p.osd) {
            // With the OSD away, ◀ ▶ skip straight through the film; anything else just brings the OSD back.
            if (k == Key.Down) return true // ▼ puts the bar away: nothing to do when it already is
            if (k == Key.Left || k == Key.Right) { app.setOsdBar(true); scrub(k == Key.Right) } else app.setOsdBar(false)
            app.showOsd()
            return true
        }
        if (p.bar) {
            when (k) {
                Key.Left, Key.Right -> scrub(k == Key.Right)
                Key.Ok -> player.togglePause()
                Key.Down -> app.setOsdBar(false)
                else -> Unit
            }
            app.showOsd()
            return true
        }
        val buttons = osdButtons()
        when (k) {
            Key.Up -> app.setOsdBar(true)
            Key.Down -> { app.hideOsd(); return true }
            Key.Left, Key.Right -> app.setOsdButton((p.btn + if (k == Key.Left) -1 else 1).coerceIn(0, buttons.size - 1))
            Key.Ok -> when (buttons[p.btn.coerceIn(0, buttons.size - 1)].act) {
                "rw" -> player.seekBy(-30_000)
                "ff" -> player.seekBy(30_000)
                "pause" -> player.togglePause()
                "sub" -> if (player.subtitleCount == 0) app.toast(tr("No subtitles in this video")) else player.cycleSubtitles()
                "aud" -> if (player.audioCount < 2) app.toast(tr("No other audio track in this video")) else player.cycleAudio()
                "save" -> p.vod?.let { app.openSave(saveKey(it), it.title) }
                "more" -> { app.openMore(); return true }
            }
            else -> Unit
        }
        app.showOsd()
        return true
    }

    private var lastScrub = 0L
    private var scrubRun = 0

    /** One step along the film. Holding the key speeds up: 10 s steps, then 30 s, then a minute. */
    private fun scrub(forward: Boolean) {
        val t = System.currentTimeMillis()
        scrubRun = if (t - lastScrub < 500) scrubRun + 1 else 0
        lastScrub = t
        val step = if (scrubRun > 30) 60_000L else if (scrubRun > 10) 30_000L else 10_000L
        app.player.seekBy(if (forward) step else -step)
    }

    private fun saveKey(v: VodPlay) = (if (v.kind == "movie") "m:" else "s:") + v.parentId

    /** A "Continue watching" card: movies and series open their page, which offers Resume. */
    fun openProgress(p: Progress) {
        if (p.kind == "movie") openMovie(p.parentId) else openSeries(p.parentId)
    }

    /** New playlist: forget what was on screen. */
    fun reset() {
        itemsJob?.cancel(); detailJob?.cancel()
        movies = BrowseState(); series = BrowseState()
        movieItems = emptyList(); seriesItems = emptyList()
    }
}
