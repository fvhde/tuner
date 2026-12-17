package com.perso.tuner.ui

import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.vector.ImageVector
import com.perso.tuner.data.CatalogueSort
import com.perso.tuner.data.EpisodeInfo
import com.perso.tuner.data.FilmCopy
import com.perso.tuner.data.Movie
import com.perso.tuner.data.MovieInfo
import com.perso.tuner.data.PosterItem
import com.perso.tuner.data.Progress
import com.perso.tuner.data.SeasonInfo
import com.perso.tuner.data.Series
import com.perso.tuner.data.SeriesInfo
import com.perso.tuner.data.languageOf
import com.perso.tuner.data.listingSql
import com.perso.tuner.data.neighbourMoviesSql
import com.perso.tuner.data.orderCopies
import com.perso.tuner.data.orderLanguages
import com.perso.tuner.data.parseTitle
import com.perso.tuner.data.pickCopy
import com.perso.tuner.data.recentMoviesSql
import com.perso.tuner.data.versionLabels
import com.perso.tuner.player.PlayStatus
import com.perso.tuner.text.tr
import com.perso.tuner.text.trc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One line of the movies / series sidebar. [head] lines are section titles and can't be focused. */
data class Shelf(val id: String, val name: String, val icon: ImageVector, val count: Int? = null, val head: Boolean = false)

/** Where the focus is: in the folder list ("tree"), on the controls above the posters ("bar", the control [bar]) or on the poster [i] ("grid"). */
data class BrowseState(val z: String = "tree", val tree: Int = 0, val i: Int = 0, val bar: Int = 0)

/**
 * How a provider folder is listed: the order, the language version kept ("" for all of them), and the
 * versions found in the folder on screen. Order and version are remembered, for each of the two screens.
 */
data class BrowseView(val sort: CatalogueSort = CatalogueSort.Provider, val lang: String = "", val langs: List<String> = emptyList()) {
    /** The version the listing is held to: the one remembered, in a folder that has it; a folder without it shows everything. */
    val shownLang: String get() = lang.takeIf { it in langs }.orEmpty()
}

/** One of the controls above the posters: its name, the value it shows, and what OK on it changes. */
data class BrowseControl(val label: String, val value: String, val act: String)

/**
 * A film's page: the film it was opened for ([id]) and which of its copies it shows ([v], an index into
 * [Vod.versions]). The focus is on the buttons ("btn"), on the row of versions above them ("ver") or on
 * the posters of "More like this" ("more").
 */
data class MovieDetailState(val id: Int = 0, val z: String = "btn", val i: Int = 0, val v: Int = 0)

/** One copy of the film a page shows: what the row of versions calls it, and where the viewer stopped in it. */
data class FilmVersion(val movie: Movie, val label: String, val progress: Progress?)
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
    private var movieLoading by mutableStateOf(false)
    private var seriesLoading by mutableStateOf(false)
    var movieView by mutableStateOf(BrowseView())
        private set
    var seriesView by mutableStateOf(BrowseView())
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

    /** The copies of the film on the page, the preferred one first; [movie] is the one chosen. */
    var versions by mutableStateOf(emptyList<FilmVersion>())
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

    private val itemsJobs = arrayOfNulls<Job>(2)
    private var detailJob: Job? = null
    private var infoJob: Job? = null
    private var lastSave = 0L

    /** The folder each screen's posters were read from (movies, then series), to read it again when the catalogue changes. */
    private val shown = arrayOf("", "")
    private var viewsRead = false
    private var watching = false

    /** The film [movieInfo] describes: a page keeps showing a copy's details while the next copy's are fetched. */
    private var infoId = 0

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
    fun loading(isMovies: Boolean) = if (isMovies) movieLoading else seriesLoading
    fun view(isMovies: Boolean) = if (isMovies) movieView else seriesView
    private fun set(isMovies: Boolean, s: BrowseState) { if (isMovies) movies = s else series = s }
    private fun slot(isMovies: Boolean) = if (isMovies) 0 else 1

    private fun sortName(sort: CatalogueSort): String = when (sort) {
        CatalogueSort.Provider -> tr("Provider order")
        CatalogueSort.Added -> tr("Recently added")
        CatalogueSort.Rating -> tr("Best rated")
        CatalogueSort.Year -> tr("Year")
        CatalogueSort.Title -> tr("A–Z")
    }

    /**
     * The controls above the posters of [shelf]: the order, and the language version when the folder's
     * titles name some. Only a provider folder has them: "Recently added", "Continue watching" and the
     * viewer's own folders have an order of their own.
     */
    fun controls(isMovies: Boolean, shelf: Shelf?): List<BrowseControl> {
        if (shelf == null || !shelf.id.startsWith("c:")) return emptyList()
        val v = view(isMovies)
        return buildList {
            add(BrowseControl(tr("Sort"), sortName(v.sort), "sort"))
            if (v.langs.isNotEmpty()) add(BrowseControl(tr("Version"), v.shownLang.ifEmpty { trc("version", "All") }, "lang"))
        }
    }

    /** OK on a control: its next value, remembered, and the folder read again from its start. */
    private fun change(isMovies: Boolean, act: String) {
        val v = view(isMovies)
        val next = if (act == "sort") v.copy(sort = CatalogueSort.entries.let { it[(v.sort.ordinal + 1) % it.size] })
        else (listOf("") + v.langs).let { all -> v.copy(lang = all[(all.indexOf(v.shownLang) + 1) % all.size]) }
        if (isMovies) {
            movieView = next; repo.prefs.movieSort = next.sort.code; repo.prefs.movieVersion = next.lang
        } else {
            seriesView = next; repo.prefs.seriesSort = next.sort.code; repo.prefs.seriesVersion = next.lang
        }
        set(isMovies, state(isMovies).copy(i = 0))
        load(isMovies, keep = true)
    }

    /** Touch: a control is pressed at once, like a button. */
    fun tapControl(isMovies: Boolean, i: Int) = app.touch(false, press = true) { set(isMovies, state(isMovies).copy(z = "bar", bar = i)) }

    /**
     * When the catalogue changes underneath (a download ended, or the titles stored by an older version
     * were given their keys), both screens read their folder again: sizes, copies and versions may
     * all have moved.
     */
    private fun watchCatalogue() {
        if (watching) return
        watching = true
        // The viewer's folders are shelves too: one deleted, renamed or moved changes the list as well.
        scope.launch { snapshotFlow { repo.vod to repo.favs }.drop(1).collect { reload(true); reload(false) } }
    }

    private fun reload(isMovies: Boolean) {
        val was = shown[slot(isMovies)]
        if (was.isEmpty()) return
        val list = shelves(isMovies)
        val st = state(isMovies)
        // The folder list may have changed as well: stay on the folder that was open.
        val at = list.indexOfFirst { it.id == was }.takeIf { it >= 0 } ?: st.tree.takeIf { it in list.indices && !list[it].head } ?: firstShelf(list)
        if (at != st.tree) set(isMovies, st.copy(tree = at))
        load(isMovies, keep = true, follow = true)
    }

    /** Index of the first line that can take the focus (line 0 is a section title). */
    private fun firstShelf(list: List<Shelf>) = list.indexOfFirst { !it.head }.coerceAtLeast(0)

    fun open(isMovies: Boolean, shelfId: String? = null) {
        if (!viewsRead) {
            viewsRead = true
            movieView = BrowseView(CatalogueSort.of(repo.prefs.movieSort), repo.prefs.movieVersion)
            seriesView = BrowseView(CatalogueSort.of(repo.prefs.seriesSort), repo.prefs.seriesVersion)
        }
        watchCatalogue()
        val list = shelves(isMovies)
        val st = state(isMovies)
        var tree = st.tree.takeIf { it in list.indices && !list[it].head } ?: firstShelf(list)
        if (shelfId != null) list.indexOfFirst { it.id == shelfId }.takeIf { it >= 0 }?.let { tree = it }
        val changed = tree != st.tree || items(isMovies).isEmpty()
        set(isMovies, st.copy(tree = tree, i = if (changed) 0 else st.i, z = if (shelfId != null) "grid" else st.z))
        app.go(if (isMovies) Screen.Movies else Screen.Series)
        if (changed) load(isMovies)
    }

    /**
     * Reads the posters of the folder in focus. [keep] leaves the ones on screen until the new ones
     * are there (the same folder in another order); [follow] keeps the focus on the title it was on.
     */
    private fun load(isMovies: Boolean, keep: Boolean = false, follow: Boolean = false) {
        val shelf = shelves(isMovies).getOrNull(state(isMovies).tree) ?: return
        val slot = slot(isMovies)
        itemsJobs[slot]?.cancel()
        shown[slot] = shelf.id
        if (isMovies) movieLoading = true else seriesLoading = true
        // The old posters go at once (they belong to another folder); the new ones are only fetched
        // when the focus rests, so holding ▲▼ down the folder list doesn't build a grid per step.
        if (!keep) { if (isMovies) movieItems = emptyList() else seriesItems = emptyList() }
        itemsJobs[slot] = scope.launch {
            kotlinx.coroutines.delay(180)
            val dao = repo.dao
            val v = view(isMovies)
            val (list, langs) = withContext(Dispatchers.IO) {
                when {
                    shelf.id == "recent" -> (if (isMovies) repo.posters(recentMoviesSql(120)) else dao.recentSeries(120)) to emptyList<String>()
                    shelf.id == "continue" -> repo.continueWatching.filter { it.kind == if (isMovies) "movie" else "episode" }
                        .map { PosterItem(it.parentId, if (isMovies) it.title else it.title, it.poster, null, null) } to emptyList<String>()
                    shelf.id.startsWith("u:") -> {
                        val prefix = if (isMovies) "m:" else "s:"
                        val ids = repo.favs.firstOrNull { "u:${it.id}" == shelf.id }?.keys.orEmpty()
                            .filter { it.startsWith(prefix) }.mapNotNull { it.drop(2).toIntOrNull() }
                        val found = ids.chunked(500).flatMap { if (isMovies) dao.moviesById(it) else dao.seriesById(it) }.associateBy { it.id }
                        // Two copies of one film saved before copies were shown as one are one poster here too.
                        ids.mapNotNull { found[it] }.distinctBy { it.groupKey ?: "#${it.id}" } to emptyList<String>()
                    }
                    else -> {
                        val cat = shelf.id.drop(2)
                        val langs = orderLanguages(if (isMovies) dao.movieLangs(cat) else dao.seriesLangs(cat))
                        repo.posters(listingSql(isMovies, cat, v.sort, v.lang.takeIf { it in langs }.orEmpty())) to langs
                    }
                }
            }
            val st = state(isMovies)
            val focus = if (follow) items(isMovies).getOrNull(st.i)?.id else null
            val i = focus?.let { id -> list.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: st.i.coerceIn(0, maxOf(0, list.size - 1))
            if (isMovies) { movieItems = list; movieView = v.copy(langs = langs) } else { seriesItems = list; seriesView = v.copy(langs = langs) }
            // Posters read again in place: the focus must still be on one of them.
            if (list.isEmpty() && st.z == "grid") set(isMovies, st.copy(z = "tree", i = 0)) else if (i != st.i) set(isMovies, st.copy(i = i))
            if (isMovies) movieLoading = false else seriesLoading = false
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
        if (n > 0 && !loading(isMovies)) set(isMovies, state(isMovies).copy(z = "grid", i = i.coerceIn(0, n - 1)))
    }

    fun kBrowse(isMovies: Boolean, k: Key): Boolean {
        var st = state(isMovies)
        val list = shelves(isMovies)
        val items = items(isMovies)
        val loading = loading(isMovies)
        val bar = controls(isMovies, list.getOrNull(st.tree))
        if (k == Key.Back) return app.backOrDock()
        // The controls went away with the folder they belonged to.
        if (st.z == "bar" && bar.isEmpty()) st = st.copy(z = if (items.isNotEmpty()) "grid" else "tree")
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
        if (st.z == "bar") {
            // Above the posters: ◀ ▶ from one control to the other, OK for its next value, ▼ back to the posters.
            val at = st.bar.coerceIn(0, bar.size - 1)
            when (k) {
                Key.Left -> set(isMovies, if (at > 0) st.copy(bar = at - 1) else st.copy(z = "tree"))
                Key.Right -> if (at < bar.size - 1) set(isMovies, st.copy(bar = at + 1))
                Key.Up -> app.openDock()
                Key.Down -> if (items.isNotEmpty() && !loading) set(isMovies, st.copy(z = "grid"))
                Key.Ok -> change(isMovies, bar[at].act)
                else -> Unit
            }
            return true
        }
        val row = st.i / cols
        val col = st.i % cols
        when (k) {
            Key.Left -> set(isMovies, if (col > 0) st.copy(i = st.i - 1) else st.copy(z = "tree"))
            Key.Right -> if (col < cols - 1 && st.i + 1 < items.size) set(isMovies, st.copy(i = st.i + 1))
            // From the first row, ▲ reaches the controls when the folder has some; the top menu is one more ▲ away (or Back).
            Key.Up -> if (row > 0) set(isMovies, st.copy(i = st.i - cols)) else if (bar.isNotEmpty()) set(isMovies, st.copy(z = "bar", bar = st.bar.coerceIn(0, bar.size - 1))) else app.openDock()
            Key.Down -> if ((row + 1) * cols < items.size) set(isMovies, st.copy(i = minOf(st.i + cols, items.size - 1)))
            // A poster of the grid stands for a film, not for one copy of it: its page chooses the copy.
            Key.Ok -> items.getOrNull(st.i)?.let { if (isMovies) openMovie(it.id, exact = false) else openSeries(it.id) }
            Key.Menu -> items.getOrNull(st.i)?.let { if (isMovies) saveMovie(it.id, parseTitle(it.name).name) else app.openSave("s:" + it.id, parseTitle(it.name).name) }
            else -> Unit
        }
        return true
    }

    // ---------------------------------------------------------------- movie

    /**
     * Opens a film's page. A film the provider lists several times (a 4K copy, a Full HD one, a VF
     * and a VOSTFR…) has one page, which offers them as a row of versions above its buttons (▲ from
     * the buttons, then ◀ ▶). It opens on the copy being watched; else on [id] itself when that very
     * copy was asked for ([exact]: a search result names its tags); else on the preferred one (see
     * [orderCopies]), in the language the listing is held to.
     */
    fun openMovie(id: Int, push: Boolean = true, exact: Boolean = true) {
        mdet = MovieDetailState(id)
        movie = null; movieInfo = null; movieProgress = null; more = emptyList(); versions = emptyList(); infoId = 0
        if (push) app.go(Screen.MovieDetail)
        detailJob?.cancel(); infoJob?.cancel()
        val lang = if (exact) "" else movieView.shownLang
        val folders = repo.vod.movieCategories.associate { it.key to it.name }
        detailJob = scope.launch {
            val dao = repo.dao
            val (opened, list, at) = withContext(Dispatchers.IO) {
                val m = dao.movie(id) ?: return@withContext Triple(null, emptyList<FilmVersion>(), 0)
                val all = m.groupKey?.let { dao.movieCopies(it) }?.takeIf { copies -> copies.any { it.id == id } } ?: listOf(m)
                val progress = dao.progressOf(all.map { "m:${it.id}" }).filter { !it.finished && it.position > 30_000 }.associateBy { it.parentId }
                val copies = orderCopies(all.map { c -> parseTitle(c.name).tags.let { FilmCopy(c.id, it, languageOf(it), folders[c.categoryKey].orEmpty(), c.sort) } })
                val labels = versionLabels(copies)
                val byId = all.associateBy { it.id }
                val resumed = progress.values.maxByOrNull { it.updatedAt }?.parentId
                Triple(m, copies.mapIndexed { i, c -> FilmVersion(byId.getValue(c.id), labels[i], progress[c.id]) }, pickCopy(copies, resumed, id.takeIf { exact }, lang))
            }
            if (opened == null) return@launch
            versions = list
            showVersion(at)
            // The films that follow this one in its folder, then the folder's first ones: never another copy of this one.
            val film = opened.groupKey ?: "#${opened.id}"
            more = withContext(Dispatchers.IO) {
                val next = repo.posters(neighbourMoviesSql(opened.categoryKey, film, opened.sort, after = true, limit = 4))
                if (next.size >= 4) next
                else (next + repo.posters(neighbourMoviesSql(opened.categoryKey, film, opened.sort, after = false, limit = 4))).distinctBy { it.groupKey ?: "#${it.id}" }.take(4)
            }
        }
    }

    /** Puts the copy [i] of [versions] on the page: its tags, its folder, where the viewer stopped in it. Play then plays that one. */
    private fun showVersion(i: Int) {
        val v = versions.getOrNull(i) ?: return
        movie = v.movie
        movieProgress = v.progress
        mdet = mdet.copy(v = i)
        val id = v.movie.id
        infoJob?.cancel()
        infoJob = scope.launch {
            var info = repo.movieDetails(id)
            // A provider now and then fails a request: the page asks again, twice, rather than stay bare.
            for (wait in listOf(2000L, 5000L)) {
                if (info != null) break
                delay(wait)
                info = repo.movieDetails(id)
            }
            // What the page says of the film is kept from the previous copy when this one's doesn't come.
            if (info != null) { movieInfo = info; infoId = id }
        }
    }

    fun movieButtons(): List<DetailButton> = buildList {
        if (movieProgress != null) {
            add(DetailButton(Icons.Play, tr("Resume"), "resume"))
            add(DetailButton(Icons.Replay, tr("From start"), "start"))
        } else add(DetailButton(Icons.Play, tr("Play"), "start"))
        add(DetailButton(Icons.FolderAdd, tr("Save"), "save"))
    }

    /** Touch: a version is chosen at once, like a tab. */
    fun tapVersion(i: Int) {
        mdet = mdet.copy(z = "ver")
        showVersion(i)
    }

    private fun playMovie(fromStart: Boolean) {
        val m = movie ?: return
        // The container and the length are a copy's own: never another version's.
        val info = movieInfo.takeIf { infoId == m.id }
        val ext = info?.ext ?: m.ext
        val url = repo.movieUrl(m.id, ext) ?: return app.toast(tr("This movie has no stream address"))
        val t = parseTitle(m.name)
        val sub = listOfNotNull(t.year ?: m.year, (info ?: movieInfo)?.genre, durationLabel(info?.durationSecs ?: 0).ifEmpty { null }).joinToString(" · ")
        start(VodPlay("m:${m.id}", "movie", t.name, sub, m.poster, url, m.id, ext), if (fromStart) 0 else movieProgress?.position ?: 0)
    }

    /**
     * "Save to a folder" for a film. Its copies are one film to the viewer, so the copy already in a
     * folder is the one offered (and taken out by a second OK), whichever copy the listing or the
     * page happens to show; a film that isn't saved yet is saved as [id].
     */
    private fun saveMovie(id: Int, title: String) {
        fun open(copies: List<Int>) {
            val saved = repo.favs.flatMapTo(HashSet()) { it.keys }
            app.openSave("m:" + (copies.firstOrNull { "m:$it" in saved } ?: id), title)
        }
        val known = versions.map { it.movie.id }
        if (id in known) open(known) else scope.launch { open(withContext(Dispatchers.IO) { repo.dao.movieCopyIds(id) }) }
    }

    fun kMovie(k: Key): Boolean {
        val d = mdet
        val buttons = movieButtons()
        val step = if (k == Key.Left) -1 else 1
        if (k == Key.Back) return app.back()
        if (d.z == "ver") {
            // The row of versions: ◀ ▶ puts the next copy on the page, ▼ or OK goes back to Play.
            when (k) {
                Key.Left, Key.Right -> if (d.v + step in versions.indices) showVersion(d.v + step)
                Key.Down, Key.Ok -> mdet = d.copy(z = "btn", i = 0)
                else -> Unit
            }
            return true
        }
        if (d.z == "btn") {
            when (k) {
                Key.Left, Key.Right -> mdet = d.copy(i = (d.i + step).coerceIn(0, buttons.size - 1))
                Key.Up -> if (versions.size > 1) mdet = d.copy(z = "ver")
                Key.Down -> if (more.isNotEmpty()) mdet = d.copy(z = "more", i = 0)
                Key.Ok -> when (buttons[d.i.coerceIn(0, buttons.size - 1)].act) {
                    "resume" -> playMovie(fromStart = false)
                    "start" -> playMovie(fromStart = true)
                    else -> movie?.let { saveMovie(it.id, parseTitle(it.name).name) }
                }
                Key.Menu -> movie?.let { saveMovie(it.id, parseTitle(it.name).name) }
                else -> Unit
            }
            return true
        }
        when (k) {
            Key.Left, Key.Right -> mdet = d.copy(i = (d.i + step).coerceIn(0, more.size - 1))
            Key.Up -> mdet = d.copy(z = "btn", i = 0)
            Key.Ok -> more.getOrNull(d.i)?.let { openMovie(it.id, push = false, exact = false) }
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
        if (v.kind == "episode") episodeProgress = episodeProgress + (v.key to p)
        else {
            // The place belongs to the copy that was played: the page offers Resume on that one only.
            val kept = p.takeIf { !it.finished }
            versions = versions.map { if (it.movie.id == v.parentId) it.copy(progress = kept) else it }
            if (movie == null || movie?.id == v.parentId) movieProgress = kept
        }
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
        if (p.pick != null) return app.kPick(k)
        if (p.more >= 0) return app.kMore(k)
        when (k) {
            Key.Back -> return leave()
            Key.PlayPause -> { player.togglePause(); app.showOsd(); return true }
            Key.Menu -> { p.vod?.let { saveVod(it) }; return true }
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
                "sub" -> if (player.subtitleCount == 0) app.toast(tr("No subtitles in this video")) else { app.openPick("sub"); return true }
                "aud" -> if (player.audioCount < 2) app.toast(tr("No other audio track in this video")) else { app.openPick("aud"); return true }
                "save" -> p.vod?.let { saveVod(it) }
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

    private fun saveVod(v: VodPlay) = if (v.kind == "movie") saveMovie(v.parentId, v.title) else app.openSave("s:" + v.parentId, v.title)

    /** A "Continue watching" card: movies and series open their page, which offers Resume. */
    fun openProgress(p: Progress) {
        if (p.kind == "movie") openMovie(p.parentId) else openSeries(p.parentId)
    }

    /** New playlist: forget what was on screen. */
    fun reset() {
        itemsJobs.forEach { it?.cancel() }; detailJob?.cancel(); infoJob?.cancel()
        movies = BrowseState(); series = BrowseState()
        movieItems = emptyList(); seriesItems = emptyList()
        movieLoading = false; seriesLoading = false
        shown.fill("")
        movieView = movieView.copy(langs = emptyList()); seriesView = seriesView.copy(langs = emptyList())
    }
}
