package com.perso.tuner.data

import com.perso.tuner.text.tr
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeToSequence
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

class ProviderException(message: String) : IOException(message)

/** [timezone]: the zone the server counts in (a past programme's start is asked for in it), null when it doesn't say. */
data class XtAccount(val status: String, val maxConnections: Int?, val formats: List<String>, val timezone: String? = null)
data class XtCategory(val id: String, val name: String)
data class XtStream(
    val id: Int,
    val num: Int?,
    val name: String,
    val icon: String?,
    val epgId: String?,
    val categoryId: String?,
    val archive: Boolean,
    /** How many days back the archive reaches (`tv_archive_duration`), 0 when not said. */
    val archiveDays: Int = 0,
)

data class XtProgramme(val start: Long, val end: Long, val title: String, val desc: String?)

data class XtMovie(val id: Int, val name: String, val poster: String?, val categoryId: String?, val rating: Float?, val year: String?, val ext: String, val added: Long)
data class XtSeries(val id: Int, val name: String, val poster: String?, val categoryId: String?, val rating: Float?, val year: String?, val plot: String?, val genre: String?, val added: Long)

/** What `get_vod_info` adds on top of the catalogue entry. */
data class MovieInfo(
    val plot: String?, val cast: String?, val director: String?, val genre: String?, val year: String?,
    val durationSecs: Int, val rating: Float?, val backdrop: String?, val ext: String?,
)

data class EpisodeInfo(val id: Int, val num: Int, val title: String, val ext: String, val durationSecs: Int, val plot: String?, val image: String?)
data class SeasonInfo(val number: Int, val name: String, val episodes: List<EpisodeInfo>)
data class SeriesInfo(val plot: String?, val cast: String?, val genre: String?, val backdrop: String?, val seasons: List<SeasonInfo>)

private val YEAR = Regex("(19|20)\\d{2}")

/** "2019-05-17", "2019" or "(2019)" → "2019". */
internal fun yearOf(vararg candidates: String?): String? =
    candidates.firstNotNullOfOrNull { c -> c?.let { YEAR.find(it)?.value } }

/** Providers send ratings as "7.4", 7.4, "N/A" or 0 for unknown. */
internal fun ratingOf(raw: String?): Float? = raw?.toFloatOrNull()?.takeIf { it > 0f }

/** Either seconds, or "01:45:00" / "105 min". */
internal fun durationOf(secs: Int?, text: String?): Int {
    if (secs != null && secs > 0) return secs
    val t = text?.trim() ?: return 0
    val parts = t.split(':').mapNotNull { it.trim().toIntOrNull() }
    if (parts.size == 3) return parts[0] * 3600 + parts[1] * 60 + parts[2]
    if (parts.size == 2) return parts[0] * 60 + parts[1]
    return (t.takeWhile { it.isDigit() }.toIntOrNull() ?: 0) * 60
}

private fun JsonObject.firstImage(key: String): String? = when (val v = this[key]) {
    is JsonArray -> v.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
    is JsonPrimitive -> v.contentOrNull?.takeIf { it.isNotBlank() }
    else -> null
}

/**
 * "tv.example.net:8080/player_api.php?…" → "http://tv.example.net:8080".
 * People paste all sorts of things here; only the scheme, host and port matter.
 */
fun normalizeServer(input: String): String? {
    var s = input.trim()
    if (s.isEmpty()) return null
    if (!s.contains("://")) s = "http://$s"
    val url = s.toHttpUrlOrNull() ?: return null
    val defaultPort = HttpUrl.defaultPort(url.scheme)
    return url.scheme + "://" + url.host + if (url.port != defaultPort) ":${url.port}" else ""
}

internal fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

internal fun JsonObject.int(key: String): Int? = str(key)?.toDoubleOrNull()?.toInt()

/** Xtream sends guide titles as base64; a few panels send them plain. */
internal fun decodeEpgText(raw: String?, base64: (String) -> ByteArray?): String? {
    if (raw.isNullOrBlank()) return null
    val bytes = base64(raw) ?: return raw.trim()
    val text = String(bytes, Charsets.UTF_8)
    // Plain text that happens to be valid base64 decodes to garbage: keep the original then.
    return if (text.any { it == '�' }) raw.trim() else text.trim().takeIf { it.isNotEmpty() }
}

class XtreamApi(private val http: OkHttpClient, private val playlist: Playlist) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val base = playlist.server.trimEnd('/')

    private fun api(action: String?, vararg extra: Pair<String, String>): HttpUrl {
        val b = ("$base/player_api.php").toHttpUrlOrNull()?.newBuilder()
            ?: throw ProviderException(tr("The server address isn't valid"))
        b.addQueryParameter("username", playlist.user).addQueryParameter("password", playlist.pass)
        if (action != null) b.addQueryParameter("action", action)
        extra.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return b.build()
    }

    private fun call(url: HttpUrl): Response {
        val res = try {
            http.newCall(Request.Builder().url(url).build()).execute()
        } catch (e: IOException) {
            throw ProviderException(tr("Can't reach the server (%s)", e.message ?: e.javaClass.simpleName))
        }
        if (!res.isSuccessful) {
            val code = res.code
            res.close()
            throw ProviderException(
                when (code) {
                    401, 403 -> tr("The provider refused this username and password (HTTP %d)", code)
                    404 -> tr("This server has no Xtream API (HTTP 404)")
                    else -> tr("The provider answered with an error (HTTP %d)", code)
                }
            )
        }
        return res
    }

    fun account(): XtAccount {
        val text = call(api(null)).use { it.body?.string().orEmpty() }
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        val info = root?.get("user_info") as? JsonObject
            ?: throw ProviderException(tr("The server answered, but not like an Xtream provider"))
        if (info.int("auth") == 0) throw ProviderException(tr("The provider refused this username and password"))
        val formats = (info["allowed_output_formats"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        val zone = (root["server_info"] as? JsonObject)?.let { Catchup.serverZone(it.str("timezone"), it.str("time_now"), it.str("timestamp_now")?.toLongOrNull()) }
        return XtAccount(info.str("status") ?: "Active", info.int("max_connections"), formats, zone)
    }

    fun liveCategories(): List<XtCategory> = categories("get_live_categories")
    fun vodCategories(): List<XtCategory> = categories("get_vod_categories")
    fun seriesCategories(): List<XtCategory> = categories("get_series_categories")

    private fun categories(action: String): List<XtCategory> {
        val text = call(api(action)).use { it.body?.string().orEmpty() }
        val arr = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            XtCategory(o.str("category_id") ?: return@mapNotNull null, o.str("category_name") ?: tr("Unnamed"))
        }
    }

    /** Streams a (often many MB) list and hands it over in batches, so it never sits in memory whole. */
    @OptIn(ExperimentalSerializationApi::class)
    private fun <T> streamList(action: String, batchSize: Int, onBatch: (List<T>) -> Unit, map: (JsonObject) -> T?) {
        call(api(action)).use { res ->
            val input = res.body?.byteStream() ?: return
            val batch = ArrayList<T>(batchSize)
            try {
                for (el in json.decodeToSequence<JsonElement>(input, DecodeSequenceMode.ARRAY_WRAPPED)) {
                    batch += map(el as? JsonObject ?: continue) ?: continue
                    if (batch.size >= batchSize) {
                        onBatch(ArrayList(batch)); batch.clear()
                    }
                }
            } catch (e: kotlinx.serialization.SerializationException) {
                throw ProviderException(tr("The provider sent a list Tuner can't read"))
            }
            if (batch.isNotEmpty()) onBatch(batch)
        }
    }

    fun liveStreams(batchSize: Int = 500, onBatch: (List<XtStream>) -> Unit) = streamList("get_live_streams", batchSize, onBatch) { o ->
        val id = o.int("stream_id") ?: return@streamList null
        XtStream(
            id = id,
            num = o.int("num"),
            name = o.str("name") ?: tr("Channel %d", id),
            icon = o.str("stream_icon"),
            epgId = o.str("epg_channel_id"),
            categoryId = o.str("category_id"),
            archive = (o.int("tv_archive") ?: 0) > 0,
            archiveDays = o.int("tv_archive_duration") ?: 0,
        )
    }

    fun vodStreams(batchSize: Int = 500, onBatch: (List<XtMovie>) -> Unit) = streamList("get_vod_streams", batchSize, onBatch) { o ->
        val id = o.int("stream_id") ?: return@streamList null
        val name = o.str("name") ?: tr("Movie %d", id)
        XtMovie(
            id, name, o.str("stream_icon"), o.str("category_id"), ratingOf(o.str("rating")),
            parseTitle(name).year ?: yearOf(o.str("year"), o.str("releaseDate"), o.str("release_date")),
            o.str("container_extension") ?: "mp4", o.str("added")?.toLongOrNull() ?: 0,
        )
    }

    fun seriesList(batchSize: Int = 500, onBatch: (List<XtSeries>) -> Unit) = streamList("get_series", batchSize, onBatch) { o ->
        val id = o.int("series_id") ?: return@streamList null
        val name = o.str("name") ?: tr("Series %d", id)
        XtSeries(
            id, name, o.str("cover"), o.str("category_id"), ratingOf(o.str("rating")),
            yearOf(o.str("releaseDate"), o.str("release_date"), o.str("year")) ?: parseTitle(name).year,
            o.str("plot"), o.str("genre"), o.str("last_modified")?.toLongOrNull() ?: 0,
        )
    }

    private fun obj(action: String, vararg extra: Pair<String, String>): JsonObject? {
        val text = call(api(action, *extra)).use { it.body?.string().orEmpty() }
        return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
    }

    fun movieInfo(id: Int): MovieInfo? {
        val root = obj("get_vod_info", "vod_id" to id.toString()) ?: return null
        val info = root["info"] as? JsonObject ?: return null
        val data = root["movie_data"] as? JsonObject
        return MovieInfo(
            plot = info.str("plot") ?: info.str("description"),
            cast = info.str("cast") ?: info.str("actors"),
            director = info.str("director"),
            genre = info.str("genre"),
            year = yearOf(info.str("releasedate"), info.str("release_date"), info.str("year")),
            durationSecs = durationOf(info.int("duration_secs"), info.str("duration")),
            rating = ratingOf(info.str("rating")),
            backdrop = info.firstImage("backdrop_path"),
            ext = data?.str("container_extension"),
        )
    }

    fun seriesInfo(id: Int): SeriesInfo? {
        val root = obj("get_series_info", "series_id" to id.toString()) ?: return null
        val info = root["info"] as? JsonObject
        // Season names, when the provider bothers to give them.
        val names = (root["seasons"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .mapNotNull { s -> s.int("season_number")?.let { n -> s.str("name")?.let { n to it } } }.toMap()
        // "episodes" is an object keyed by season number, or (some panels) an array of arrays.
        val groups: List<Pair<Int?, JsonArray>> = when (val e = root["episodes"]) {
            is JsonObject -> e.entries.mapNotNull { (k, v) -> (v as? JsonArray)?.let { k.toIntOrNull() to it } }
            is JsonArray -> e.mapNotNull { (it as? JsonArray)?.let { a -> null to a } }
            else -> emptyList()
        }
        val seasons = groups.mapNotNull { (key, list) ->
            val episodes = list.mapNotNull { it as? JsonObject }.mapIndexedNotNull { i, o ->
                val epId = o.int("id") ?: return@mapIndexedNotNull null
                val meta = o["info"] as? JsonObject
                val num = o.int("episode_num") ?: (i + 1)
                EpisodeInfo(
                    epId, num, episodeTitle(o.str("title").orEmpty(), num, tr("Episode %d", num)), o.str("container_extension") ?: "mp4",
                    durationOf(meta?.int("duration_secs"), meta?.str("duration")), meta?.str("plot") ?: meta?.str("overview"), meta?.str("movie_image"),
                )
            }.sortedBy { it.num }
            if (episodes.isEmpty()) return@mapNotNull null
            val number = key ?: (list.firstOrNull() as? JsonObject)?.int("season") ?: return@mapNotNull null
            SeasonInfo(number, names[number]?.takeIf { it.isNotBlank() } ?: if (number == 0) tr("Specials") else tr("Season %d", number), episodes)
        }.sortedBy { if (it.number == 0) Int.MAX_VALUE else it.number }
        return SeriesInfo(info?.str("plot"), info?.str("cast"), info?.str("genre"), info?.firstImage("backdrop_path"), seasons)
    }

    /** Now and the next programmes of one channel. Times are absolute, so no time-zone guessing. */
    fun shortEpg(streamId: Int, limit: Int, base64: (String) -> ByteArray?): List<XtProgramme> {
        val text = call(api("get_short_epg", "stream_id" to streamId.toString(), "limit" to limit.toString()))
            .use { it.body?.string().orEmpty() }
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        return listings(root, base64)
    }

    /**
     * Every programme the provider has for one channel (days of it, a few hundred KB).
     * `get_short_epg` is capped at four entries on many panels, which is not enough for the guide grid.
     */
    fun fullEpg(streamId: Int, from: Long, to: Long, base64: (String) -> ByteArray?): List<XtProgramme> {
        val root = obj("get_simple_data_table", "stream_id" to streamId.toString()) ?: return emptyList()
        return listings(root, base64).filter { it.end > from && it.start < to }
    }

    private fun listings(root: JsonObject, base64: (String) -> ByteArray?): List<XtProgramme> {
        val list = root["epg_listings"] as? JsonArray ?: return emptyList()
        return list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val start = o.str("start_timestamp")?.toLongOrNull() ?: return@mapNotNull null
            val stop = o.str("stop_timestamp")?.toLongOrNull() ?: return@mapNotNull null
            if (stop <= start) return@mapNotNull null
            XtProgramme(
                start * 1000, stop * 1000,
                decodeEpgText(o.str("title"), base64) ?: tr("No title"),
                decodeEpgText(o.str("description"), base64),
            )
        }.sortedBy { it.start }
    }

    /**
     * From adb only (`--ez test_archive true`): what the provider keeps for catch-up, said in the log (tag
     * TunerArchive) without the account or an address in it. How many channels have an archive and how many days
     * it holds, which sports channels are among them, and whether a programme of two hours ago comes, in the two
     * ways Xtream servers are asked for one.
     */
    fun probeArchive(log: (String) -> Unit): String? {
        data class Kept(val id: Int, val name: String, val days: Int)
        val kept = ArrayList<Kept>()
        var total = 0
        streamList<Kept?>("get_live_streams", 1000, { batch -> kept += batch.filterNotNull() }) { o ->
            total++
            if ((o.int("tv_archive") ?: 0) <= 0) null
            else Kept(o.int("stream_id") ?: return@streamList null, o.str("name").orEmpty(), o.int("tv_archive_duration") ?: 0)
        }
        log("channels: $total, with an archive: ${kept.size}")
        kept.groupingBy { it.days }.eachCount().toSortedMap().forEach { (days, n) -> log("  archive of $days days: $n channels") }
        val sport = Regex("(?i)bein|canal\\+?.*(sport|foot)|rmc sport|eurosport|dazn|l.?equipe|arena sport|sky sport|ligue ?1|foot")
        val sports = kept.filter { sport.containsMatchIn(it.name) }
        log("sports channels with an archive: ${sports.size}")
        sports.take(40).forEach { log("  ${it.name}: ${it.days} days") }
        // The server's own time zone: the start of a programme is asked for in it.
        val zone = runCatching {
            val root = call(api(null)).use { json.parseToJsonElement(it.body?.string().orEmpty()) as JsonObject }
            (root["server_info"] as? JsonObject)?.let { info ->
                log("server says zone ${info.str("timezone") ?: "-"}, clock ${info.str("time_now") ?: "-"}")
                Catchup.serverZone(info.str("timezone"), info.str("time_now"), info.str("timestamp_now")?.toLongOrNull())
            }
        }.getOrNull()
        log("server time zone: ${zone ?: "not said"}")
        val tz = zone?.let { java.util.TimeZone.getTimeZone(it) } ?: java.util.TimeZone.getDefault()
        val target = sports.firstOrNull() ?: kept.firstOrNull() ?: return null
        val startAt = (System.currentTimeMillis() - 2 * 3_600_000L) / 300_000L * 300_000L
        fun format(pattern: String) = java.text.SimpleDateFormat(pattern, java.util.Locale.US).apply { timeZone = tz }.format(java.util.Date(startAt))
        log("trying ${target.name}, 30 min from two hours ago")
        val tries = listOf(
            "path" to "$base/timeshift/${playlist.user}/${playlist.pass}/30/${format("yyyy-MM-dd:HH-mm")}/${target.id}.ts",
            "php" to ("$base/streaming/timeshift.php").toHttpUrlOrNull()?.newBuilder()?.addQueryParameter("username", playlist.user)
                ?.addQueryParameter("password", playlist.pass)?.addQueryParameter("stream", target.id.toString())
                ?.addQueryParameter("start", format("yyyy-MM-dd:HH-mm"))?.addQueryParameter("duration", "30")?.build()?.toString(),
        )
        for ((way, url) in tries) if (url != null) log("  $way: ${sniff(url)}")
        return tries.first().second
    }

    /**
     * What an address sends (a test probe): its HTTP code and type, and what its first bytes are. Whatever it quotes
     * of its answer goes without the login.
     */
    fun sniff(url: String): String = runCatching {
        http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute().use { res ->
            val head = ByteArray(1024)
            val n = res.body?.byteStream()?.let { input -> var read = 0; while (read < head.size) { val k = input.read(head, read, head.size - read); if (k < 0) break; read += k }; read } ?: 0
            // MPEG-TS: a 0x47 every 188 bytes, from wherever the first whole packet starts.
            val sync = (0 until 188).firstOrNull { k -> k + 376 < n && head[k] == 0x47.toByte() && head[k + 188] == 0x47.toByte() && head[k + 376] == 0x47.toByte() }
            val kind = when {
                sync != null -> "MPEG-TS (packets from byte $sync)"
                String(head, 0, n.coerceAtMost(7)) == "#EXTM3U" -> "HLS playlist"
                n == 0 -> "nothing"
                else -> "\"" + String(head, 0, n.coerceAtMost(120)).map { if (it.code in 32..126) it else '.' }.joinToString("")
                    .replace(playlist.user, "USER").replace(playlist.pass, "PASS") + "\""
            }
            val moved = if (res.priorResponse != null) ", redirected" else ""
            "HTTP ${res.code}$moved, ${res.header("Content-Type") ?: "no type"}, first $n bytes: $kind"
        }
    }.getOrElse { "failed: ${it.javaClass.simpleName}" }

    fun liveUrl(streamId: Int, format: String) = "$base/live/${playlist.user}/${playlist.pass}/$streamId.$format"
    fun movieUrl(id: Int, ext: String) = "$base/movie/${playlist.user}/${playlist.pass}/$id.$ext"
    fun episodeUrl(id: Int, ext: String) = "$base/series/${playlist.user}/${playlist.pass}/$id.$ext"
}
