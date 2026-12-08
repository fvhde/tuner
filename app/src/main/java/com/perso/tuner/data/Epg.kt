package com.perso.tuner.data

import android.util.Base64
import android.util.Xml
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    init {
        repeat(WORKERS) { scope.launch(Dispatchers.IO) { worker() } }
    }

    /** Forget everything (new playlist). */
    fun reset() {
        synchronized(lock) { asked.clear(); askedDeep.clear(); queue.clear(); prepared.clear(); xmlLoaded.clear(); xmlWanted.clear() }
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
            if (playlist.epgUrl.isNotBlank()) requestXml(visible, folder) else visible.forEach { if (it.key !in cache) cache[it.key] = emptyList() }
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
                // A short answer must not wipe a full schedule we already hold.
                val held = cache[ch.key]
                if (deep || held == null || held.size <= list.size || (held.lastOrNull()?.end ?: 0) < now) store(ch.key, list)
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
                        channels.forEach { store(it.key, list) }
                    }
                }
                withContext(Dispatchers.Main) {
                    batch.forEach { if (it.key !in cache) cache[it.key] = emptyList() }
                    problem = null
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    batch.forEach { if (it.key !in cache) cache[it.key] = emptyList() }
                    problem = "The guide couldn't be loaded (${e.message ?: e.javaClass.simpleName})"
                }
            } finally {
                synchronized(lock) { batch.forEach { xmlLoaded += it.key } }
                withContext(Dispatchers.Main) { busy-- }
            }
        }
    }

    /** The downloaded XMLTV, refreshed twice a day. An old copy is better than none when the download fails. */
    private fun guideFile(): File {
        val url = repo.playlist?.epgUrl?.trim().orEmpty()
        val file = File(cacheDir, "guide-${url.hashCode()}.xml")
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < 12 * HOUR) return file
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
    }
}
