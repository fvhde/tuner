package com.perso.tuner.data

import com.perso.tuner.text.Lang
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/*
 * National teams go by their country's name, and every source spells it its own way: API-Football says
 * "Turkey" and "Ivory Coast", ESPN "Türkiye" and "Ivory Coast", a French TV listing "Turquie" and
 * "Côte d'Ivoire". A country is known here by its ISO code, so that all of these are one team, and a match
 * between "Germany" and "Spain" is found in a guide that writes "Allemagne - Espagne".
 */

/**
 * Spellings the system's list of countries doesn't give: the services' own ("USA", "Congo DR", "Cape Verde
 * Islands"), the French press's ("RD Congo", "Centrafrique"), and the four nations of the United Kingdom,
 * which play apart under codes of their own.
 */
private val MORE_NAMES = mapOf(
    "ENG" to "England|Angleterre", "SCO" to "Scotland|Écosse", "WAL" to "Wales|Pays de Galles", "NIR" to "Northern Ireland|Irlande du Nord",
    "US" to "USA|United States|États-Unis", "TR" to "Turkey|Türkiye|Turquie", "CZ" to "Czech Republic|Czechia|République tchèque|Tchéquie",
    "CI" to "Ivory Coast|Côte d'Ivoire", "CD" to "Congo DR|DR Congo|RD Congo|RDC|République démocratique du Congo",
    "CG" to "Congo|Congo-Brazzaville", "CV" to "Cape Verde|Cape Verde Islands|Cabo Verde|Cap-Vert",
    "CF" to "Central African Republic|Centrafrique|République centrafricaine", "KR" to "South Korea|Korea Republic|Corée du Sud",
    "KP" to "North Korea|Korea DPR|Corée du Nord", "IE" to "Ireland|Republic of Ireland|Irlande",
    "BA" to "Bosnia & Herzegovina|Bosnia-Herzegovina|Bosnia and Herzegovina|Bosnie-Herzégovine|Bosnie",
    "MK" to "North Macedonia|FYR Macedonia|Macedonia|Macédoine du Nord", "GM" to "Gambia|The Gambia|Gambie",
    "SZ" to "Eswatini|Swaziland", "RU" to "Russia|Russie", "MD" to "Moldova|Moldavie", "XK" to "Kosovo",
    "PS" to "Palestine", "TW" to "Chinese Taipei|Taïwan", "VN" to "Vietnam|Viêt Nam", "ST" to "Sao Tome and Principe|São Tomé-et-Principe",
    "GQ" to "Equatorial Guinea|Guinée équatoriale", "GW" to "Guinea-Bissau|Guinée-Bissau", "TZ" to "Tanzania|Tanzanie",
    "SA" to "Saudi Arabia|Arabie saoudite", "AE" to "United Arab Emirates|UAE|Émirats arabes unis",
    "HK" to "Hong Kong", "MO" to "Macau|Macao", "MM" to "Myanmar|Burma|Birmanie",
)

/** Every spelling, [plain], to its country; and each country's spellings. Built once, on first use. */
private val COUNTRIES: Pair<Map<String, String>, Map<String, List<String>>> by lazy {
    val byName = HashMap<String, String>()
    val names = HashMap<String, LinkedHashSet<String>>()
    fun add(code: String, name: String) {
        val p = plain(name)
        if (p.isEmpty()) return
        // A spelling two countries share is no use for telling them apart: the first one keeps it.
        byName.putIfAbsent(p, code)
        names.getOrPut(code) { LinkedHashSet() } += p
    }
    MORE_NAMES.forEach { (code, list) -> list.split('|').forEach { add(code, it) } }
    // The United Kingdom doesn't play: its four nations do.
    for (code in Locale.getISOCountries()) if (code != "GB") {
        val place = Locale("", code)
        add(code, place.getDisplayCountry(Locale.ENGLISH))
        add(code, place.getDisplayCountry(Locale.FRENCH))
    }
    byName to names.mapValues { it.value.toList() }
}

/** Names already looked up, "" for those that are no country: the hub compares the same few names over and over. */
private val LOOKED_UP = ConcurrentHashMap<String, String>()

/** The country a national team's [name] is, by its code ("Türkiye", "Turkey" and "Turquie" all give "TR"); null for any other name. */
fun countryOf(name: String): String? =
    LOOKED_UP.getOrPut(name) { COUNTRIES.first[plain(name)].orEmpty() }.ifEmpty { null }

/** Every spelling of the country [code], [plain]: what to look for in a programme about its team. */
fun countryNames(code: String): List<String> = COUNTRIES.second[code].orEmpty()

/**
 * The names the French sports press gives a team where the system's list of countries says something else
 * ("Congo-Kinshasa", "République centrafricaine", "R.A.S. chinoise de Hong Kong") or has no name at all (the
 * four nations of the United Kingdom, Kosovo), or where older Androids name it the old way ("Swaziland").
 */
private val FRENCH_SHOWN = mapOf(
    "ENG" to "Angleterre", "SCO" to "Écosse", "WAL" to "Pays de Galles", "NIR" to "Irlande du Nord",
    "CD" to "RD Congo", "CG" to "Congo", "CF" to "Centrafrique", "CI" to "Côte d'Ivoire", "CZ" to "Tchéquie",
    "US" to "États-Unis", "KR" to "Corée du Sud", "KP" to "Corée du Nord", "CV" to "Cap-Vert",
    "BA" to "Bosnie-Herzégovine", "MK" to "Macédoine du Nord", "SZ" to "Eswatini", "XK" to "Kosovo",
    "PS" to "Palestine", "TW" to "Taïwan", "HK" to "Hong Kong", "MO" to "Macao", "MM" to "Birmanie",
)

/** Each country's French name, once looked up. */
private val IN_FRENCH = ConcurrentHashMap<String, String>()

/**
 * A team's [name] as the screens show it: a national team under its French name when the interface is in
 * French ("Ivory Coast" → "Côte d'Ivoire", "Morocco" → "Maroc"); a club, or any team in English, as the
 * service names it. Only for showing: the matching works on the services' own names.
 */
fun teamName(name: String): String {
    if (!Lang.french) return name
    val code = countryOf(name) ?: return name
    return IN_FRENCH.getOrPut(code) {
        FRENCH_SHOWN[code] ?: Locale("", code).getDisplayCountry(Locale.FRENCH).takeIf { it.isNotBlank() && it != code }.orEmpty()
    }.ifEmpty { name }
}

/** The team's name as the screens show it (see [teamName]). */
val Team.label: String get() = teamName(name)
