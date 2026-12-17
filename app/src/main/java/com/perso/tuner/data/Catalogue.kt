package com.perso.tuner.data

import java.text.Normalizer

/*
 * Sorting, filtering and grouping the films and series. A catalogue is 10k+ titles on a slow TV, so
 * nothing here is worked out while browsing: what a listing needs beside the provider's own columns
 * (a title to sort by, the language version, a key shared by the copies of one film) is computed once,
 * when a title is stored, and the listings are then plain SQL.
 */

/** What is stored beside a title: see [catalogueKeys]. */
data class CatalogueKeys(val sortTitle: String, val lang: String, val groupKey: String?)

private val MARKS = Regex("\\p{Mn}+")

/** "Orgueil et Préjugés" → "orgueil et prejuges", "Spider-Man: No Way Home" → "spider man no way home". */
fun foldTitle(s: String): String {
    val plain = MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "")
    val out = StringBuilder(plain.length)
    for (c in plain) {
        if (c.isLetterOrDigit()) out.append(c.lowercaseChar()) else if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
    }
    return out.trimEnd().toString()
}

/** The same language version is written several ways: these are read as the first of their line. */
private val SAME_LANGUAGE = mapOf(
    "VFF" to "VF", "VFI" to "VF", "FR" to "VF", "FRENCH" to "VF", "TRUEFRENCH" to "VF",
    "VOST" to "VOSTFR",
)

/** The order the language versions are offered in; the ones not listed follow, alphabetically. */
private val LANGUAGE_ORDER = listOf("VF", "VFQ", "VOSTFR", "VO", "MULTI")

/** The language version among a title's [tags] ("VF", "VOSTFR", "MULTI"…), or "" when it names none. */
fun languageOf(tags: List<String>): String = tags.firstOrNull { it in LANGUAGES }?.let { SAME_LANGUAGE[it] ?: it }.orEmpty()

/** The language versions found in a folder, in the order they are offered. */
fun orderLanguages(found: Collection<String>): List<String> =
    found.filter { it.isNotEmpty() }.distinct().sortedWith(compareBy({ LANGUAGE_ORDER.indexOf(it).let { i -> if (i < 0) LANGUAGE_ORDER.size else i } }, { it }))

/**
 * What is stored beside the provider's [name] for a title (see [Movie.sortTitle] and its neighbours):
 * the title to sort by, the language version, and the key that the copies of one film share.
 *
 * Two entries are copies of one film when they have the same title and the same [year]. Without a
 * year there is no key: a remake and its original would otherwise become one poster.
 */
fun catalogueKeys(name: String, year: String?): CatalogueKeys {
    val t = parseTitle(name)
    val folded = foldTitle(t.name)
    val y = year ?: t.year
    return CatalogueKeys(
        // Never empty, which is how a title that still waits for its keys is told from one that has them.
        sortTitle = folded.ifEmpty { name.trim().lowercase() }.ifEmpty { "#" },
        lang = languageOf(t.tags),
        groupKey = if (folded.isNotEmpty() && y != null) "$folded|$y" else null,
    )
}

// ------------------------------------------------------------------ listings

/** The orders a provider folder can be shown in. [code] is what the settings remember. */
enum class CatalogueSort(val code: String) {
    Provider("provider"), Added("added"), Rating("rating"), Year("year"), Title("title");

    companion object {
        fun of(code: String?): CatalogueSort = entries.firstOrNull { it.code == code } ?: Provider
    }
}

/** A query written here rather than in the DAO, because its ORDER BY or its filter is chosen by the viewer. */
class Sql(val text: String, val args: List<Any>)

/** The copies of one film are one line of a listing; a film without a key stands alone. */
const val FILM = "COALESCE(groupKey, '#' || id)"

/**
 * A provider folder of films (copies of one film as a single entry) or of series, in the order asked
 * for, keeping only the language version [lang] when one is given.
 *
 * A film's line is drawn from one of its copies: SQLite takes the other columns from the row that
 * holds the MIN() or MAX() when a query has exactly one of them, so each order names the copy it
 * wants that way (the first in the provider's order, the latest added, the best rated).
 */
fun listingSql(movies: Boolean, category: String, sort: CatalogueSort, lang: String = ""): Sql {
    val where = "categoryKey = ?" + if (lang.isNotEmpty()) " AND lang = ?" else ""
    val args = listOfNotNull(category, lang.ifEmpty { null })
    if (!movies) {
        val order = when (sort) {
            CatalogueSort.Provider -> "sort"
            CatalogueSort.Added -> "added DESC, sort"
            CatalogueSort.Rating -> "rating DESC, sortTitle, name"
            CatalogueSort.Year -> "year DESC, sortTitle, name"
            CatalogueSort.Title -> "sortTitle, name"
        }
        return Sql("SELECT $SERIES_POSTER FROM series WHERE $where ORDER BY $order", args)
    }
    val (pick, order) = when (sort) {
        CatalogueSort.Provider -> "MIN(sort)" to "k"
        CatalogueSort.Added -> "MAX(added)" to "k DESC, sort"
        CatalogueSort.Rating -> "MAX(rating)" to "k DESC, sortTitle, name"
        CatalogueSort.Year -> "MIN(sort)" to "year DESC, sortTitle, name"
        CatalogueSort.Title -> "MIN(sort)" to "sortTitle, name"
    }
    return Sql("SELECT id, name, poster, rating, year, COUNT(*) AS copies, groupKey, $pick AS k FROM movie WHERE $where GROUP BY $FILM ORDER BY $order", args)
}

/**
 * The films added last, one entry per film. Only the latest [limit] × 3 entries are looked at, so
 * that the cost stays the same whatever the size of the catalogue (the index on `added` finds them).
 */
fun recentMoviesSql(limit: Int): Sql = Sql(
    "SELECT id, name, poster, rating, year, COUNT(*) AS copies, groupKey, MAX(added) AS k " +
        "FROM (SELECT * FROM movie WHERE $IN_SHOWN_FOLDER ORDER BY added DESC, sort LIMIT ?) GROUP BY $FILM ORDER BY k DESC, sort LIMIT ?",
    listOf(limit * 3, limit),
)

/**
 * The films that follow (or, with [after] false, open) a folder in the provider's order, from the
 * place [sort], leaving out the film [film] itself (its [FILM] value): a film page's "More like this".
 */
fun neighbourMoviesSql(category: String, film: String, sort: Int, after: Boolean, limit: Int): Sql = Sql(
    "SELECT id, name, poster, rating, year, COUNT(*) AS copies, groupKey, MIN(sort) AS k FROM movie " +
        "WHERE categoryKey = ? AND sort ${if (after) ">" else "<"} ? AND $FILM != ? GROUP BY $FILM ORDER BY k LIMIT ?",
    listOf(category, sort, film, limit),
)

// ------------------------------------------------------------------ the versions of one film

/** One copy of a film: its [tags] as [parseTitle] reads them, its language version, the name of its folder and its place in the provider's order. */
data class FilmCopy(val id: Int, val tags: List<String>, val lang: String, val folder: String, val sort: Int)

private val NOT_WORD = Regex("[^A-Z0-9+]+")
private val HDR = setOf("HDR", "HDR10", "HDR10+", "DV", "DOLBY VISION")

/**
 * Which copy of a film to play when nobody chose: Full HD first, then 4K (heavier, and not every
 * TV shows its colours right), HD, a copy that doesn't say, SD, and 3D last. The same taste as
 * [quality] has for the versions of a channel, except that a 4K film is still preferred to an HD one.
 * A copy whose title says nothing is judged by the name of its [folder] ("FILMS 4K").
 */
fun versionRank(tags: List<String>, folder: String = ""): Int {
    fun rank(words: Collection<String>): Int? = when {
        "3D" in words -> 9
        "FHD" in words || "1080P" in words -> 0
        "4K" in words || "UHD" in words || "2160P" in words -> 1
        "HD" in words || "720P" in words -> 2
        "SD" in words -> 4
        // HDR and Dolby Vision only exist in 4K.
        words.any { it in HDR } -> 1
        else -> null
    }
    return rank(tags) ?: rank(NOT_WORD.split(folder.uppercase())) ?: 3
}

/** The copies in the order they are offered: by [versionRank], then the one with every language, then the provider's order. */
fun orderCopies(copies: List<FilmCopy>): List<FilmCopy> =
    copies.sortedWith(compareBy({ versionRank(it.tags, it.folder) }, { if (it.lang == "MULTI") 0 else 1 }, { it.sort }, { it.id }))

/**
 * The copy a film's page opens on, as an index into [ordered] (see [orderCopies]): the one being
 * watched ([resumed]), else the very copy that was asked for ([exact]: a search result names one),
 * else the best of the language version the listing was held to ([lang]), else the first.
 */
fun pickCopy(ordered: List<FilmCopy>, resumed: Int? = null, exact: Int? = null, lang: String = ""): Int {
    fun at(id: Int?) = if (id == null) -1 else ordered.indexOfFirst { it.id == id }
    at(resumed).let { if (it >= 0) return it }
    at(exact).let { if (it >= 0) return it }
    if (lang.isNotEmpty()) ordered.indexOfFirst { it.lang == lang }.let { if (it >= 0) return it }
    return 0
}

/**
 * What each copy is called on the film's page: its quality and language ("4K · MULTI"). Copies the
 * tags don't tell apart are told apart by their folder, and failing that by a number.
 */
fun versionLabels(copies: List<FilmCopy>): List<String> {
    fun join(vararg parts: String) = parts.filter { it.isNotEmpty() }.joinToString(" · ")
    val byTags = copies.map { c -> join(*(c.tags.filter { it !in LANGUAGES } + c.tags.filter { it in LANGUAGES }).toTypedArray()) }
    val named = copies.mapIndexed { i, c ->
        val twins = copies.indices.filter { byTags[it] == byTags[i] }
        if (byTags[i].isEmpty() || twins.map { copies[it].folder }.distinct().size > 1) join(byTags[i], c.folder) else byTags[i]
    }
    return named.mapIndexed { i, label ->
        val twins = named.indices.filter { named[it] == label }
        val n = (twins.indexOf(i) + 1).toString()
        if (twins.size == 1 && label.isNotEmpty()) label else if (label.isEmpty()) n else "$label ($n)"
    }
}
