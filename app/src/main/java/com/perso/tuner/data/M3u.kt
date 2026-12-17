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
    /** The playlist's way to ask for this channel's past, as "mode|source" (see data/Catchup.kt), and how many days it keeps; null and 0 for none. */
    val catchup: String? = null,
    val catchupDays: Int = 0,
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
    // Catch-up said once for the whole playlist, in its header, unless a channel says otherwise.
    var header = emptyMap<String, String>()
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
                header = attrs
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
                            catchup = catchupOf(attrs, header),
                            catchupDays = (attrs["catchup-days"] ?: attrs["timeshift"] ?: attrs["tvg-rec"] ?: header["catchup-days"])?.toIntOrNull() ?: 0,
                        )
                    )
                }
            }
        }
    }
    return epgUrl
}

/**
 * A channel's catch-up as the M3U conventions say it (those of Kodi's IPTV Simple and of TiviMate): `catchup` (or
 * `catchup-type`) names the mode ("default", "append", "shift", "flussonic", "xc"), `catchup-source` the address or
 * the end of it. A source alone means "default"; a channel with neither takes the header's. Null when there is none.
 */
internal fun catchupOf(attrs: Map<String, String>, header: Map<String, String>): String? {
    val mode = (attrs["catchup"] ?: attrs["catchup-type"])?.lowercase()?.takeIf { it.isNotBlank() }
    val source = attrs["catchup-source"]?.takeIf { it.isNotBlank() }
    val own = when {
        mode != null -> mode to source.orEmpty()
        source != null -> "default" to source
        else -> null
    }
    val (m, src) = own ?: run {
        val hm = (header["catchup"] ?: header["catchup-type"])?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        hm to header["catchup-source"].orEmpty()
    }
    if (m == "disabled" || m == "none" || m == "0") return null
    return "$m|$src"
}
