package com.perso.tuner.data

import com.perso.tuner.text.tr
import java.io.BufferedReader

data class M3uEntry(
    val name: String,
    val url: String,
    val tvgId: String?,
    val logo: String?,
    val group: String?,
    val number: Int?,
)

private val ATTR = Regex("""([\w-]+)="([^"]*)"""")
private val VOD_EXT = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "m4v", "mpg", "mpeg")

/** Xtream-style playlists list every movie and episode too; those are not live channels. */
fun isVodUrl(url: String): Boolean {
    val path = url.substringBefore('?').substringBefore('#')
    if ("/movie/" in path || "/series/" in path) return true
    return path.substringAfterLast('/').substringAfterLast('.', "").lowercase() in VOD_EXT
}

/**
 * Reads an M3U line by line (a 10k-channel playlist is several MB) and calls [onEntry] for each stream.
 * Returns the guide (XMLTV) address announced in the `#EXTM3U` header, if any.
 */
fun parseM3u(reader: BufferedReader, onEntry: (M3uEntry) -> Unit): String? {
    var epgUrl: String? = null
    var info: String? = null
    var group: String? = null
    while (true) {
        val raw = reader.readLine() ?: break
        val line = raw.trim().removePrefix("﻿")
        when {
            line.isEmpty() -> Unit
            line.startsWith("#EXTM3U") -> {
                val attrs = ATTR.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                epgUrl = (attrs["url-tvg"] ?: attrs["x-tvg-url"])?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            }
            line.startsWith("#EXTINF") -> { info = line; group = null }
            line.startsWith("#EXTGRP:") -> group = line.substringAfter(':').trim()
            line.startsWith("#") -> Unit
            else -> {
                val inf = info
                info = null
                if (inf != null) {
                    val attrs = ATTR.findAll(inf).associate { it.groupValues[1].lowercase() to it.groupValues[2].trim() }
                    // The display name is whatever follows the last comma that is outside the quoted attributes.
                    val name = ATTR.replace(inf, "").substringAfter(',', "").trim()
                        .ifEmpty { attrs["tvg-name"].orEmpty() }.ifEmpty { tr("Channel") }
                    onEntry(
                        M3uEntry(
                            name = name,
                            url = line,
                            tvgId = attrs["tvg-id"]?.takeIf { it.isNotEmpty() },
                            logo = attrs["tvg-logo"]?.takeIf { it.isNotEmpty() },
                            group = (attrs["group-title"] ?: group)?.takeIf { it.isNotEmpty() },
                            number = attrs["tvg-chno"]?.toIntOrNull(),
                        )
                    )
                }
            }
        }
    }
    return epgUrl
}
