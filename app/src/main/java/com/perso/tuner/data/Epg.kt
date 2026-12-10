package com.perso.tuner.data

import android.util.Base64
import android.util.Xml
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.perso.tuner.text.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import kotlinx.coroutines.channels.Channel as Signal

data class Prog(val start: Long, val end: Long, val title: String, val desc: String?)

/**
 * Guides often list a slot twice (two sources merged by the provider) or let programmes overlap.
 * Keeps the first programme of each slot and trims the next one to start where it ends, so the
 * grid never has to draw two titles on top of each other.
 */
fun List<Prog>.withoutOverlaps(): List<Prog> {
    val out = ArrayList<Prog>(size)
    for (p in sortedBy { it.start }) {
        val last = out.lastOrNull()
        when {
            last == null || p.start >= last.end -> out += p
            p.end - last.end >= 5 * 60_000L -> out += p.copy(start = last.end)
            // else: inside the previous programme, or only a sliver left of it
        }
    }
    return out
}

fun List<Prog>.at(time: Long): Prog? = firstOrNull { it.start <= time && it.end > time }
fun List<Prog>.after(p: Prog): Prog? = firstOrNull { it.start >= p.end }

/**
 * The guide, loaded only for what is on screen.
 *
 * With 10k channels a full guide is slow to download and mostly never looked at, so:
 * - Xtream: one small request per visible channel (now + the next programmes), a few at a time,
 *   most recently requested first so fast scrolling doesn't queue up stale rows;
 * - M3U + XMLTV: the guide file is downloaded once, then read again for each folder that gets opened.
 *
 * A channel that comes out of this with nothing is then looked for, by name, in the second guide when
 * the user has given one (Settings › Playlist): see [wantExtra].
 */
class Epg(private val repo: Repo, private val scope: CoroutineScope, private val cacheDir: File) {
    /** Channel key → programmes sorted by start. Missing = not loaded yet, empty = no guide data. */
    val cache = mutableStateMapOf<String, List<Prog>>()

    /** Requests still running; the guide header shows "Loading…" while this is above zero. */
    var busy by mutableIntStateOf(0)
        private set
    var problem by mutableStateOf<String?>(null)
        private set

    private val lock = Any()
    private val asked = HashMap<String, Long>()
    private val askedDeep = HashMap<String, Long>()
    private val queue = ArrayDeque<Pair<Channel, Boolean>>()
    private val tokens = Signal<Unit>(Signal.UNLIMITED)

    /** Channels whose stored guide and fetch times have been read from the database this session. */
    private val prepared = HashSet<String>()

    private val xmlLoaded = HashSet<String>()
    private val xmlWanted = LinkedHashMap<String, Channel>()
    private var xmlJob: Job? = null

    /** The second guide: channels waiting to be looked for in it, and when each was last looked for. */
    private val extraWanted = LinkedHashMap<String, Channel>()
    private val extraTried = HashMap<String, Long>()
    private var extraJob: Job? = null

    /** The channel names the second guide lists, and the copy of the file they were read from. */
    private var extraNames: Set<String> = emptySet()
    private var extraNamesOf = ""

    /** The provider's whole guide, one file for every channel: what [cover] and [searchProgrammes] read. */
    val whole = ProviderGuide(repo, scope, cacheDir)

    /** Channels waiting for [cover], and how far their guide is wanted. */
    private val coverWanted = LinkedHashMap<String, Channel>()
    private var coverTo = 0L
    private var coverJob: Job? = null

    /** What a copy of the whole guide (told by its date) turned out to hold for a channel: the end of its last programme. */
    private val coverKnown = HashMap<String, Pair<Long, Long>>()

    init {
        repeat(WORKERS) { scope.launch(Dispatchers.IO) { worker() } }
    }

    /** Forget everything (new playlist). */
    fun reset() {
        synchronized(lock) {
            asked.clear(); askedDeep.clear(); queue.clear(); prepared.clear(); xmlLoaded.clear(); xmlWanted.clear()
            extraWanted.clear(); extraTried.clear(); coverWanted.clear(); coverKnown.clear(); coverTo = 0
        }
        cache.clear()
        problem = null
    }

    /**
     * Ask for the guide of the channels now on screen. [folder] is the whole list they belong to;
     * the XMLTV path loads it in one pass since the file has to be read end to end anyway.
     */
    fun request(visible: List<Channel>, folder: List<Channel> = visible, deep: Boolean = false) {
        val playlist = repo.playlist ?: return
        if (!playlist.isXtream) {
            if (playlist.epgUrl.isNotBlank()) requestXml(visible, folder)
            else visible.forEach { if (it.key !in cache) cache[it.key] = emptyList(); if (cache[it.key].isNullOrEmpty()) wantExtra(it) }
            return
        }
        // What was downloaded before is shown first, for the whole folder in one read; the provider is
        // then only asked about the rows on screen, and only those whose guide is old or running out.
        val unread = synchronized(lock) { (visible.asSequence() + folder.asSequence().take(PRELOAD)).filter { prepared.add(it.key) }.toList() }
        if (unread.isEmpty()) requestXtream(visible, deep)
        else scope.launch(Dispatchers.IO) {
            prepare(unread)
            withContext(Dispatchers.Main) { requestXtream(visible, deep) }
        }
    }

    /** Reads the stored guide and its fetch times for [channels]. */
    private suspend fun prepare(channels: List<Channel>) {
        try {
            val states = channels.map { it.key }.chunked(500).flatMap { repo.dao.epgStates(it) }
            synchronized(lock) {
                for (s in states) {
                    if (s.shortAt > 0 && s.channelKey !in asked) asked[s.channelKey] = s.shortAt
                    if (s.deepAt > 0 && s.channelKey !in askedDeep) askedDeep[s.channelKey] = s.deepAt
                }
            }
            fromDb(channels)
            // Fetched before and nothing stored: the provider has no guide for it. Say so rather than "Loading…".
            val known = states.mapTo(HashSet()) { it.channelKey }
            withContext(Dispatchers.Main) { channels.forEach { if (it.key in known && it.key !in cache) cache[it.key] = emptyList() } }
            channels.forEach { if (it.key in known && cache[it.key].isNullOrEmpty()) wantExtra(it) }
        } catch (e: Exception) {
            synchronized(lock) { channels.forEach { prepared.remove(it.key) } }
        }
    }

    /**
     * [deep] asks for the channel's whole schedule (the guide grid needs hours ahead); otherwise
     * just now and next, which is all a channel list or the OSD shows and is far lighter.
     */
    private fun requestXtream(visible: List<Channel>, deep: Boolean) {
        val now = System.currentTimeMillis()
        var added = 0
        synchronized(lock) {
            for (ch in visible) {
                if (ch.streamId == null) continue
                val lastDeep = askedDeep[ch.key]
                val lastShort = asked[ch.key]
                val held = cache[ch.key]
                val fresh = if (deep) {
                    // A full schedule is good for half a day, as long as it still reaches a few hours ahead
                    // (or the channel has no guide at all, which doesn't change by asking again).
                    lastDeep != null && now - lastDeep < DEEP_TTL && (held.isNullOrEmpty() || held.last().end > now + 2 * HOUR)
                } else {
                    (lastDeep != null && now - lastDeep < TTL) || (lastShort != null && now - lastShort < TTL) ||
                        // Still know what is on now and what comes next: nothing to ask.
                        ((lastDeep != null || lastShort != null) && held != null && held.at(now)?.let { held.after(it) } != null)
                }
                if (fresh) continue
                (if (deep) askedDeep else asked)[ch.key] = now
                queue.addLast(ch to deep)
                added++
                while (queue.size > MAX_QUEUE) queue.removeFirst().let { (old, wasDeep) -> (if (wasDeep) askedDeep else asked).remove(old.key) }
            }
        }
        repeat(added) { tokens.trySend(Unit) }
    }

    private suspend fun worker() {
        for (token in tokens) {
            val (ch, deep) = synchronized(lock) { queue.removeLastOrNull() } ?: continue
            withContext(Dispatchers.Main) { busy++ }
            try {
                if (ch.key !in cache) fromDb(listOf(ch))
                val api = repo.xtream() ?: continue
                val now = System.currentTimeMillis()
                val fetched = if (deep) api.fullEpg(ch.streamId!!, now - PAST, now + 36 * HOUR, ::base64) else api.shortEpg(ch.streamId!!, 8, ::base64)
                val list = fetched.map { Prog(it.start, it.end, it.title, it.desc) }
                val held = cache[ch.key]
                if (list.isEmpty()) {
                    // The provider has nothing for it. What is held stays (it may be the second guide's), and that guide is asked.
                    if (held == null) store(ch.key, list)
                    wantExtra(ch)
                }
                // A short answer must not wipe a full schedule we already hold.
                else if (deep || held == null || held.size <= list.size || (held.lastOrNull()?.end ?: 0) < now) store(ch.key, list)
                val (shortAt, deepAt) = synchronized(lock) { (asked[ch.key] ?: 0L) to (askedDeep[ch.key] ?: 0L) }
                repo.dao.saveEpgState(EpgState(ch.key, shortAt, deepAt))
            } catch (e: Exception) {
                // Leave what we had on screen and allow another try in a few minutes.
                synchronized(lock) { (if (deep) askedDeep else asked)[ch.key] = System.currentTimeMillis() - (if (deep) DEEP_TTL else TTL) + RETRY }
                withContext(Dispatchers.Main) { if (ch.key !in cache) cache[ch.key] = emptyList() }
            } finally {
                withContext(Dispatchers.Main) { busy-- }
            }
        }
    }

    private suspend fun fromDb(channels: List<Channel>) {
        val from = System.currentTimeMillis() - PAST
        val rows = channels.map { it.key }.chunked(500).flatMap { repo.dao.programmes(it, from) }.groupBy { it.channelKey }
        if (rows.isEmpty()) return
        withContext(Dispatchers.Main) {
            rows.forEach { (key, list) -> cache[key] = list.map { Prog(it.start, it.end, it.title, it.desc) } }
        }
    }

    private suspend fun store(key: String, raw: List<Prog>) {
        val list = raw.withoutOverlaps()
        // Screen first: the database write can queue behind a long import.
        withContext(Dispatchers.Main) { cache[key] = list }
        repo.dao.deleteProgrammes(key)
        if (list.isNotEmpty()) repo.dao.insertProgrammes(list.map { Programme(0, key, it.start, it.end, it.title, it.desc) })
    }

    private fun requestXml(visible: List<Channel>, folder: List<Channel>) {
        synchronized(lock) {
            // Visible rows first, then the rest of the folder, up to a sane amount per pass.
            for (ch in visible.asSequence() + folder.asSequence()) {
                if (xmlWanted.size >= XML_BATCH) break
                if (ch.key in xmlLoaded || ch.key in xmlWanted) continue
                xmlWanted[ch.key] = ch
            }
            if (xmlWanted.isEmpty() || xmlJob?.isActive == true) return
        }
        xmlJob = scope.launch(Dispatchers.IO) { runXml() }
    }

    private suspend fun runXml() {
        while (true) {
            val batch = synchronized(lock) { xmlWanted.values.toList().also { xmlWanted.clear() } }
            if (batch.isEmpty()) return
            withContext(Dispatchers.Main) { busy++ }
            try {
                fromDb(batch.filter { it.key !in cache })
                val now = System.currentTimeMillis()
                // Channels whose stored guide still reaches a few hours ahead don't need the file read again.
                val stale = batch.filter { ch -> ch.epgId != null && (cache[ch.key]?.lastOrNull()?.end ?: 0) < now + 3 * HOUR }
                if (stale.isNotEmpty()) {
                    val file = guideFile()
                    val byId = stale.groupBy { it.epgId!! }
                    val found = HashMap<String, ArrayList<Prog>>()
                    file.inputStream().let(::maybeGunzip).use { input ->
                        val parser = Xml.newPullParser()
                        parser.setInput(input, null)
                        parseXmlTv(parser, byId.keys, now - PAST, now + 36 * HOUR) { id, start, end, title, desc ->
                            found.getOrPut(id) { ArrayList() } += Prog(start, end, title, desc)
                        }
                    }
                    for ((id, channels) in byId) {
                        val list = found[id].orEmpty().sortedBy { it.start }
                        // Nothing in the file must not wipe what the second guide gave.
                        channels.forEach { if (list.isNotEmpty() || cache[it.key].isNullOrEmpty()) store(it.key, list) }
                    }
                }
                withContext(Dispatchers.Main) {
                    batch.forEach { if (it.key !in cache) cache[it.key] = emptyList() }
                    problem = null
                }
                batch.forEach { if (cache[it.key].isNullOrEmpty()) wantExtra(it) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    batch.forEach { if (it.key !in cache) cache[it.key] = emptyList() }
                    problem = tr("The guide couldn't be loaded (%s)", e.message ?: e.javaClass.simpleName)
                }
            } finally {
                synchronized(lock) { batch.forEach { xmlLoaded += it.key } }
                withContext(Dispatchers.Main) { busy-- }
            }
        }
    }

    /**
     * [ch] has no guide of its own: look for it in the second guide, if there is one. Requests are
     * gathered for a moment, since they come one channel at a time and the file is read once for all of them.
     */
    private fun wantExtra(ch: Channel) {
        val url = repo.prefs.extraGuide
        if (url.isBlank()) return
        synchronized(lock) {
            if (ch.key in extraWanted || System.currentTimeMillis() - (extraTried[ch.key] ?: 0L) < EXTRA_TTL) return
            extraWanted[ch.key] = ch
            if (extraJob != null) return
            extraJob = scope.launch(Dispatchers.IO) { delay(EXTRA_WAIT); runExtra(url) }
        }
    }

    private suspend fun runExtra(url: String) {
        while (true) {
            val batch = synchronized(lock) {
                if (extraWanted.isEmpty()) { extraJob = null; return }
                extraWanted.values.toList().also { extraWanted.clear() }
            }
            val now = System.currentTimeMillis()
            var triedAt = now
            var counted = false
            try {
                val file = guideFile(url, EXTRA_TTL)
                val listed = extraIndex(file)
                // A channel goes by its name, else by the guide id its provider gave it. A guide that lists
                // its channels settles here who is in it; one that doesn't has to be read through to find out.
                val byName = HashMap<String, ArrayList<Channel>>()
                for (ch in batch) {
                    val names = listOfNotNull(guideName(ch.name), ch.epgId?.let(::guideNameOfId)).filter { it.isNotEmpty() }
                    val name = if (listed.isEmpty()) names.firstOrNull() else names.firstOrNull { it in listed }
                    if (name != null) byName.getOrPut(name) { ArrayList() } += ch
                }
                if (byName.isNotEmpty()) {
                    withContext(Dispatchers.Main) { busy++ }
                    counted = true
                    val found = HashMap<String, ArrayList<Prog>>()
                    file.inputStream().let(::maybeGunzip).use { input ->
                        val parser = Xml.newPullParser()
                        parser.setInput(input, null)
                        parseXmlTvByName(parser, byName.keys, now - PAST, now + 36 * HOUR) { name, start, end, title, desc ->
                            found.getOrPut(name) { ArrayList() } += Prog(start, end, title, desc)
                        }
                    }
                    for ((name, channels) in byName) {
                        val list = found[name]?.sortedBy { it.start } ?: continue
                        channels.forEach { store(it.key, list) }
                    }
                }
            } catch (e: Exception) {
                // The second guide is a bonus: without it the rows stay as the provider left them. Try again in a while.
                triedAt = now - EXTRA_TTL + RETRY
            } finally {
                synchronized(lock) { batch.forEach { extraTried[it.key] = triedAt } }
                if (counted) withContext(Dispatchers.Main) { busy-- }
            }
        }
    }

    /**
     * Makes sure the guide of [channels] reaches [to], for a grid sent to tonight or to the time of a
     * programme found in Search. A channel's own guide can stop short of it: the per-channel answers are
     * asked for 36 hours and kept half a day (and some providers give far less per channel than their
     * whole guide holds), and a guide file is only read again when a channel has under three hours left.
     * What is missing is taken from the provider's whole guide, which costs a download of tens of MB
     * when it isn't in the cache, so this is only called when the viewer asked to see that far.
     */
    fun cover(channels: List<Channel>, to: Long) {
        if (providerGuideUrl(repo.playlist) == null) return
        synchronized(lock) {
            channels.forEach { if (!it.epgId.isNullOrBlank()) coverWanted[it.key] = it }
            coverTo = maxOf(coverTo, to)
            if (coverWanted.isEmpty() || coverJob != null) return
            coverJob = scope.launch(Dispatchers.IO) { runCover() }
        }
    }

    private suspend fun runCover() {
        while (true) {
            // The per-channel requests are the cheap source: those on their way answer first, and only then is it known who is short.
            delay(COVER_WAIT)
            var waited = 0
            while (waited++ < 40 && (busy > 0 || synchronized(lock) { queue.isNotEmpty() })) delay(250)
            val (batch, to) = synchronized(lock) {
                if (coverWanted.isEmpty()) { coverJob = null; return }
                (coverWanted.values.toList() to coverTo).also { coverWanted.clear(); coverTo = 0 }
            }
            var counted = false
            try {
                val now = System.currentTimeMillis()
                val stamp = whole.stamp()
                val short = batch.filter { ch ->
                    val reach = cache[ch.key]?.lastOrNull()?.end ?: 0L
                    val known = synchronized(lock) { coverKnown[ch.key] }
                    // Short of it, unless this very copy of the file is known to go no further for the channel.
                    reach < to - COVER_SLACK && (known == null || known.first != stamp || known.second > reach)
                }
                if (short.isEmpty()) continue
                withContext(Dispatchers.Main) { busy++ }
                counted = true
                val file = whole.get() ?: continue
                val copy = file.lastModified()
                val byId = short.groupBy { it.epgId!! }
                val job = kotlin.coroutines.coroutineContext[Job]
                val found = file.inputStream().let(::maybeGunzip).use { input ->
                    readProgrammes(input, byId.keys, now - PAST, now + AHEAD) { job?.isActive != false }
                }
                for ((id, sharing) in byId) {
                    val list = found[id].orEmpty()
                    val fileReach = list.lastOrNull()?.end ?: 0L
                    for (ch in sharing) {
                        synchronized(lock) { coverKnown[ch.key] = copy to fileReach }
                        // What the channel's own answer gave stays as it is: the file only adds what comes after it.
                        val held = cache[ch.key].orEmpty()
                        val reach = held.lastOrNull()?.end ?: 0L
                        val more = list.filter { it.end > reach }
                        if (more.isNotEmpty()) store(ch.key, held + more)
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // A bonus, like the second guide: without it the rows stay as they were.
            } finally {
                if (counted) withContext(Dispatchers.Main) { busy-- }
            }
        }
    }

    /**
     * The programmes whose title has [needle] in it, on air now or starting within two days, on the
     * channels that aren't in a hidden folder: at most [limit], those on air first, then the soonest.
     * They are looked for in the provider's whole guide; [onFetch] is told when that has to be
     * downloaded first, which can take a while. Cancelling the caller stops the reading within a moment.
     */
    suspend fun searchProgrammes(needle: String, limit: Int, onFetch: () -> Unit = {}): List<FoundProgramme> {
        val found = withContext(Dispatchers.IO) {
            // One channel for each of the guide's ids: the first of the playlist, when several qualities share one.
            val byId = HashMap<String, Channel>()
            for (c in repo.library.visibleChannels) { val id = c.epgId; if (!id.isNullOrBlank() && id !in byId) byId[id] = c }
            if (byId.isEmpty()) return@withContext emptyList()
            if (!whole.atHand()) withContext(Dispatchers.Main) { onFetch() }
            val file = whole.get() ?: return@withContext emptyList()
            val job = kotlin.coroutines.coroutineContext[Job]
            val now = System.currentTimeMillis()
            file.inputStream().let(::maybeGunzip).use { input ->
                findProgrammes(input, byId, needle, now, now + AHEAD, limit) { job?.isActive != false }
            }
        }
        return found
    }

    /** The names the second guide lists, read once for each copy of the file. */
    private fun extraIndex(file: File): Set<String> {
        val copy = "${file.path}:${file.lastModified()}"
        if (copy != extraNamesOf) {
            extraNames = file.inputStream().let(::maybeGunzip).use { input ->
                val parser = Xml.newPullParser()
                parser.setInput(input, null)
                xmlTvChannelNames(parser)
            }
            extraNamesOf = copy
        }
        return extraNames
    }

    /** A downloaded XMLTV, refreshed when older than [maxAge]. An old copy is better than none when the download fails. */
    private fun guideFile(url: String = repo.playlist?.epgUrl?.trim().orEmpty(), maxAge: Long = 12 * HOUR): File {
        val file = File(cacheDir, "guide-${url.hashCode()}.xml")
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < maxAge) return file
        try {
            repo.http.newCall(Request.Builder().url(url).build()).execute().use { res ->
                if (!res.isSuccessful) throw java.io.IOException("HTTP ${res.code}")
                val tmp = File(cacheDir, file.name + ".part")
                res.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it, 1 shl 16) } }
                if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
            }
        } catch (e: Exception) {
            if (!file.exists()) throw e
        }
        return file
    }

    private fun base64(s: String): ByteArray? = try {
        Base64.decode(s, Base64.DEFAULT)
    } catch (e: IllegalArgumentException) {
        null
    }

    private companion object {
        const val WORKERS = 3
        const val MAX_QUEUE = 60
        const val XML_BATCH = 600
        const val HOUR = 3600_000L
        const val TTL = 3 * HOUR
        const val DEEP_TTL = 12 * HOUR
        const val PRELOAD = 400
        const val RETRY = 5 * 60_000L
        const val PAST = 3 * HOUR
        /** The second guide is downloaded once a day, and a channel looked for in it once a day. */
        const val EXTRA_TTL = 24 * HOUR
        const val EXTRA_WAIT = 1500L
        /** How far ahead the whole guide is read: a search looks two days ahead, and the grid may be sent to what it finds. */
        const val AHEAD = 48 * HOUR
        const val COVER_WAIT = 1200L
        /** A guide that stops within half an hour of the time wanted is close enough: not worth reading the whole file for. */
        const val COVER_SLACK = HOUR / 2
    }
}
