package com.perso.tuner.data

import com.perso.tuner.text.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.text.Normalizer
import java.util.concurrent.CancellationException

/**
 * The address of the provider's whole guide, every channel in one XMLTV file: `xmltv.php` for Xtream,
 * the playlist's own guide address for M3U. Null when the playlist has none.
 * It carries the provider login: it is never logged and never shown.
 */
fun providerGuideUrl(p: Playlist?): String? {
    p ?: return null
    return if (p.isXtream) {
        "${p.server}/xmltv.php".toHttpUrlOrNull()?.newBuilder()?.addQueryParameter("username", p.user)?.addQueryParameter("password", p.pass)?.build()?.toString()
    } else p.epgUrl.trim().takeIf { it.isNotEmpty() }
}

/**
 * The provider's whole guide as a file in the cache: tens of MB, downloaded when it is missing or over
 * six hours old. It is the file the football screen reads (`Football.scanGuide` keeps it under the same
 * name by the same rule), so whoever asks first pays for the download and the others find it there.
 * A download goes on when the one who asked for it has stopped waiting, and those who ask meanwhile
 * wait for that one instead of starting another.
 */
class ProviderGuide(private val repo: Repo, private val scope: CoroutineScope, private val cacheDir: File) {
    private var fetch: Deferred<Unit>? = null
    private var failedAt = 0L

    private val file get() = File(cacheDir, NAME)

    /** Which guide the file was downloaded from (a number made from the address, not the address). */
    private val source get() = File(cacheDir, "football-guide.for")

    /**
     * Whether the copy in the cache belongs to [url]. The football screen downloads the file without
     * saying where from, so a copy with no note is taken as the present playlist's; one noted as
     * another playlist's is not, however young.
     */
    private fun ours(url: String): Boolean {
        val noted = runCatching { source.readText().trim() }.getOrNull()
        return noted.isNullOrEmpty() || noted == url.hashCode().toString()
    }

    private fun current(url: String): Boolean {
        val f = file
        return f.exists() && System.currentTimeMillis() - f.lastModified() < MAX_AGE && ours(url)
    }

    /** True when a copy young enough to be read as it is lies in the cache: asking for it downloads nothing. */
    fun atHand(): Boolean = providerGuideUrl(repo.playlist)?.let(::current) == true

    /** The date of the copy that would be read without a download, 0 when there is none. */
    fun stamp(): Long = if (atHand()) file.lastModified() else 0L

    /**
     * The file, downloaded first when it is missing or old. An old copy is better than none when the
     * download fails; null when the playlist has no whole guide or none could be had.
     */
    suspend fun get(): File? {
        val url = providerGuideUrl(repo.playlist) ?: return null
        if (!current(url)) {
            val running = synchronized(this) {
                // A download that just failed is not tried again on every letter typed in Search.
                fetch?.takeIf { it.isActive }
                    ?: (if (System.currentTimeMillis() - failedAt < RETRY) null else scope.async(Dispatchers.IO) { download(url) }.also { fetch = it })
            }
            running?.await()
        }
        return file.takeIf { it.exists() && ours(url) }
    }

    private fun download(url: String) {
        try {
            repo.http.newCall(Request.Builder().url(url).build()).execute().use { res ->
                if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                // Not the football screen's ".part": the two may be downloading at the same moment.
                val part = File(cacheDir, "$NAME.get")
                res.body!!.byteStream().use { input -> part.outputStream().use { input.copyTo(it, 1 shl 16) } }
                if (!part.renameTo(file)) { part.copyTo(file, overwrite = true); part.delete() }
                source.writeText(url.hashCode().toString())
            }
        } catch (e: Exception) {
            // Nothing is said and nothing is logged: the message of a network error can carry the address.
            failedAt = System.currentTimeMillis()
        }
    }

    private companion object {
        /** The names start with "football-" so that the football screen's own clean-up takes them along. */
        const val NAME = "football-guide.xml"
        const val MAX_AGE = 6 * 3600_000L
        const val RETRY = 2 * 60_000L
    }
}

// ---------------------------------------------------------------- reading the file fast

private const val LT: Byte = '<'.code.toByte()
private const val GT: Byte = '>'.code.toByte()
private const val SLASH: Byte = '/'.code.toByte()
private const val EQUALS: Byte = '='.code.toByte()
private const val QUOTE: Byte = '"'.code.toByte()
private const val APOSTROPHE: Byte = '\''.code.toByte()
private const val LETTER_P: Byte = 'p'.code.toByte()
private const val DIGIT_0: Byte = '0'.code.toByte()
private const val DIGIT_9: Byte = '9'.code.toByte()
private const val PLUS: Byte = '+'.code.toByte()
private const val MINUS: Byte = '-'.code.toByte()
private const val NO_QUOTE: Byte = 0

private val PROGRAMME = "programme".toByteArray()
private val START = "start".toByteArray()
private val STOP = "stop".toByteArray()
private val CHANNEL = "channel".toByteArray()
private val TITLE = "title".toByteArray()
private val DESC = "desc".toByteArray()
private val CDATA = "<![CDATA[".toByteArray()

private fun isSpace(b: Byte): Boolean = b == ' '.code.toByte() || b == '\n'.code.toByte() || b == '\r'.code.toByte() || b == '\t'.code.toByte()
private fun isDigit(b: Byte): Boolean = b in DIGIT_0..DIGIT_9

/** Whether [word] is written in [b] at [at]. The caller has made sure there is room for it. */
private fun same(b: ByteArray, at: Int, word: ByteArray): Boolean {
    for (i in word.indices) if (b[at + i] != word[i]) return false
    return true
}

private fun two(b: ByteArray, at: Int): Int = (b[at] - DIGIT_0) * 10 + (b[at + 1] - DIGIT_0)

/** What [xmlTvMillis] answers where [parseXmlTvTime] would answer null. */
const val NO_TIME = Long.MIN_VALUE

/**
 * [parseXmlTvTime] for a value still lying in the file's bytes, from [from] until [to]: no text is
 * built and no calendar is asked. A guide file has this to do twice for each of a few hundred thousand
 * programmes, most of which are then thrown away for being on another day.
 */
fun xmlTvMillis(b: ByteArray, from: Int, to: Int): Long {
    var at = from
    var end = to
    while (at < end && isSpace(b[at])) at++
    while (end > at && isSpace(b[end - 1])) end--
    var digits = 0
    while (digits < 14 && at + digits < end && isDigit(b[at + digits])) digits++
    if (digits < 12) return NO_TIME
    val year = two(b, at) * 100 + two(b, at + 2)
    val month = two(b, at + 4)
    val day = two(b, at + 6)
    if (month !in 1..12 || day !in 1..31) return NO_TIME
    val seconds = if (digits >= 14) two(b, at + 12) else 0
    // Days since 1970 from a date, without a calendar (the proleptic Gregorian count, by 400-year eras).
    val y = if (month <= 2) year - 1 else year
    val era = y / 400
    val yearOfEra = y - era * 400
    val dayOfYear = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
    val days = era * 146097L + (yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear) - 719468L
    var millis = (((days * 24 + two(b, at + 8)) * 60 + two(b, at + 10)) * 60 + seconds) * 1000L
    // "+0100": the time is that far ahead of UTC. Without it, the time is taken as UTC.
    var zone = at + digits
    while (zone < end && isSpace(b[zone])) zone++
    if (end - zone >= 5 && (b[zone] == PLUS || b[zone] == MINUS)) {
        val hours = if (isDigit(b[zone + 1]) && isDigit(b[zone + 2])) two(b, zone + 1) else 0
        val minutes = if (isDigit(b[zone + 3]) && isDigit(b[zone + 4])) two(b, zone + 3) else 0
        val offset = (hours * 60 + minutes) * 60_000L
        millis += if (b[zone] == PLUS) -offset else offset
    }
    return millis
}

private const val FOLD_SIZE = 0x250

/**
 * What each of the first [FOLD_SIZE] characters (Latin, with its accented letters) counts as in a
 * search: its plain small letter, a digit as itself, a space for anything else.
 */
private val FOLD = CharArray(FOLD_SIZE) { code ->
    val c = code.toChar()
    when {
        c == 'ø' || c == 'Ø' || c == 'œ' || c == 'Œ' -> 'o'
        c == 'æ' || c == 'Æ' -> 'a'
        c == 'đ' || c == 'Đ' -> 'd'
        c == 'ł' || c == 'Ł' -> 'l'
        c == 'ß' -> 's'
        !c.isLetterOrDigit() -> ' '
        // "é" taken apart is "e" and its accent: the letter comes first.
        else -> Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar()
    }
}

/** The second letter of the few characters that count as two: "œ" is typed "oe". */
private fun secondLetter(c: Char): Char = when (c) {
    'œ', 'Œ', 'æ', 'Æ' -> 'e'
    'ß' -> 's'
    else -> '\u0000'
}

/** Writes the first [n] characters of [src] into [out] as [foldGuideTitle] folds them; [out] has room for twice [n]. Returns how many it wrote. */
private fun foldInto(src: CharArray, n: Int, out: CharArray): Int {
    var m = 0
    for (i in 0 until n) {
        val c = src[i]
        val f = when {
            c.code < FOLD_SIZE -> FOLD[c.code]
            c in '̀'..'ͯ' -> continue // an accent written apart from its letter
            Character.isLetterOrDigit(c) -> Character.toLowerCase(c)
            else -> ' '
        }
        if (f == ' ') {
            if (m > 0 && out[m - 1] != ' ') out[m++] = ' '
        } else {
            out[m++] = f
            val g = secondLetter(c)
            if (g != '\u0000') out[m++] = g
        }
    }
    if (m > 0 && out[m - 1] == ' ') m--
    return m
}

/**
 * A title, or what was typed to find one, as the search compares them: small letters without their
 * accents, and one space for whatever is neither a letter nor a digit. "L'Équipe du soir" is
 * "l equipe du soir", so "equipe" finds it, and so does "l equipe" from a keyboard with no apostrophe.
 */
fun foldGuideTitle(text: String): String {
    val src = text.toCharArray()
    val out = CharArray(src.size * 2)
    return String(out, 0, foldInto(src, src.size, out))
}

/**
 * One `<programme>` of a guide file, as [scanProgrammes] hands it over. It reads straight from the
 * scan's buffer, so it only holds while it is being handed over: take what is needed and let it go.
 */
class GuideBlock internal constructor() {
    var channel = ""
        internal set
    var start = 0L
        internal set
    var end = 0L
        internal set

    /** The file is in a one-byte encoding (ISO-8859-1) rather than UTF-8. */
    internal var latin = false

    // What lies between <programme …> and </programme>.
    internal var buf = ByteArray(0)
    internal var from = 0
    internal var to = 0

    private var chars = CharArray(256)
    private var folded = CharArray(512)

    // The element [element] found last: where its text lies, and whether it is to be taken as written (CDATA).
    private var textAt = 0
    private var textEnd = 0
    private var literal = false

    fun title(): String? = text(TITLE)
    fun desc(): String? = text(DESC)

    /**
     * Whether the title, folded as [foldGuideTitle] folds, has [needle] in it ([needle] is folded already).
     * Nothing is allocated: a search asks this of every programme of two days.
     */
    fun titleHas(needle: String): Boolean {
        val n = read(TITLE)
        if (n <= 0 || needle.isEmpty()) return false
        if (folded.size < 2 * n) folded = CharArray(2 * n + 64)
        val m = foldInto(chars, n, folded)
        val k = needle.length
        val first = needle[0]
        var i = 0
        while (i <= m - k) {
            if (folded[i] == first) {
                var j = 1
                while (j < k && folded[i + j] == needle[j]) j++
                if (j == k) return true
            }
            i++
        }
        return false
    }

    private fun text(name: ByteArray): String? {
        val n = read(name)
        var a = 0
        var b = n
        while (a < b && chars[a].isWhitespace()) a++
        while (b > a && chars[b - 1].isWhitespace()) b--
        return if (b > a) String(chars, a, b - a) else null
    }

    /** Puts the text of the first [name] element into [chars], entities resolved, and returns its length (0: none). */
    private fun read(name: ByteArray): Int {
        if (!element(name)) return 0
        val n = decode(textAt, textEnd)
        return if (literal) n else unescape(n)
    }

    private fun element(name: ByteArray): Boolean {
        val b = buf
        val n = name.size
        var i = from
        val last = to - n - 2
        while (i <= last) {
            val after = b[i + n + 1]
            if (b[i] == LT && same(b, i + 1, name) && (after == GT || after == SLASH || isSpace(after))) {
                var j = i + n + 1
                while (j < to && b[j] != GT) j++
                if (j >= to || b[j - 1] == SLASH) return false // <title/>: there, and empty
                var a = j + 1
                while (a < to && isSpace(b[a])) a++
                literal = to - a >= CDATA.size && same(b, a, CDATA)
                var e: Int
                if (literal) {
                    a += CDATA.size
                    e = a
                    while (e < to - 2 && !(b[e] == ']'.code.toByte() && b[e + 1] == ']'.code.toByte() && b[e + 2] == GT)) e++
                    if (e >= to - 2) return false
                } else {
                    e = a
                    while (e < to - 1 && !(b[e] == LT && b[e + 1] == SLASH)) e++
                    if (e >= to - 1) return false
                }
                textAt = a
                textEnd = e
                return e > a
            }
            i++
        }
        return false
    }

    /** The bytes from [a] until [b] as characters in [chars]. Bytes that are not UTF-8 become the usual "�" rather than an error. */
    private fun decode(a: Int, b: Int): Int {
        if (chars.size < b - a) chars = CharArray(b - a + 64)
        val src = buf
        val out = chars
        var n = 0
        var i = a
        if (latin) {
            while (i < b) out[n++] = (src[i++].toInt() and 0xFF).toChar()
            return n
        }
        while (i < b) {
            val c = src[i].toInt() and 0xFF
            when {
                c < 0x80 -> { out[n++] = c.toChar(); i++ }
                c in 0xC2..0xDF && i + 1 < b -> {
                    out[n++] = (((c and 0x1F) shl 6) or (src[i + 1].toInt() and 0x3F)).toChar()
                    i += 2
                }
                c in 0xE0..0xEF && i + 2 < b -> {
                    out[n++] = (((c and 0x0F) shl 12) or ((src[i + 1].toInt() and 0x3F) shl 6) or (src[i + 2].toInt() and 0x3F)).toChar()
                    i += 3
                }
                c in 0xF0..0xF4 && i + 3 < b -> {
                    val point = (((c and 0x07) shl 18) or ((src[i + 1].toInt() and 0x3F) shl 12) or ((src[i + 2].toInt() and 0x3F) shl 6) or (src[i + 3].toInt() and 0x3F)) - 0x10000
                    out[n++] = (0xD800 + ((point shr 10) and 0x3FF)).toChar()
                    out[n++] = (0xDC00 + (point and 0x3FF)).toChar()
                    i += 4
                }
                else -> { out[n++] = '�'; i++ }
            }
        }
        return n
    }

    /** Resolves `&amp;`, `&#233;` and the like in the first [n] of [chars], in place (the text only gets shorter). */
    private fun unescape(n: Int): Int {
        val c = chars
        var i = 0
        while (i < n && c[i] != '&') i++
        if (i == n) return n
        var w = i
        while (i < n) {
            if (c[i] == '&') {
                var semi = i + 1
                val limit = minOf(n, i + 10)
                while (semi < limit && c[semi] != ';') semi++
                val point = if (semi < limit) entity(i + 1, semi) else -1
                if (point >= 0) {
                    if (point < 0x10000) c[w++] = point.toChar()
                    else { c[w++] = (0xD800 + ((point - 0x10000) shr 10)).toChar(); c[w++] = (0xDC00 + ((point - 0x10000) and 0x3FF)).toChar() }
                    i = semi + 1
                    continue
                }
            }
            c[w++] = c[i++]
        }
        return w
    }

    /** The character an entity's name stands for ([chars] from [a] until [b], without "&" and ";"), -1 when it is not one. */
    private fun entity(a: Int, b: Int): Int {
        val c = chars
        if (b - a >= 2 && c[a] == '#') {
            val hex = c[a + 1] == 'x' || c[a + 1] == 'X'
            var point = 0
            for (i in (if (hex) a + 2 else a + 1) until b) {
                val d = Character.digit(c[i], if (hex) 16 else 10)
                if (d < 0) return -1
                point = point * (if (hex) 16 else 10) + d
                if (point > 0x10FFFF) return -1
            }
            return if (point == 0 || (hex && b - a == 2)) -1 else point
        }
        return when (String(c, a, b - a)) {
            "amp" -> '&'.code
            "lt" -> '<'.code
            "gt" -> '>'.code
            "quot" -> '"'.code
            "apos" -> '\''.code
            else -> -1
        }
    }
}

/**
 * Goes through a guide file (XMLTV, already un-gzipped: see [maybeGunzip]) and hands over the programmes
 * that overlap [from]..[to] on a channel [wanted] says yes to.
 *
 * It is not an XML parser. A pull parser builds every tag, attribute and description of a file of tens
 * of MB to find the few programmes asked for, which takes a slow TV many seconds; this looks for
 * `<programme` in the bytes, reads `start`, `stop` and `channel` where they lie, and has thrown most
 * programmes away (wrong day, then wrong channel) before a single text is built. Only a programme handed
 * over has its title looked at, by whoever receives it. What it relies on: tags and attribute names in
 * plain ASCII (true of UTF-8 and of the one-byte encodings guides come in) and no `<programme` inside a
 * comment or a description.
 *
 * [alive] is asked every 128 KB; when it says no, the scan ends with a [CancellationException].
 */
fun scanProgrammes(
    input: InputStream,
    from: Long,
    to: Long,
    wanted: (channelId: String) -> Boolean,
    alive: () -> Boolean = { true },
    onProgramme: (GuideBlock) -> Unit,
) = GuideScan(input, alive).run(from, to, wanted, onProgramme)

private class GuideScan(private val input: InputStream, private val alive: () -> Boolean) {
    private var buf = ByteArray(1 shl 17)
    private var len = 0
    private var ended = false

    /** Set when something far too long to be a programme had to be dropped to go on. */
    private var lost = false

    // Where the values of the attributes of the tag read last lie (-1: not there).
    private var startAt = -1
    private var startEnd = 0
    private var stopAt = -1
    private var stopEnd = 0
    private var channelAt = -1
    private var channelEnd = 0

    // The channel of the programme before: a file lists a channel's programmes together, so the next one is mostly the same.
    private var lastId = ByteArray(0)
    private var lastChannel = ""
    private var lastWanted = false

    /** The file is in a one-byte encoding (see [oneByteEncoding]). */
    private var oneByte = false

    /**
     * Reads more of the file behind what the buffer holds from [keep] on, which moves to the front.
     * False at the end of the file.
     */
    private fun fill(keep: Int): Boolean {
        if (ended) return false
        if (!alive()) throw CancellationException("The guide scan was stopped")
        var held = len - keep
        if (keep > 0) System.arraycopy(buf, keep, buf, 0, held)
        else if (held == buf.size) {
            if (buf.size < MAX_ELEMENT) buf = buf.copyOf(buf.size * 2)
            else { held = 0; lost = true }
        }
        len = held
        var got = 0
        var tries = 0
        while (got == 0 && tries++ < 8) got = input.read(buf, len, buf.size - len)
        if (got <= 0) { ended = true; return false }
        len += got
        return true
    }

    fun run(from: Long, to: Long, wanted: (String) -> Boolean, onProgramme: (GuideBlock) -> Unit) {
        val block = GuideBlock()
        if (!fill(0)) return
        block.latin = oneByteEncoding()
        var pos = 0
        while (true) {
            lost = false
            // The next "<programme" that is a tag of that name ("</programme>" has its slash in the way).
            var at = -1
            var i = pos
            while (at < 0) {
                val b = buf
                val last = len - 11
                while (i <= last) {
                    if (b[i] == LT && b[i + 1] == LETTER_P && same(b, i + 1, PROGRAMME)) {
                        val after = b[i + 10]
                        if (isSpace(after) || after == GT || after == SLASH) { at = i; break }
                    }
                    i++
                }
                if (at < 0) {
                    if (!fill(i)) return
                    i = 0
                }
            }
            // The end of the tag: the first '>' that isn't inside a value.
            var gt = -1
            var j = at + 10
            var quote = NO_QUOTE
            while (gt < 0) {
                val b = buf
                while (j < len) {
                    val c = b[j]
                    if (quote != NO_QUOTE) { if (c == quote) quote = NO_QUOTE }
                    else if (c == QUOTE || c == APOSTROPHE) quote = c
                    else if (c == GT) { gt = j; break }
                    j++
                }
                if (gt < 0) {
                    if (!fill(at)) return
                    if (lost) break
                    j -= at
                    at = 0
                }
            }
            if (lost) { pos = 0; continue }
            pos = gt + 1
            // The cheap tests first: when it is on, which costs no allocation, then its channel.
            attributes(at + 10, gt)
            if (startAt < 0 || stopAt < 0 || channelAt < 0) continue
            val start = xmlTvMillis(buf, startAt, startEnd)
            val stop = xmlTvMillis(buf, stopAt, stopEnd)
            if (start == NO_TIME || stop == NO_TIME || stop <= from || start >= to || stop <= start) continue
            if (!channelWanted(wanted)) continue
            // What is inside: up to "</programme".
            var end = if (buf[gt - 1] == SLASH) gt + 1 else -1
            var k = gt + 1
            while (end < 0) {
                val b = buf
                val last = len - 11
                while (k <= last) {
                    if (b[k] == LT && b[k + 1] == SLASH && same(b, k + 2, PROGRAMME)) { end = k; break }
                    k++
                }
                if (end < 0) {
                    // The file stops inside a programme (a download cut short): what came before it is good.
                    if (!fill(at)) return
                    if (lost) break
                    k -= at
                    gt -= at
                    at = 0
                }
            }
            if (lost) { pos = 0; continue }
            block.buf = buf
            block.from = gt + 1
            block.to = end
            block.start = start
            block.end = stop
            block.channel = lastChannel
            onProgramme(block)
            pos = end
        }
    }

    /** Notes where the values of start, stop and channel lie in the tag whose attributes run from [from] until [to]. */
    private fun attributes(from: Int, to: Int) {
        startAt = -1; stopAt = -1; channelAt = -1
        val b = buf
        var i = from
        while (i < to) {
            while (i < to && (isSpace(b[i]) || b[i] == SLASH)) i++
            val name = i
            while (i < to && b[i] != EQUALS && !isSpace(b[i])) i++
            val nameEnd = i
            while (i < to && isSpace(b[i])) i++
            if (i >= to || b[i] != EQUALS) continue
            i++
            while (i < to && isSpace(b[i])) i++
            if (i >= to) break
            val q = b[i]
            if (q != QUOTE && q != APOSTROPHE) continue
            val value = ++i
            while (i < to && b[i] != q) i++
            when (nameEnd - name) {
                5 -> if (same(b, name, START)) { startAt = value; startEnd = i }
                4 -> if (same(b, name, STOP)) { stopAt = value; stopEnd = i }
                7 -> if (same(b, name, CHANNEL)) { channelAt = value; channelEnd = i }
            }
            i++
        }
    }

    /** Whether the channel of the tag read last is wanted; its name is then in [lastChannel]. */
    private fun channelWanted(wanted: (String) -> Boolean): Boolean {
        val b = buf
        val n = channelEnd - channelAt
        var known = n == lastId.size
        if (known) for (i in 0 until n) if (b[channelAt + i] != lastId[i]) { known = false; break }
        if (!known) {
            lastId = b.copyOfRange(channelAt, channelEnd)
            val raw = String(lastId, if (oneByte) Charsets.ISO_8859_1 else Charsets.UTF_8)
            lastChannel = if ('&' in raw) raw.replace("&amp;", "&").replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">") else raw
            lastWanted = wanted(lastChannel)
        }
        return lastWanted
    }

    /** Whether the file's first line names a one-byte encoding; anything else is read as UTF-8. */
    private fun oneByteEncoding(): Boolean {
        val head = String(buf, 0, minOf(len, 200), Charsets.ISO_8859_1).substringBefore("?>").lowercase()
        val named = head.substringAfter("encoding", "").trimStart(' ', '=').trim('"', '\'', ' ')
        oneByte = named.startsWith("iso-8859") || named.startsWith("windows-125") || named.startsWith("latin")
        return oneByte
    }

    private companion object {
        /** No programme is anywhere near this long; a tag that never closes is dropped at this size. */
        const val MAX_ELEMENT = 1 shl 21
    }
}

/**
 * The programmes of the channels [ids] that overlap [from]..[to], by channel id and sorted by start,
 * each with its description: what the guide grid needs to fill a channel in.
 */
fun readProgrammes(input: InputStream, ids: Set<String>, from: Long, to: Long, alive: () -> Boolean = { true }): Map<String, List<Prog>> {
    val out = HashMap<String, ArrayList<Prog>>()
    scanProgrammes(input, from, to, { it in ids }, alive) { b ->
        out.getOrPut(b.channel) { ArrayList() } += Prog(b.start, b.end, b.title() ?: tr("No title"), b.desc())
    }
    out.values.forEach { list -> list.sortBy { it.start } }
    return out
}

/** A programme found by its title: [channel] shows it from [start] until [end]. */
data class FoundProgramme(val channel: Channel, val start: Long, val end: Long, val title: String)

/**
 * The programmes whose title has [needle] in it (see [foldGuideTitle]), on air at [now] or starting before
 * [until], on the channels of [byGuideId] (the guide's channel id to the channel it is shown as).
 * Those on air come first, then the soonest, [limit] in all. A programme shown again later on the same
 * channel is one answer, its next showing, and so is one found under several qualities of a channel
 * ("TF1 HD", "TF1 4K"): eight lines are too few to spend on repeats.
 */
fun findProgrammes(
    input: InputStream,
    byGuideId: Map<String, Channel>,
    needle: String,
    now: Long,
    until: Long,
    limit: Int,
    alive: () -> Boolean = { true },
): List<FoundProgramme> {
    val wanted = foldGuideTitle(needle)
    if (wanted.isEmpty()) return emptyList()
    val best = HashMap<String, FoundProgramme>()
    scanProgrammes(input, now, until, { it in byGuideId }, alive) { b ->
        if (!b.titleHas(wanted)) return@scanProgrammes
        val title = b.title() ?: return@scanProgrammes
        val channel = byGuideId.getValue(b.channel)
        val key = guideName(channel.name).ifEmpty { channel.key } + "\n" + foldGuideTitle(title)
        val held = best[key]
        // A few letters can match half the guide: past this many different answers only sooner showings of those are taken.
        if (held == null && best.size >= MAX_FOUND) return@scanProgrammes
        if (held == null || b.start < held.start) best[key] = FoundProgramme(channel, b.start, b.end, title)
    }
    return best.values.sortedWith(compareBy<FoundProgramme> { maxOf(it.start, now) }.thenBy { it.channel.num }.thenBy { it.title }).take(limit)
}

private const val MAX_FOUND = 4000
