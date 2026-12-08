package com.perso.tuner.data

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
) {
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG && parser.name == "programme") {
            val channel = parser.getAttributeValue(null, "channel")
            val start = parseXmlTvTime(parser.getAttributeValue(null, "start"))
            val stop = parseXmlTvTime(parser.getAttributeValue(null, "stop"))
            val keep = channel != null && channel in wanted && start != null && stop != null &&
                stop > from && start < to && stop > start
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
            if (keep) onProgramme(channel!!, start!!, stop!!, title ?: "No title", desc)
        }
        event = parser.next()
    }
}
