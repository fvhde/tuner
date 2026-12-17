package com.perso.tuner.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.perso.tuner.text.tr
import com.perso.tuner.text.trc
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

const val LIVE = "live"
const val VOD = "vod"
const val SERIES = "series"
const val USER_AGENT = "Tuner/0.1 (Android TV)"

/** Which list of channels a screen is showing: one of the user's folders, a provider folder, or everything. */
sealed interface FolderRef {
    data object All : FolderRef
    data class User(val id: Long) : FolderRef
    data class Cat(val key: String) : FolderRef

    fun encode(): String = when (this) {
        All -> "all"
        is User -> "u:$id"
        is Cat -> "c:$key"
    }

    companion object {
        fun decode(s: String?): FolderRef? = when {
            s == null -> null
            s == "all" -> All
            s.startsWith("u:") -> s.drop(2).toLongOrNull()?.let { User(it) }
            s.startsWith("c:") -> Cat(s.drop(2))
            else -> null
        }
    }
}

data class UserFolder(val id: Long, val name: String, val keys: List<String>)

/** Everything the screens need about the playlist, held in memory: 10k channels are only a few MB. */
class Library(val categories: List<Category>, val channels: List<Channel>) {
    val visibleCategories: List<Category> = categories.filter { !it.hidden }
    val byCategory: Map<String, List<Channel>> = channels.groupBy { it.categoryKey }
    val byKey: Map<String, Channel> = channels.associateBy { it.key }
    val categoryByKey: Map<String, Category> = categories.associateBy { it.key }

    /** "All channels" leaves out the folders the user chose to hide. */
    val visibleChannels: List<Channel> = run {
        val hidden = categories.filter { it.hidden }.mapTo(HashSet()) { it.key }
        if (hidden.isEmpty()) channels else channels.filter { it.categoryKey !in hidden }
    }
    private val byNumber: Map<Int, Channel> = HashMap<Int, Channel>(channels.size * 2).also { map ->
        channels.forEach { if (!map.containsKey(it.num)) map[it.num] = it }
    }

    fun byNumber(n: Int): Channel? = byNumber[n]
    val isEmpty get() = channels.isEmpty()

    companion object {
        val EMPTY = Library(emptyList(), emptyList())
    }
}

/** The movie and series folders with their sizes. The titles themselves stay in the database. */
class VodIndex(
    val movieCategories: List<Category>,
    val seriesCategories: List<Category>,
    private val movieCounts: Map<String, KeyCount>,
    private val seriesCounts: Map<String, KeyCount>,
) {
    /** How many the provider lists. */
    val movies: Int = movieCounts.values.sumOf { it.n }
    val series: Int = seriesCounts.values.sumOf { it.n }

    /** How many titles a folder shows: the copies of one film are one poster there. */
    fun count(category: Category): Int = (if (category.kind == VOD) movieCounts else seriesCounts)[category.key]?.titles ?: 0

    companion object {
        val EMPTY = VodIndex(emptyList(), emptyList(), emptyMap(), emptyMap())
    }
}

data class VodSync(val running: Boolean = false, val movies: Int? = null, val series: Int? = null, val error: String? = null)

data class SyncState(
    val running: Boolean = false,
    val connected: Boolean = false,
    val folders: Int? = null,
    val channels: Int? = null,
    val done: Boolean = false,
    val error: String? = null,
)

class Repo(context: Context) {
    val prefs = Prefs(context)
    private val db = TunerDb.open(context)
    val dao = db.dao()

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
        }
        .build()

    var ready by mutableStateOf(false)
        private set
    var playlist by mutableStateOf<Playlist?>(null)
        private set
    var library by mutableStateOf(Library.EMPTY)
        private set

    /**
     * How this provider's archive is asked (Prefs.catchupForm: "path", "php", "m3u", "" not found out yet, "none"),
     * held as state so that what shows it (Settings, the playback buttons) follows when the detector learns it.
     */
    private var catchupFormState by mutableStateOf<String?>(null)
    var catchupForm: String
        get() = catchupFormState ?: prefs.catchupForm
        set(v) { prefs.catchupForm = v; catchupFormState = v }
    var favs by mutableStateOf(emptyList<UserFolder>())
        private set
    var sync by mutableStateOf(SyncState())
        private set
    var vod by mutableStateOf(VodIndex.EMPTY)
        private set
    var vodSync by mutableStateOf(VodSync())
        private set

    /** Most recent first: what the user started and didn't finish. */
    var continueWatching by mutableStateOf(emptyList<Progress>())
        private set

    /** For work nobody waits for, which must not end with the screen that happened to start it. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val movieInfo = HashMap<Int, MovieInfo>()
    private val seriesInfo = HashMap<Int, SeriesInfo>()

    fun xtream(): XtreamApi? = playlist?.takeIf { it.isXtream }?.let { XtreamApi(http, it) }

    /**
     * What an address sends, from its first bytes (catch-up checks a past programme this way before playing it). A
     * provider may say it keeps a channel and send nothing for it: an empty answer, a page of text, or a refusal.
     */
    suspend fun sniff(url: String): Sniff = withContext(Dispatchers.IO) {
        runCatching {
            sniffer.newCall(Request.Builder().url(url).build()).execute().use { res ->
                if (!res.isSuccessful) return@use Sniff.EMPTY
                val head = ByteArray(564)
                val input = res.body?.byteStream() ?: return@use Sniff.EMPTY
                var n = 0
                while (n < head.size) { val k = input.read(head, n, head.size - n); if (k < 0) break; n += k }
                Catchup.sniffed(head, n, res.header("Content-Type"))
            }
        }.getOrElse { Sniff.FAILED }
    }

    /** The same client, held to a few seconds: a check must not keep the picture waiting. */
    private val sniffer by lazy { http.newBuilder().callTimeout(8, TimeUnit.SECONDS).build() }

    /**
     * The zone an Xtream server counts in, asked of it when not known yet (a playlist loaded before Tuner kept it).
     * A call to the provider's API, not a stream: it doesn't take the connection.
     */
    suspend fun ensureCatchupZone() = withContext(Dispatchers.IO) {
        if (prefs.catchupZone.isNotBlank()) return@withContext
        runCatching { xtream()?.account()?.timezone }.getOrNull()?.let { prefs.catchupZone = it }
    }

    /** First read at launch: credentials (slow keystore), then the stored channels and folders. */
    suspend fun load() {
        val (p, lib, folders) = withContext(Dispatchers.IO) {
            dao.purgeProgrammes(System.currentTimeMillis() - 6 * 3600_000L)
            Triple(prefs.loadPlaylist(), readLibrary(), readFavs())
        }
        playlist = p
        library = lib
        favs = folders
        vod = withContext(Dispatchers.IO) { readVodIndex() }
        refreshContinue()
        ready = true
        // Not at once: the first seconds belong to the channel that starts playing.
        background.launch { delay(2500); runCatching { keyCatalogue() } }
    }

    private suspend fun readVodIndex() = VodIndex(
        dao.categories(VOD), dao.categories(SERIES),
        dao.movieCounts().associateBy { it.key }, dao.seriesCounts().associateBy { it.key },
    )

    /** A listing written by [listingSql] or one of its neighbours. */
    suspend fun posters(query: Sql): List<PosterItem> = dao.posters(SimpleSQLiteQuery(query.text, query.args.toTypedArray()))

    /**
     * Gives the titles stored by a version of Tuner that kept no sort title, language or grouping key
     * their own (see [catalogueKeys]), so that the catalogue a viewer already has is sorted, filtered
     * and grouped like a freshly downloaded one without their doing anything. It runs once, in the
     * background after the first launch that follows the update; later launches find nothing to do.
     *
     * In small batches: the database has a single writer, and the guide must be able to write
     * between two of them. A launch cut short simply carries on at the next one.
     * Returns how many titles were given their keys.
     */
    suspend fun keyCatalogue(batch: Int = 400): Int = withContext(Dispatchers.IO) {
        var done = 0
        var after = Int.MIN_VALUE
        while (true) {
            val rows = dao.unkeyedMovies(after, batch)
            if (rows.isEmpty()) break
            db.withTransaction { for (r in rows) catalogueKeys(r.name, r.year).let { dao.keyMovie(r.id, it.sortTitle, it.lang, it.groupKey) } }
            after = rows.last().id
            done += rows.size
        }
        after = Int.MIN_VALUE
        while (true) {
            val rows = dao.unkeyedSeries(after, batch)
            if (rows.isEmpty()) break
            db.withTransaction { for (r in rows) catalogueKeys(r.name, r.year).let { dao.keySeries(r.id, it.sortTitle, it.lang) } }
            after = rows.last().id
            done += rows.size
        }
        if (done > 0) {
            // The folders' sizes change now that copies count as one, and the screens read their listing again.
            val index = readVodIndex()
            withContext(Dispatchers.Main) { vod = index }
        }
        done
    }

    /**
     * Movies and series, after the channels: catalogues of 50k+ titles are common and take a while,
     * and nobody should wait for them before watching TV. Rows go straight from the network to the database.
     */
    suspend fun syncVod() {
        val p = playlist?.takeIf { it.isXtream } ?: return
        if (vodSync.running) return
        vodSync = VodSync(running = true)
        try {
            withContext(Dispatchers.IO) {
                val api = XtreamApi(http, p)
                val hidden = dao.hiddenCategoryKeys().toHashSet()
                fun cats(kind: String, list: List<XtCategory>) =
                    list.mapIndexed { i, c -> Category("$kind:${c.id}", kind, tidyName(c.name), i, hidden = "$kind:${c.id}" in hidden) }

                // New titles are written over the old ones as they arrive, and what the provider no longer
                // lists is removed at the end. The catalogue is therefore never empty while it refreshes
                // (someone may be browsing it), and no long transaction stalls the guide meanwhile.
                val movieCats = cats(VOD, api.vodCategories())
                val movies = HashSet<Int>()
                api.vodStreams { batch ->
                    val rows = batch.mapIndexed { i, m ->
                        val keys = catalogueKeys(m.name, m.year)
                        Movie(m.id, m.name, m.poster, "$VOD:${m.categoryId ?: NONE}", m.rating, m.year, m.ext, m.added, movies.size + i, keys.sortTitle, keys.lang, keys.groupKey)
                    }
                    rows.forEach { movies += it.id }
                    dao.insertMovies(rows)
                }
                if (movies.isEmpty() && dao.movieIds().isNotEmpty()) throw ProviderException(tr("the provider sent an empty movie list"))
                dao.movieIds().filter { it !in movies }.chunked(500).forEach { dao.deleteMoviesById(it) }
                db.withTransaction { dao.deleteCategories(VOD); dao.insertCategories(movieCats) }
                withContext(Dispatchers.Main) { vodSync = vodSync.copy(movies = movies.size) }

                val seriesCats = cats(SERIES, api.seriesCategories())
                val shows = HashSet<Int>()
                api.seriesList { batch ->
                    val rows = batch.mapIndexed { i, x ->
                        val keys = catalogueKeys(x.name, x.year)
                        Series(x.id, x.name, x.poster, "$SERIES:${x.categoryId ?: NONE}", x.rating, x.year, x.plot, x.genre, x.added, shows.size + i, keys.sortTitle, keys.lang)
                    }
                    rows.forEach { shows += it.id }
                    dao.insertSeries(rows)
                }
                if (shows.isEmpty() && dao.seriesIds().isNotEmpty()) throw ProviderException(tr("the provider sent an empty series list"))
                dao.seriesIds().filter { it !in shows }.chunked(500).forEach { dao.deleteSeriesById(it) }
                db.withTransaction { dao.deleteCategories(SERIES); dao.insertCategories(seriesCats) }
                withContext(Dispatchers.Main) { vodSync = vodSync.copy(series = shows.size) }
            }
            vod = withContext(Dispatchers.IO) { readVodIndex() }
            movieInfo.clear(); seriesInfo.clear()
            vodSync = vodSync.copy(running = false)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            vod = withContext(Dispatchers.IO) { readVodIndex() }
            vodSync = vodSync.copy(running = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    suspend fun movieDetails(id: Int): MovieInfo? = movieInfo[id] ?: withContext(Dispatchers.IO) {
        runCatching { xtream()?.movieInfo(id) }.getOrNull()
    }?.also { movieInfo[id] = it }

    suspend fun seriesDetails(id: Int): SeriesInfo? = seriesInfo[id] ?: withContext(Dispatchers.IO) {
        runCatching { xtream()?.seriesInfo(id) }.getOrNull()
    }?.also { seriesInfo[id] = it }

    fun movieUrl(id: Int, ext: String): String? = xtream()?.movieUrl(id, ext)
    fun episodeUrl(id: Int, ext: String): String? = xtream()?.episodeUrl(id, ext)

    suspend fun saveProgress(p: Progress) {
        withContext(Dispatchers.IO) { dao.saveProgress(p) }
        refreshContinue()
    }

    suspend fun refreshContinue() {
        // One card per series (its latest episode), finished things left out.
        val seen = HashSet<String>()
        continueWatching = withContext(Dispatchers.IO) { dao.recentProgress(60) }
            .filter { !it.finished && it.position > 30_000 }
            .filter { seen.add(if (it.kind == "episode") "s${it.parentId}" else it.key) }
            .take(12)
    }

    private suspend fun readLibrary() = Library(dao.categories(LIVE), dao.channels())

    private suspend fun readFavs(): List<UserFolder> {
        val items = dao.folderItems().groupBy { it.folderId }
        return dao.folders().map { f -> UserFolder(f.id, f.name, items[f.id].orEmpty().map { it.itemKey }) }
    }

    /**
     * Downloads the playlist and replaces the stored channels. Progress lands in [sync];
     * on failure the previous channels are left untouched.
     */
    suspend fun sync(p: Playlist): Boolean {
        sync = SyncState(running = true)
        return try {
            val (cats, chans, announcedEpg) = withContext(Dispatchers.IO) { if (p.isXtream) fetchXtream(p) else fetchM3u(p) }
            if (chans.isEmpty()) throw ProviderException(tr("The playlist has no live channels"))
            val lib = withContext(Dispatchers.IO) {
                val hidden = dao.hiddenCategoryKeys().toHashSet()
                // Another provider reuses the same channel ids for other channels: its stored guide must go.
                val old = playlist
                val sameProvider = old != null && old.type == p.type && old.server == p.server && old.user == p.user && old.url == p.url
                // What was found out about another provider's catch-up says nothing of this one's.
                if (!sameProvider) catchupForm = ""
                db.withTransaction {
                    if (!sameProvider) { dao.deleteAllProgrammes(); dao.deleteEpgStates() }
                    dao.deleteCategories(LIVE)
                    dao.deleteChannels()
                    dao.insertCategories(cats.map { if (it.key in hidden) it.copy(hidden = true) else it })
                    chans.chunked(500).forEach { dao.insertChannels(it) }
                }
                // Use the guide address announced by the playlist when the user didn't give one.
                val saved = p.copy(updatedAt = System.currentTimeMillis(), epgUrl = p.epgUrl.ifBlank { announcedEpg.orEmpty() })
                prefs.savePlaylist(saved)
                saved to readLibrary()
            }
            playlist = lib.first
            library = lib.second
            sync = sync.copy(running = false, done = true)
            true
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            sync = sync.copy(running = false, error = e.message ?: tr("Something went wrong (%s)", e.javaClass.simpleName))
            false
        }
    }

    private suspend fun progress(update: (SyncState) -> SyncState) = withContext(Dispatchers.Main) { sync = update(sync) }

    private suspend fun fetchXtream(p: Playlist): Triple<List<Category>, List<Channel>, String?> {
        val api = XtreamApi(http, p)
        // The zone the server counts in: a past programme's start is asked for in it (catch-up).
        api.account().timezone?.let { prefs.catchupZone = it }
        progress { it.copy(connected = true) }
        val cats = api.liveCategories()
        progress { it.copy(folders = cats.size) }
        val known = cats.mapTo(HashSet()) { it.id }
        val channels = ArrayList<Channel>(12_000)
        val usedNumbers = HashSet<Int>()
        var orphan = false
        api.liveStreams { batch ->
            for (s in batch) {
                val cat = s.categoryId?.takeIf { it in known }
                if (cat == null) orphan = true
                // Providers usually number channels; fall back to the position when they don't (or repeat one).
                val num = s.num?.takeIf { it > 0 && usedNumbers.add(it) } ?: (channels.size + 1).also { usedNumbers.add(it) }
                channels += Channel(
                    key = "x:${s.id}", num = num, name = channelName(s.name), logo = s.icon, epgId = s.epgId,
                    categoryKey = "$LIVE:${cat ?: NONE}", streamId = s.id, url = null,
                    sort = channels.size, archive = s.archive, archiveDays = s.archiveDays,
                )
            }
        }
        progress { it.copy(channels = channels.size) }
        val categories = cats.mapIndexedTo(ArrayList()) { i, c -> Category("$LIVE:${c.id}", LIVE, tidyName(c.name), i) }
        if (orphan) categories += Category("$LIVE:$NONE", LIVE, trc("folder", "Other"), categories.size)
        // Folders the provider lists but that hold no channel are noise in the tree.
        val used = channels.mapTo(HashSet()) { it.categoryKey }
        return Triple(categories.filter { it.key in used }, channels, null)
    }

    private suspend fun fetchM3u(p: Playlist): Triple<List<Category>, List<Channel>, String?> {
        val req = Request.Builder().url(p.url.trim()).build()
        val res = try {
            http.newCall(req).execute()
        } catch (e: IllegalArgumentException) {
            throw ProviderException(tr("The playlist address isn't valid"))
        } catch (e: IOException) {
            throw ProviderException(tr("Can't reach the playlist (%s)", e.message ?: e.javaClass.simpleName))
        }
        res.use {
            if (!res.isSuccessful) throw ProviderException(tr("The playlist address answered with an error (HTTP %d)", res.code))
            progress { it.copy(connected = true) }
            val categories = LinkedHashMap<String, Category>()
            val channels = ArrayList<Channel>(12_000)
            val keys = HashSet<String>()
            val usedNumbers = HashSet<Int>()
            val body = res.body ?: throw ProviderException(tr("The playlist is empty"))
            val epgUrl = body.byteStream().let(::maybeGunzip).bufferedReader().use { reader ->
                parseM3u(reader) { e ->
                    if (isVodUrl(e.url)) return@parseM3u
                    // Channels without a group go to a folder of Tuner's own: its key stays "Other", its name is translated.
                    val group = e.group ?: "Other"
                    val cat = categories.getOrPut(group) { Category("$LIVE:g:$group", LIVE, if (e.group == null) trc("folder", "Other") else tidyName(group), categories.size) }
                    var key = "m:" + fnv64(e.url)
                    while (!keys.add(key)) key += "+"
                    val num = e.number?.takeIf { it > 0 && usedNumbers.add(it) } ?: (channels.size + 1).also { usedNumbers.add(it) }
                    channels += Channel(
                        key, num, channelName(e.name), e.logo, e.tvgId, cat.key, null, e.url, channels.size,
                        archive = e.catchup != null, archiveDays = e.catchupDays, catchup = e.catchup,
                    )
                }
            }
            progress { it.copy(folders = categories.size, channels = channels.size) }
            return Triple(categories.values.toList(), channels, epgUrl)
        }
    }

    /** Hides or shows a provider folder: of channels ("live:…"), films ("vod:…") or series ("series:…"). */
    suspend fun setHidden(key: String, hidden: Boolean) {
        withContext(Dispatchers.IO) { dao.setCategoryHidden(key, hidden) }
        reread(key.substringBefore(':'))
    }

    /** Every provider folder of one [kind] (LIVE, VOD or SERIES) hidden, or shown. */
    suspend fun setAllHidden(kind: String, hidden: Boolean) {
        withContext(Dispatchers.IO) { dao.setAllCategoriesHidden(kind, hidden) }
        reread(kind)
    }

    private suspend fun reread(kind: String) {
        if (kind == LIVE) library = withContext(Dispatchers.IO) { readLibrary() }
        else vod = withContext(Dispatchers.IO) { readVodIndex() }
    }

    suspend fun renameFolder(id: Long, name: String) {
        favs = withContext(Dispatchers.IO) { dao.renameFolder(id, name); readFavs() }
    }

    /** Moves a folder of the viewer's one place up ([by] -1) or down (+1) among theirs. False when it can't go further. */
    suspend fun moveFolder(id: Long, by: Int): Boolean {
        val order = favs.map { it.id }.toMutableList()
        val at = order.indexOf(id)
        val to = at + by
        if (at < 0 || to !in order.indices) return false
        order.add(to, order.removeAt(at))
        favs = withContext(Dispatchers.IO) {
            db.withTransaction { order.forEachIndexed { i, f -> dao.setFolderSort(f, i) } }
            readFavs()
        }
        return true
    }

    /** Adds the item to the folder, or removes it when it is already there. Returns true when added. */
    suspend fun toggleFav(folderId: Long, itemKey: String): Boolean {
        val has = favs.firstOrNull { it.id == folderId }?.keys?.contains(itemKey) == true
        favs = withContext(Dispatchers.IO) {
            if (has) dao.deleteFolderItem(folderId, itemKey)
            else dao.insertFolderItem(FolderItem(folderId, itemKey, System.currentTimeMillis()))
            readFavs()
        }
        return !has
    }

    suspend fun createFolder(name: String, itemKey: String?): Long {
        val (id, list) = withContext(Dispatchers.IO) {
            val id = dao.insertFolder(Folder(name = name, sort = favs.size))
            if (itemKey != null) dao.insertFolderItem(FolderItem(id, itemKey, System.currentTimeMillis()))
            id to readFavs()
        }
        favs = list
        return id
    }

    suspend fun deleteFolder(id: Long) {
        favs = withContext(Dispatchers.IO) { dao.deleteFolderItems(id); dao.deleteFolder(id); readFavs() }
    }

    /** Forgets the provider and everything downloaded from it. The user's folders are kept. */
    suspend fun forgetPlaylist() {
        withContext(Dispatchers.IO) {
            prefs.savePlaylist(null)
            db.withTransaction {
                dao.deleteCategories(LIVE); dao.deleteChannels(); dao.deleteAllProgrammes(); dao.deleteEpgStates()
                dao.deleteCategories(VOD); dao.deleteMovies(); dao.deleteCategories(SERIES); dao.deleteSeries()
            }
        }
        playlist = null
        vod = VodIndex.EMPTY
        library = Library.EMPTY
    }

    /** Where to get the stream. For Xtream the address is built from the login, in the wanted container format. */
    fun streamUrl(ch: Channel, format: String): String? {
        ch.url?.let { return it }
        val id = ch.streamId ?: return null
        return xtream()?.liveUrl(id, format)
    }

    private companion object {
        const val NONE = "_none"

        fun fnv64(s: String): String {
            var h = -0x340d631b7bdddcdbL
            for (c in s) { h = h xor c.code.toLong(); h *= 0x100000001b3L }
            return java.lang.Long.toHexString(h)
        }
    }
}
