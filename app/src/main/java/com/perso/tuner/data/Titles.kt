package com.perso.tuner.data

import java.util.Calendar

/** A catalogue title split into the part people read and the tags providers glue onto it. */
data class Title(val name: String, val tags: List<String>, val year: String?)

internal val LANGUAGES = setOf(
    "MULTI", "FR", "VF", "VFF", "VFQ", "VFI", "VOSTFR", "VOST", "VO", "EN", "TRUEFRENCH", "FRENCH",
    "ES", "DE", "IT", "AR", "PT", "TR", "NL", "PL", "RU",
)
private val QUALITIES = setOf("4K", "UHD", "FHD", "HD", "SD", "HDR", "HDR10", "HDR10+", "DV", "IMAX", "3D", "HEVC", "H265")
private val TRAILING_BRACKET = Regex("""\s*\(([^()]+)\)\s*$""")
private val TRAILING_SQUARE = Regex("""\s*\[([^\[\]]+)]\s*$""")
private val PIPE = Regex("""\s*\|\s*""")
private val SPACES = Regex("""\s{2,}""")
private val LEADING_TAG = Regex("""^\|\s*[^|]{1,8}\s*\|\s*""")
private val LEADING_BLOCK = Regex("""^\|\s*([^|]{1,24}?)\s*\|\s*""")

/** Providers love pipes ("FR SPORTS | DAZN| MAGNUS"), which read as capital I on a TV. */
fun tidyName(raw: String): String = SPACES.replace(PIPE.replace(raw.trim().trim('|').trim(), " · "), " ")

/** "|FR| TF1 HD" → "TF1 HD": the country tag only repeats the folder the channel is in. */
fun channelName(raw: String): String = tidyName(LEADING_TAG.replace(raw.trim(), "")).ifEmpty { tidyName(raw) }
private val YEAR = Regex("""(19|20)\d{2}""")
private val EPISODE = Regex("""S\d{1,3}\s*E\d{1,4}\s*[-–:.]?\s*(.*)$""", RegexOption.IGNORE_CASE)

private fun isYear(s: String): Boolean =
    YEAR.matches(s) && s.toInt() <= Calendar.getInstance()[Calendar.YEAR] + 1

/**
 * "The Gallerist (MULTI) FHD 2026" → name "The Gallerist", tags [MULTI, FHD], year 2026.
 * Only strips from the end, and only things it recognises, so an odd title is left as it is:
 * "Blade Runner 2049 (MULTI) FHD 2017" keeps its 2049, "1917" stays "1917".
 */
fun parseTitle(raw: String): Title {
    var s = raw.trim()
    val tags = ArrayList<String>()
    var year: String? = null
    // "|IMAX UHD| Avengers: Endgame": some providers put the tags first, between pipes (which read as capital I on a TV).
    LEADING_BLOCK.find(s)?.let { m ->
        val words = m.groupValues[1].uppercase().split(' ').filter { it.isNotEmpty() }
        if (words.isNotEmpty() && words.all { it in QUALITIES || it in LANGUAGES }) { tags += words; s = s.removeRange(m.range).trimStart() }
    }
    while (true) {
        // "[DOLBY VISION]", "[4K]"… whatever is in square brackets at the end is a tag.
        val square = TRAILING_SQUARE.find(s)
        if (square != null) {
            tags.add(0, square.groupValues[1].trim().uppercase())
            s = s.removeRange(square.range).trimEnd()
            continue
        }
        val bracket = TRAILING_BRACKET.find(s)
        if (bracket != null) {
            val inner = bracket.groupValues[1].trim()
            when {
                inner.uppercase() in LANGUAGES || inner.uppercase() in QUALITIES -> tags.add(0, inner.uppercase())
                isYear(inner) && year == null -> year = inner
                else -> break
            }
            s = s.removeRange(bracket.range).trimEnd().trimEnd('-', '|').trimEnd()
            continue
        }
        if (s.endsWith(" HDR10 PLUS", ignoreCase = true)) {
            tags.add(0, "HDR10+")
            s = s.dropLast(11).trimEnd()
            continue
        }
        val last = s.substringAfterLast(' ', "")
        if (last.isEmpty()) break
        when {
            last.uppercase() in QUALITIES -> tags.add(0, last.uppercase())
            isYear(last) && year == null -> year = last
            else -> break
        }
        s = s.dropLast(last.length).trimEnd().trimEnd('-', '|').trimEnd()
    }
    return Title(s.ifEmpty { raw.trim() }, tags, year)
}

/** "Some Show (FR) FHD - S01E03 - The Ledger" → "The Ledger"; falls back to "Episode 3" ([fallback], which the caller gives in the viewer's language). */
fun episodeTitle(raw: String, number: Int, fallback: String = "Episode $number"): String {
    val m = EPISODE.find(raw) ?: return raw.trim().ifEmpty { fallback }
    return m.groupValues[1].trim().ifEmpty { fallback }
}
