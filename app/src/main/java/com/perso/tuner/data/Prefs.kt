package com.perso.tuner.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The provider the user typed in. Lives only in the encrypted preferences. */
@Serializable
data class Playlist(
    val type: String,
    val name: String = "",
    val server: String = "",
    val user: String = "",
    val pass: String = "",
    val url: String = "",
    val epgUrl: String = "",
    val updatedAt: Long = 0,
) {
    val isXtream get() = type == XTREAM

    companion object {
        const val XTREAM = "xtream"
        const val M3U = "m3u"
    }
}

class Prefs(private val context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("tuner", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    /** Slow to open the first time (keystore), so only touch it off the main thread. */
    private val secure: SharedPreferences by lazy {
        fun open() = EncryptedSharedPreferences.create(
            SECURE_FILE,
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
        try {
            open()
        } catch (e: Exception) {
            // A restored or corrupted keystore entry makes the file unreadable: start again empty.
            context.getSharedPreferences(SECURE_FILE, Context.MODE_PRIVATE).edit().clear().commit()
            open()
        }
    }

    /** The user's own API-Football key. A credential, so it lives with the login. */
    var footballKey: String
        get() = secure.getString("footballKey", "").orEmpty()
        set(v) = secure.edit().putString("footballKey", v.trim()).apply()

    /** The user's own football-data.org token: league tables and top scorers. */
    var footballDataKey: String
        get() = secure.getString("footballDataKey", "").orEmpty()
        set(v) = secure.edit().putString("footballDataKey", v.trim()).apply()

    /** API-Football calls made on [footballCallsDay] (a UTC date, as the service counts). */
    var footballCalls: Int
        get() = sp.getInt("footballCalls", 0)
        set(v) = sp.edit().putInt("footballCalls", v).apply()
    var footballCallsDay: String
        get() = sp.getString("footballCallsDay", "").orEmpty()
        set(v) = sp.edit().putString("footballCallsDay", v).apply()

    /** What the day's calls were for: "lists=2,live=3,match=9,form=1". */
    var footballCallKinds: String
        get() = sp.getString("footballCallKinds", "").orEmpty()
        set(v) = sp.edit().putString("footballCallKinds", v).apply()

    /** Test hook: another address for the football data service. */
    var footballBase: String
        get() = sp.getString("footballBase", "").orEmpty()
        set(v) = sp.edit().putString("footballBase", v).apply()

    /** Seconds to hold match data back so it doesn't run ahead of the stream. */
    var footballDelay: Int
        get() = sp.getInt("footballDelay", 60)
        set(v) = sp.edit().putInt("footballDelay", v).apply()

    /** Goal alerts for the other followed matches: 0 off (the default: they cost calls), 1 while watching a followed match, 2 whenever live TV is on. */
    var goalAlerts: Int
        get() = sp.getInt("goalAlerts", 0)
        set(v) = sp.edit().putInt("goalAlerts", v).apply()

    /** 0 light, 1 medium, 2 strong. */
    var glassBlur: Int
        get() = sp.getInt("glassBlur", 1)
        set(v) = sp.edit().putInt("glassBlur", v).apply()

    fun loadPlaylist(): Playlist? =
        secure.getString("playlist", null)?.let { runCatching { json.decodeFromString<Playlist>(it) }.getOrNull() }

    fun savePlaylist(p: Playlist?) {
        secure.edit().apply { if (p == null) remove("playlist") else putString("playlist", json.encodeToString(p)) }.apply()
    }

    var lastChannel: String?
        get() = sp.getString("lastChannel", null)
        set(v) = sp.edit().putString("lastChannel", v).apply()

    /** The channels left most recently, newest first: "key<TAB>folder" each. */
    var recentChannels: List<String>
        get() = sp.getString("recentChannels", "").orEmpty().split('\n').filter { it.isNotBlank() }
        set(v) = sp.edit().putString("recentChannels", v.joinToString("\n")).apply()

    var playFolder: String?
        get() = sp.getString("playFolder", null)
        set(v) = sp.edit().putString("playFolder", v).apply()

    var guideFolder: String?
        get() = sp.getString("guideFolder", null)
        set(v) = sp.edit().putString("guideFolder", v).apply()

    var startOnLastChannel: Boolean
        get() = sp.getBoolean("startOnLastChannel", true)
        set(v) = sp.edit().putBoolean("startOnLastChannel", v).apply()

    /** The background drifts and LIVE badges breathe. */
    var motion: Boolean
        get() = sp.getBoolean("motion", true)
        set(v) = sp.edit().putBoolean("motion", v).apply()

    var showClock: Boolean
        get() = sp.getBoolean("showClock", true)
        set(v) = sp.edit().putBoolean("showClock", v).apply()

    /** Live TV goes on in a small window while the viewer looks elsewhere in Tuner. */
    var miniWindow: Boolean
        get() = sp.getBoolean("miniWindow", true)
        set(v) = sp.edit().putBoolean("miniWindow", v).apply()

    /** Its size: 0 small, 1 medium, 2 large. */
    var miniSize: Int
        get() = sp.getInt("miniSize", 1)
        set(v) = sp.edit().putInt("miniSize", v).apply()

    /** Refresh channels, movies and series once a day without being asked. */
    var autoUpdate: Boolean
        get() = sp.getBoolean("autoUpdate", true)
        set(v) = sp.edit().putBoolean("autoUpdate", v).apply()

    /** Two-letter language preferred for the sound; empty = the TV's own language. */
    var audioLanguage: String
        get() = sp.getString("audioLanguage", "").orEmpty()
        set(v) = sp.edit().putString("audioLanguage", v).apply()

    /** 0 = subtitles only when the sound is in another language, 1 = always, 2 = never. */
    var subtitleMode: Int
        get() = sp.getInt("subtitleMode", 0)
        set(v) = sp.edit().putInt("subtitleMode", v).apply()

    /** The clubs the viewer follows, the matches they asked to be reminded of (or not), and the reminders already given: as JSON and as a list of match numbers. */
    var favouriteTeams: String
        get() = sp.getString("favouriteTeams", "").orEmpty()
        set(v) = sp.edit().putString("favouriteTeams", v).apply()
    var matchReminders: String
        get() = sp.getString("matchReminders", "").orEmpty()
        set(v) = sp.edit().putString("matchReminders", v).apply()
    var reminded: String
        get() = sp.getString("reminded", "").orEmpty()
        set(v) = sp.edit().putString("reminded", v).apply()

    /**
     * The address of a second guide (a public XMLTV file) the user chose, read for the channels their
     * provider has no programmes for. Empty: none.
     */
    var extraGuide: String
        get() = sp.getString("extraGuide", "").orEmpty()
        set(v) = sp.edit().putString("extraGuide", v.trim()).apply()

    /** The viewer's folders kept off Home (they stay in Channels, Movies, Series and the guide). */
    var offHome: Set<Long>
        get() = sp.getString("offHome", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toSet()
        set(v) = sp.edit().putString("offHome", v.joinToString(",")).apply()

    /** Remind of the followed clubs' matches without being asked, match by match. */
    var remindOurs: Boolean
        get() = sp.getBoolean("remindOurs", true)
        set(v) = sp.edit().putBoolean("remindOurs", v).apply()

    /** Which background is painted where no picture plays (an index into the styles on offer), and the colour it is held to (0: each screen's own). */
    var backdrop: Int
        get() = sp.getInt("backdrop", 0)
        set(v) = sp.edit().putInt("backdrop", v).apply()
    var backdropHue: Int
        get() = sp.getInt("backdropHue", 0)
        set(v) = sp.edit().putInt("backdropHue", v).apply()

    /** Frosted-glass panels (true) or the plain solid ones. */
    var glass: Boolean
        get() = sp.getBoolean("glass", true)
        set(v) = sp.edit().putBoolean("glass", v).apply()

    /** The interface's language: "" follows the device, else "en" or "fr". */
    var language: String
        get() = sp.getString("language", "").orEmpty()
        set(v) = sp.edit().putString("language", v).apply()

    /** Milliseconds the sound is played after the picture (negative: before), to put lips and voices back in step. */
    var soundDelay: Int
        get() = sp.getInt("soundDelay", 0)
        set(v) = sp.edit().putInt("soundDelay", v).apply()

    /** Live TV played a little faster after a channel opens, to get near the newest picture the provider has sent. */
    var closeToLive: Boolean
        get() = sp.getBoolean("closeToLive", false)
        set(v) = sp.edit().putBoolean("closeToLive", v).apply()

    /** Voices lifted and loud passages held down. */
    var nightSound: Boolean
        get() = sp.getBoolean("nightSound", false)
        set(v) = sp.edit().putBoolean("nightSound", v).apply()

    /** The shape the viewer chose for a channel's picture, where it isn't the one the stream declares: "key=mode" lines ("vod" for films). */
    var pictureModes: String
        get() = sp.getString("pictureModes", "").orEmpty()
        set(v) = sp.edit().putString("pictureModes", v).apply()

    /** Switch the screen to the rhythm of what is playing (50 Hz for French TV, 24 for films) when it offers one. */
    var matchRate: Boolean
        get() = sp.getBoolean("matchRate", true)
        set(v) = sp.edit().putBoolean("matchRate", v).apply()

    /** The Football screen's matches as cards (a featured match, then a row a day) rather than as one list. */
    var footballCards: Boolean
        get() = sp.getBoolean("footballCards", true)
        set(v) = sp.edit().putBoolean("footballCards", v).apply()

    /** Clear glass (true: barely tinted, told by its edge) or frosted (the darker pane). */
    var glassClear: Boolean
        get() = sp.getBoolean("glassClear", true)
        set(v) = sp.edit().putBoolean("glassClear", v).apply()

    /**
     * Catch-up, as found out from the provider itself (see data/Catchup.kt): how its server is asked for a past
     * programme ("path" or "php", Xtream's two ways; "m3u" as the playlist says; "" not tried yet; "none" when
     * nothing worked), and the time zone its server counts in. Both go when the playlist changes.
     */
    var catchupForm: String
        get() = sp.getString("catchupForm", "").orEmpty()
        set(v) = sp.edit().putString("catchupForm", v).apply()
    var catchupZone: String
        get() = sp.getString("catchupZone", "").orEmpty()
        set(v) = sp.edit().putString("catchupZone", v).apply()

    /** Xtream live streams: "ts" (MPEG-TS, works with most providers) or "m3u8" (HLS). */
    var liveFormat: String
        get() = sp.getString("liveFormat", "ts") ?: "ts"
        set(v) = sp.edit().putString("liveFormat", v).apply()

    /**
     * How Movies and Series show a provider folder, each screen its own: the order (a [CatalogueSort]
     * code) and the language version kept ("VF", "MULTI"…, empty for all of them).
     */
    var movieSort: String
        get() = sp.getString("movieSort", "").orEmpty()
        set(v) = sp.edit().putString("movieSort", v).apply()
    var movieVersion: String
        get() = sp.getString("movieVersion", "").orEmpty()
        set(v) = sp.edit().putString("movieVersion", v).apply()
    var seriesSort: String
        get() = sp.getString("seriesSort", "").orEmpty()
        set(v) = sp.edit().putString("seriesSort", v).apply()
    var seriesVersion: String
        get() = sp.getString("seriesVersion", "").orEmpty()
        set(v) = sp.edit().putString("seriesVersion", v).apply()

    private companion object {
        const val SECURE_FILE = "tuner_secure"
    }
}
