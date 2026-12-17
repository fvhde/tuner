package com.perso.tuner.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/*
 * Catch-up: a channel's past programmes, from the provider's archive. Nothing here is particular to one provider.
 * What a channel keeps comes from the playlist (Xtream's `tv_archive` and `tv_archive_duration`, an M3U's `catchup`
 * attributes); the zone its server counts in from the server itself (Xtream's account answer). How the server wants
 * to be asked is found out by asking: Xtream servers take one of two forms, tried in turn the first time a past
 * programme is played, and the one that answers is remembered (Prefs.catchupForm). When none does, catch-up is
 * taken not to work with this provider, and nothing offers it.
 */

/** An address for a past programme, and the way ([form]) it was made, remembered once one plays. */
data class CatchupUrl(val form: String, val url: String)

/** What an address sent: a stream ([MEDIA]), nothing worth playing ([EMPTY]: empty, text, a refusal), or no answer. */
enum class Sniff { MEDIA, EMPTY, FAILED }

object Catchup {
    /** Xtream's two ways: `/timeshift/user/pass/minutes/start/id.ts`, and `/streaming/timeshift.php?…`. */
    const val PATH = "path"
    const val PHP = "php"

    /** An M3U playlist's own way, as it says it for each channel. */
    const val M3U = "m3u"

    /** Nothing worked: catch-up is not offered. */
    const val NONE = "none"

    private const val MINUTE = 60_000L
    private const val DAY = 24 * 60 * MINUTE

    /**
     * How far back [ch]'s archive reaches, in ms: 0 when it keeps none. A channel said to keep one without saying
     * how long (an older list, a playlist that doesn't say) is taken to keep a day.
     */
    fun reach(ch: Channel): Long = if (!ch.archive) 0 else maxOf(1, ch.archiveDays) * DAY

    /**
     * True when what [ch] showed from [start] can be asked for at [now]: inside its archive (less a few minutes, as
     * the oldest hour goes while it is being watched), and already begun.
     */
    fun keeps(ch: Channel, start: Long, now: Long, form: String): Boolean =
        form != NONE && reach(ch) > 0 && start < now - MINUTE && start > now - reach(ch) + 10 * MINUTE

    /**
     * What the first [n] bytes of an answer are: MPEG-TS (a 0x47 every 188 bytes), an HLS playlist, or something else
     * that isn't text, are a stream; nothing, or text (an HTML page, a JSON error), is not.
     */
    fun sniffed(head: ByteArray, n: Int, type: String?): Sniff {
        if (n <= 0) return Sniff.EMPTY
        val ts = (0 until 188).any { k -> k + 376 < n && head[k] == 0x47.toByte() && head[k + 188] == 0x47.toByte() && head[k + 376] == 0x47.toByte() }
        if (ts || String(head, 0, n.coerceAtMost(7), Charsets.ISO_8859_1) == "#EXTM3U") return Sniff.MEDIA
        val start = String(head, 0, n.coerceAtMost(64), Charsets.ISO_8859_1).trimStart()
        val text = type?.substringBefore(';')?.trim()?.lowercase()?.let { it.startsWith("text/") || it.endsWith("/json") } == true
        return if (text || start.startsWith("<") || start.startsWith("{") || n < 188) Sniff.EMPTY else Sniff.MEDIA
    }

    /**
     * The zone a server counts in: the one it names ([name]), when Java knows it and the server's own clock agrees;
     * otherwise the offset that clock shows, as "GMT+hh:mm" ([timeNow] is its local time, "yyyy-MM-dd HH:mm:ss",
     * [timestampNow] the same moment in seconds UTC); null when it says neither. A name Java doesn't know would
     * silently be GMT, and a server may name one zone and keep its clock in another.
     */
    fun serverZone(name: String?, timeNow: String?, timestampNow: Long?): String? {
        val named = name?.trim()?.takeIf { it.isNotEmpty() && it in TimeZone.getAvailableIDs() }
        val utc = timestampNow?.takeIf { it > 0 }
        val local = timeNow?.trim()?.let { runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(it) }.getOrNull() }
        // In quarter hours: the two readings are a moment apart, and no zone is finer.
        val offset = if (utc == null || local == null) null else (Math.round((local.time / 1000 - utc) / 900.0) * 15).toInt().takeIf { it in -14 * 60..14 * 60 }
        if (offset == null) return named
        if (named != null && TimeZone.getTimeZone(named).getOffset(utc!! * 1000) / 60_000 == offset) return named
        val a = Math.abs(offset)
        return "GMT%s%02d:%02d".format(Locale.US, if (offset < 0) "-" else "+", a / 60, a % 60)
    }

    /**
     * The addresses to try for [ch] from [start] for [minutes], the way remembered ([form]) first, the other after it;
     * none when catch-up doesn't work with this provider. [zone] is the server's.
     */
    fun urls(p: Playlist, ch: Channel, start: Long, minutes: Int, zone: TimeZone, form: String): List<CatchupUrl> {
        if (form == NONE || !ch.archive) return emptyList()
        if (p.isXtream) {
            val id = ch.streamId ?: return emptyList()
            val base = p.server.trimEnd('/')
            val at = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US).apply { timeZone = zone }.format(Date(start))
            val path = CatchupUrl(PATH, "$base/timeshift/${p.user}/${p.pass}/$minutes/$at/$id.ts")
            val php = ("$base/streaming/timeshift.php").toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("username", p.user)?.addQueryParameter("password", p.pass)
                ?.addQueryParameter("stream", id.toString())?.addQueryParameter("start", at)
                ?.addQueryParameter("duration", minutes.toString())?.build()?.toString()?.let { CatchupUrl(PHP, it) }
            return listOfNotNull(path, php).sortedBy { if (it.form == form) 0 else 1 }
        }
        val rule = ch.catchup ?: return emptyList()
        val url = ch.url ?: return emptyList()
        return listOfNotNull(m3uUrl(rule, url, start, minutes, System.currentTimeMillis(), zone)?.let { CatchupUrl(M3U, it) })
    }

    /**
     * An M3U channel's past, from its rule ("mode|source"), its live address and the times: the conventions of Kodi's
     * IPTV Simple and TiviMate. "default": the source is the whole address; "append": it goes after the live one;
     * "shift": `utc` and `lutc` go after the live one; "flussonic": the live address names the start and length;
     * "xc": the live address is Xtream's, made a `/timeshift/` one. Null for a mode not known.
     */
    fun m3uUrl(rule: String, live: String, start: Long, minutes: Int, now: Long, zone: TimeZone): String? {
        val mode = rule.substringBefore('|')
        val source = rule.substringAfter('|', "")
        val times = Times(start / 1000, start / 1000 + minutes * 60L, now / 1000, zone)
        return when (mode) {
            "default" -> source.takeIf { it.isNotBlank() }?.let(times::fill)
            "append" -> live + times.fill(source.ifBlank { "?utc={utc}&lutc={lutc}" })
            "shift" -> live + (if ('?' in live) "&" else "?") + times.fill("utc={utc}&lutc={lutc}")
            "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> flussonic(live, times)
            "xc" -> XTREAM_LIVE.matchEntire(live)?.let { m ->
                val (host, user, pass, id, ext) = m.destructured
                "$host/timeshift/$user/$pass/$minutes/${times.format("Y-m-d:H-M")}/$id.${ext.ifBlank { "ts" }}"
            }
            else -> null
        }
    }

    /** `http://host/live/user/pass/123.ts`, or without `live/`, or without an extension. */
    private val XTREAM_LIVE = Regex("""(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\d+)(?:\.(\w+))?""")

    /** Flussonic names the start in the address: `…/index.m3u8` → `…/index-START-LENGTH.m3u8`, `…/mpegts` → `…/timeshift_abs-START.ts`. */
    private fun flussonic(live: String, t: Times): String? {
        val path = live.substringBefore('?')
        val query = live.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
        return when {
            path.endsWith("/mpegts") -> path.removeSuffix("/mpegts") + "/timeshift_abs-${t.start}.ts$query"
            path.endsWith(".m3u8") -> {
                val name = path.substringAfterLast('/').removeSuffix(".m3u8")
                path.substringBeforeLast('/') + "/$name-${t.start}-${t.end - t.start}.m3u8$query"
            }
            else -> null
        }
    }

    /** The times a source may ask for, in seconds, and the ways it may ask: `{utc}`, `${start}`, `{duration:60}`, `{utc:Y-m-d}`… */
    private class Times(val start: Long, val end: Long, val now: Long, val zone: TimeZone) {
        fun format(pattern: String, at: Long = start): String {
            val java = pattern.map { c ->
                when (c) { 'Y' -> "yyyy"; 'm' -> "MM"; 'd' -> "dd"; 'H' -> "HH"; 'M' -> "mm"; 'S' -> "ss"; else -> if (c.isLetter()) "'$c'" else c.toString() }
            }.joinToString("")
            return SimpleDateFormat(java, Locale.US).apply { timeZone = zone }.format(Date(at * 1000))
        }

        fun fill(template: String): String = PLACE.replace(template) { m ->
            val name = m.groupValues[1].lowercase()
            val arg = m.groupValues[2]
            val value = when (name) {
                "utc", "start", "timestamp" -> if (name == "timestamp") now else start
                "utcend", "end" -> end
                "lutc", "now" -> now
                "duration" -> end - start
                "offset" -> now - start
                "y" -> return@replace format("Y")
                "m" -> return@replace if (m.groupValues[1] == "M") format("M") else format("m")
                "d" -> return@replace format("d")
                "h" -> return@replace format("H")
                "s" -> return@replace format("S")
                else -> return@replace m.value
            }
            when {
                arg.isEmpty() -> value.toString()
                // {duration:60}: in minutes.
                arg.all { it.isDigit() } -> (value / maxOf(1, arg.toLong())).toString()
                // {utc:Y-m-d:H-M}: written out.
                else -> format(arg, value)
            }
        }

        private companion object {
            val PLACE = Regex("""\$?\{(\w+)(?::([^}]+))?}""")
        }
    }
}
