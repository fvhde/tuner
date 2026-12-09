package com.perso.tuner.data

import com.perso.tuner.text.tr
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.GZIPInputStream

/** Guide files are usually gzipped whatever their name says; look at the first two bytes. */
fun maybeGunzip(input: InputStream): InputStream {
    val buffered = BufferedInputStream(input, 1 shl 16)
    buffered.mark(2)
    val a = buffered.read()
    val b = buffered.read()
    buffered.reset()
    return if (a == 0x1f && b == 0x8b) GZIPInputStream(buffered, 1 shl 16) else buffered
}

/** "20261204203000 +0100" → epoch millis. Without an offset the time is taken as UTC. */
fun parseXmlTvTime(value: String?): Long? {
    val s = value?.trim() ?: return null
    if (s.length < 12) return null
    val digits = s.take(14).takeWhile { it.isDigit() }
    if (digits.length < 12) return null
    fun part(from: Int, to: Int) = digits.substring(from, to).toInt()
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    cal.clear()
    cal.set(part(0, 4), part(4, 6) - 1, part(6, 8), part(8, 10), part(10, 12), if (digits.length >= 14) part(12, 14) else 0)
    var millis = cal.timeInMillis
    val zone = s.substring(digits.length).trim()
    if (zone.length >= 5 && (zone[0] == '+' || zone[0] == '-')) {
        val h = zone.substring(1, 3).toIntOrNull() ?: 0
        val m = zone.substring(3, 5).toIntOrNull() ?: 0
        val offset = (h * 60 + m) * 60_000L
        millis += if (zone[0] == '+') -offset else offset
    }
    return millis
}

/**
 * Walks an XMLTV document and reports the programmes of the wanted channels that overlap [from]..[to].
 * The parser is passed in so this stays testable off the device.
 */
fun parseXmlTv(
    parser: XmlPullParser,
    wanted: Set<String>,
    from: Long,
    to: Long,
    onProgramme: (channelId: String, start: Long, end: Long, title: String, desc: String?) -> Unit,
) = walkXmlTv(parser, from, to, null, { id -> id.takeIf { it in wanted } }, onProgramme)

private val NAME_ASIDE = Regex("""[(\[][^)\]]*[)\]]?""")
private val NAME_TAG = Regex("""^\s*\|?\s*[\p{L}\p{N}+&/ ]{1,8}?\s*[|:]\s*(?=\S)""")
private val NAME_QUALITY = Regex("""\b(4k|uhd|fhd|hd|sd|hevc|h26[45]|hdr|low|bkp|backup|raw|multi|vip|\d{2}fps)\b""")
private val NAME_MARKS = Regex("""\p{Mn}+""")
private val ID_COUNTRY = Regex("""\.+[a-z]{2,3}$""", RegexOption.IGNORE_CASE)

/**
 * A channel's name boiled down to what identifies the channel, to compare names across sources:
 * "FR: TF1 4K HDR (Resolution…", "VIP: TF1 ᴿᴬᵂ", "TF1 FHD" and a guide's "TF1" all give "tf1"; "Paris Première HD" and
 * "PARIS PREMIERE" both give "parispremiere". The "+" stays: Canal+ Sport is not Canal Sport.
 */
fun guideName(name: String): String {
    // NFKD reads the small raised letters some providers use as plain ones: "ᴿᴬᵂ" is "raw", "ᴴᴰ" is "hd".
    var s = java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFKD).replace(NAME_MARKS, "").lowercase()
    s = NAME_ASIDE.replace(s, " ")
    s = NAME_TAG.replace(s, "")
    s = NAME_QUALITY.replace(s, " ")
    return s.filter { it in 'a'..'z' || it in '0'..'9' || it == '+' }
}

/** A guide's own channel id as a name: "France2.fr" and "France.2..fr" give "france2". */
fun guideNameOfId(id: String): String = guideName(id.trim().replace(ID_COUNTRY, ""))

/**
 * The channels an XMLTV document says it has, as [guideName]s. They are listed before the programmes, so
 * this stops at the first programme; a file that lists none gives an empty set.
 */
fun xmlTvChannelNames(parser: XmlPullParser): Set<String> {
    val names = HashSet<String>()
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG) {
            if (parser.name == "programme") break
            if (parser.name == "channel") readChannel(parser) { id, shown -> shown.mapTo(names, ::guideName); names += guideNameOfId(id) }
        }
        event = parser.next()
    }
    names.remove("")
    return names
}

/**
 * The same walk for a guide that knows nothing of the playlist: its channels are matched to [wanted]
 * (channel names as [guideName] gives them) by the names it shows for them, else by their id.
 * [onProgramme] is handed the wanted name the programme belongs to.
 */
fun parseXmlTvByName(
    parser: XmlPullParser,
    wanted: Set<String>,
    from: Long,
    to: Long,
    onProgramme: (name: String, start: Long, end: Long, title: String, desc: String?) -> Unit,
) {
    val names = HashMap<String, String?>()
    walkXmlTv(
        parser, from, to,
        onChannel = { id, shown -> names[id] = (shown.asSequence().map(::guideName) + guideNameOfId(id)).firstOrNull { it in wanted } },
        resolve = { id -> if (id in names) names[id] else guideNameOfId(id).takeIf { it in wanted }.also { names[id] = it } },
        onProgramme = onProgramme,
    )
}

/** Reads a `<channel>` element the parser stands on: its id and the names it is shown under. */
private fun readChannel(parser: XmlPullParser, onChannel: (id: String, names: List<String>) -> Unit) {
    val id = parser.getAttributeValue(null, "id")
    val shown = ArrayList<String>(2)
    var depth = 1
    while (depth > 0) {
        when (parser.next()) {
            XmlPullParser.START_TAG -> {
                depth++
                if (depth == 2 && parser.name == "display-name") {
                    parser.nextText()?.trim()?.takeIf { it.isNotEmpty() }?.let { shown += it }
                    depth-- // nextText() consumed the end tag
                }
            }
            XmlPullParser.END_TAG -> depth--
            XmlPullParser.END_DOCUMENT -> return
        }
    }
    if (id != null) onChannel(id, shown)
}

/**
 * The walk itself. [resolve] says under which key a channel id is wanted (null: not wanted), and
 * [onChannel], when given, is told of each channel the document declares.
 */
private fun walkXmlTv(
    parser: XmlPullParser,
    from: Long,
    to: Long,
    onChannel: ((id: String, names: List<String>) -> Unit)?,
    resolve: (channelId: String) -> String?,
    onProgramme: (key: String, start: Long, end: Long, title: String, desc: String?) -> Unit,
) {
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG && parser.name == "channel" && onChannel != null) {
            readChannel(parser, onChannel)
        } else if (event == XmlPullParser.START_TAG && parser.name == "programme") {
            val channel = parser.getAttributeValue(null, "channel")
            val start = parseXmlTvTime(parser.getAttributeValue(null, "start"))
            val stop = parseXmlTvTime(parser.getAttributeValue(null, "stop"))
            val inTime = channel != null && start != null && stop != null && stop > from && start < to && stop > start
            val key = if (inTime) resolve(channel!!) else null
            val keep = key != null
            var title: String? = null
            var desc: String? = null
            // Read (or skip) until the matching </programme>.
            var depth = 1
            while (depth > 0) {
                event = parser.next()
                when (event) {
                    XmlPullParser.START_TAG -> {
                        depth++
                        if (keep && depth == 2 && (parser.name == "title" || parser.name == "desc")) {
                            val isTitle = parser.name == "title"
                            val text = parser.nextText()?.trim()?.takeIf { it.isNotEmpty() }
                            depth-- // nextText() consumed the end tag
                            if (isTitle) { if (title == null) title = text } else if (desc == null) desc = text
                        }
                    }
                    XmlPullParser.END_TAG -> depth--
                    XmlPullParser.END_DOCUMENT -> return
                }
            }
            if (keep) onProgramme(key!!, start!!, stop!!, title ?: tr("No title"), desc)
        }
        event = parser.next()
    }
}
