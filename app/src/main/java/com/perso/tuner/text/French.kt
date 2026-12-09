package com.perso.tuner.text

/**
 * English → French, for [tr]. The entries are kept in one file per part of the app (FrenchCore.kt and its
 * neighbours); a text used in two parts may be listed in both, with the same translation.
 */
val FRENCH: Map<String, String> by lazy { FRENCH_PARTS.fold(HashMap<String, String>()) { all, part -> all.apply { putAll(part) } } }

/** Every part of the dictionary. */
val FRENCH_PARTS: List<Map<String, String>> get() = listOf(FR_CORE, FR_PLAYER, FR_APP, FR_FOOTBALL, FR_SCREENS, FR_LIBRARY)
