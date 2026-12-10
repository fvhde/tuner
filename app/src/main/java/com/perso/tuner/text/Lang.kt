package com.perso.tuner.text

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * The language of the interface. The code is written in English and every text the viewer reads goes
 * through [tr], which gives it back in French when French is the language chosen (see French.kt for the
 * dictionary, keyed by the English text). A text without a French entry is shown in English.
 */
object Lang {
    /** "" follows the device's language, "en" and "fr" hold the interface to one. Kept in Settings › Appearance. */
    var choice by mutableStateOf("")

    val french: Boolean get() = if (choice.isEmpty()) Locale.getDefault().language == "fr" else choice == "fr"

    /** For dates and day names. */
    val locale: Locale get() = if (french) Locale.FRENCH else Locale.ENGLISH
}

/** [en] in the language of the interface. */
fun tr(en: String): String = if (Lang.french) FRENCH[en] ?: en else en

/**
 * [en] in the language of the interface, with [args] put in place of its %s and %d (a literal percent
 * sign is written %%). The French text may take them in another order with %1$s, %2$s.
 */
fun tr(en: String, vararg args: Any?): String = tr(en).format(Lang.locale, *args)

/**
 * The same English word can need two French ones ("Off" for a setting, for subtitles): [context] tells
 * them apart. Its dictionary key is "context|English"; with no such entry the plain entry is used.
 */
fun trc(context: String, en: String, vararg args: Any?): String {
    val text = if (Lang.french) FRENCH["$context|$en"] ?: FRENCH[en] ?: en else en
    return if (args.isEmpty()) text else text.format(Lang.locale, *args)
}

/** "1st", "2nd", "3rd", "4th"; in French "1re" (a place in a table is feminine) then "2e", "3e". */
fun ordinal(n: Int): String = when {
    Lang.french -> if (n == 1) "1re" else "${n}e"
    n % 100 in 11..13 -> "${n}th"
    n % 10 == 1 -> "${n}st"
    n % 10 == 2 -> "${n}nd"
    n % 10 == 3 -> "${n}rd"
    else -> "${n}th"
}

/**
 * "1 channel", "3 channels": [one] or [many] by [n], translated, with [n] in place of its %d. French
 * counts zero as singular ("0 chaîne"), English as plural.
 */
fun plural(n: Int, one: String, many: String): String = tr(if (n == 1 || (n == 0 && Lang.french)) one else many).format(Lang.locale, n)
