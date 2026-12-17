package com.perso.tuner.player

import android.content.Context
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import com.perso.tuner.data.USER_AGENT
import com.perso.tuner.text.tr
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

sealed interface PlayStatus {
    data object Idle : PlayStatus

    /** Opening, buffering or reconnecting: something is being done about it. */
    data object Loading : PlayStatus
    data object Playing : PlayStatus

    /**
     * It has been failing for long enough to tell the viewer. [detail] is what the provider or the decoder
     * said, null when nothing ever arrived. The player keeps trying in the background all the same.
     * Except when [unplayable] is set: that is a picture this device has no decoder for ("HEVC 1920×1080"),
     * which no amount of trying will change.
     */
    data class Failed(val detail: String?, val unplayable: String? = null) : PlayStatus
}

/**
 * What is being played, as the playback-info panel shows it: the picture and the sound as the stream
 * describes them, what decodes each, and how the stream is arriving.
 */
data class PlaybackInfo(
    /** "HEVC 1920×1080", and "HDR10" or "HLG" when the picture is one. */
    val picture: String?, val hdr: String?,
    /** Pictures a second, 0 while unknown. */
    val frameRate: Float,
    val pictureDecoder: String?, val softwarePicture: Boolean,
    /** "Dolby Digital+ 5.1", and its language. (Not its sampling rate: streams in HE-AAC declare half of what is heard.) */
    val sound: String?, val soundLanguage: String?,
    val soundDecoder: String?,
    /** The sound goes to the TV still encoded (Dolby, DTS) and the TV decodes it. */
    val passedThrough: Boolean = false,
    /** "MPEG-TS", "HLS", "Matroska"… as far as the address tells. */
    val container: String?,
    /** What arrived over the last seconds, in megabits a second; for live TV that is the stream's own rate. */
    val megabits: Float,
    val bufferMs: Long,
    /** Pictures the decoder was too late for, since this stream was opened. */
    val dropped: Int,
    /** True while live TV is played a little faster to get nearer the newest picture. */
    val catchingUp: Boolean = false,
)

/** One of the sound tracks, or of the subtitles, as the player's list offers it; [chosen] is the one in use. */
data class TrackChoice(val label: String, val chosen: Boolean)

/** When subtitles are switched on without being asked. */
enum class SubtitleMode { Auto, Always, Off }

/**
 * ExoPlayer set up for IPTV, and made stubborn.
 *
 * A provider's stream fails in many small ways: the connection drops, the server goes quiet without
 * closing, the picture freezes while the player believes it is playing, a movie's link is cut halfway.
 * None of these should end a programme. So every one of them leads to the same place, [trouble], which
 * reconnects with a growing pause between attempts and never gives up; only how long it has been failing
 * decides whether the viewer is shown "Reconnecting…" or the error card.
 */
@OptIn(UnstableApi::class)
class TunerPlayer(context: Context, http: OkHttpClient, private val scope: CoroutineScope) {
    var status by mutableStateOf<PlayStatus>(PlayStatus.Idle)
        private set
    var paused by mutableStateOf(false)
        private set

    /** True while a stream that was playing is being brought back (as opposed to opened for the first time). */
    var recovering by mutableStateOf(false)
        private set

    /** Width / height of the picture, 0 until known. */
    var aspect by mutableFloatStateOf(0f)
        private set
    var videoHeight by mutableIntStateOf(0)
        private set
    var audioLabel by mutableStateOf<String?>(null)
        private set
    var audioCount by mutableIntStateOf(0)
        private set
    var subtitleLabel by mutableStateOf<String?>(null)
        private set
    var subtitleCount by mutableIntStateOf(0)
        private set

    /** Goes up each time the tracks or the choice among them change, so that a list of them on screen is drawn again. */
    private var tracksSeen by mutableIntStateOf(0)

    /** What the subtitle track wants on screen right now: text or pictures, drawn by the subtitle view. */
    var cues by mutableStateOf(emptyList<Cue>())
        private set

    /** Position and length of a movie or episode, refreshed by [tick]; zero for live TV. */
    var position by mutableStateOf(0L)
        private set
    var duration by mutableStateOf(0L)
        private set

    /** Called when a movie or episode really reaches its end. */
    var onEnded: (() -> Unit)? = null

    /** Two-letter language to prefer for the sound, and when to show subtitles. Applied to the next thing played. */
    var audioLanguage: String = Locale.getDefault().language
    var subtitleMode: SubtitleMode = SubtitleMode.Auto

    /**
     * Makes the surface the picture is drawn on anew; set by the UI that owns it. The software decoder
     * draws on the surface as an ordinary program would, and Android then refuses that surface to its own
     * decoders ("already connected") for as long as it lives.
     */
    var freshSurface: (() -> Unit)? = null
    private var softwarePicture = false

    /**
     * Pictures a second of what is playing, 0 until known: what the stream says of itself, else what the
     * time between its pictures shows. The screen is set to a matching rhythm from this (see MainActivity).
     */
    var frameRate by mutableFloatStateOf(0f)
        private set

    /**
     * How much later than the picture the sound is played, in milliseconds (negative: earlier). For a TV
     * or a sound bar that shows lips and voices out of step.
     */
    var soundDelay: Int
        get() = (soundDelayUs / 1000).toInt()
        set(v) { soundDelayUs = v.coerceIn(-MAX_SOUND_DELAY, MAX_SOUND_DELAY) * 1000L }

    @Volatile
    private var soundDelayUs = 0L

    /** Voices lifted and loud passages held down, for late evenings and TV speakers (see [NightSound]). */
    var nightSound: Boolean
        get() = night.on
        set(v) { night.on = v; soundPathChanged() }
    private val night = NightSound()

    /**
     * True while the sound has to reach the player as plain samples. A TV takes Dolby and DTS sound as it
     * comes and decodes it itself (pass-through), and what is passed through can be neither reworked
     * ([NightSound]) nor played faster ([closeToLive]). While either is wanted, the sink says it takes plain
     * sound only, and the track is decoded here (by the TV's decoder, else the bundled one).
     */
    @Volatile
    private var plainSound = false

    private fun wantsPlainSound() = night.on || (closeToLive && live)

    /** Whether the sound is passed through is settled when a stream opens: what is playing is opened again when that has to change. */
    private fun soundPathChanged() {
        if (urls.isEmpty() || status is PlayStatus.Failed || wantsPlainSound() == plainSound) return
        val mime = exo.audioFormat?.sampleMimeType.orEmpty()
        if (listOf("ac3", "ac4", "dts", "true-hd").any { it in mime }) open() else plainSound = wantsPlainSound()
    }

    /**
     * Live TV kept close to the newest picture the provider has sent. A provider opens a channel with a
     * burst of what it holds in store, often fifteen seconds of it, and the player would stay that far
     * behind for the whole match. With this on, live TV is played 5 % faster (the sound keeps its pitch)
     * until only [liveCushion] is left in hand at the lowest, then at its own pace (see [followLive]).
     */
    var closeToLive = false
        set(v) { field = v; if (!v) pace(1f); soundPathChanged() }

    /** What is kept in hand in that mode, in ms. It doubles each time the stream runs dry: a line that stalls needs more. */
    private var liveCushion = LIVE_CUSHION

    private val main = Handler(Looper.getMainLooper())
    private val received = AtomicLong()
    private val arrivals = ArrayDeque<Pair<Long, Long>>()
    private var pictureDecoder: String? = null
    private var soundDecoder: String? = null
    private var dropped = 0
    private val frameClock = FrameClock()

    /**
     * A kind of video ("video/hevc") to pretend this device has no decoder for. Only set from adb, to see
     * on any device what a TV without that decoder shows.
     */
    var hiddenDecoder: String? = null

    private var live = true

    /**
     * Set while a past programme plays (catch-up, see data/Catchup.kt). Such a stream can't be sought in, so after a cut
     * it is not sought back into but asked for again from the moment it had reached ([archiveBase] plus what has
     * played since): this gives, for that moment (in ms from where the programme was first asked for), the addresses
     * and the moment they really start at (a server is asked to the minute).
     */
    private var reopenAt: ((Long) -> Pair<List<String>, Long>?)? = null

    /** Where the stream now open began, in ms after the moment first asked for (catch-up). */
    private var archiveBase = 0L

    /** Called with the address of a past programme that plays, so that the way it was asked for is remembered. */
    var onArchivePlaying: ((String) -> Unit)? = null

    /** True while a past programme plays. */
    val archive get() = reopenAt != null
    private var urls = emptyList<String>()
    private var urlIndex = 0
    private var forceHls = false
    private var fresh = true
    private var resumeAt = 0L

    private var failures = 0
    private var failingSince = 0L
    private var everPlayed = false
    private var lastError: String? = null
    private var subtitlesChosen = false

    /** The viewer picked a sound track by hand: whatever it is, it is theirs to keep. */
    private var soundChosen = false
    private val badAudio = HashSet<String>()

    private var openTimer: Job? = null
    private var retry: Job? = null
    private var monitor: Job? = null
    private var bufferingSince = 0L
    private var lastMove = 0L
    private var lastPosition = -1L

    /** Set while the renderers are built, below: declared before them so that its own initialiser can't wipe it. */
    private var thinning: ThinningVideoRenderer? = null
    private val ranks = PlayerRanks()
    private var yielding: Job? = null

    /**
     * True while the picture is only the small window over the menus (see SmallPicture.kt): the menus then
     * come first, and the window shows at most about 30 pictures a second.
     */
    @Volatile
    var small = false
        set(v) {
            if (field == v) return
            field = v
            thinning?.thin = v
            yielding?.cancel()
            yielding = scope.launch(Dispatchers.Default) {
                if (!v) { ranks.restore(); return@launch }
                // Again now and then: a decoder opened meanwhile comes with threads of its own.
                while (true) { ranks.lower(); delay(3_000) }
            }
        }

    val exo: ExoPlayer = run {
        // A stalled stream should become an error quickly, so that it can be reconnected.
        val client = http.newBuilder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
        val dataSource = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client).setUserAgent(USER_AGENT)).setTransferListener(Counter())
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)
            .setConstantBitrateSeekingEnabled(true)
        // Platform decoders first; the bundled FFmpeg ones take what the TV has no decoder for (DTS or
        // TrueHD sound; in software, HEVC pictures on an old set), and another decoder is tried when the
        // first one refuses a stream.
        val renderers = object : NextRenderersFactory(context) {
            // Every sound renderer plays through this one sink, the TV's decoders and the bundled ones alike.
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                Shifted(
                    DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput).setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(arrayOf(night)).build(),
                )

            // The platform's video renderer, as the factory builds it, in the version that can show fewer pictures.
            override fun buildVideoRenderers(
                context: Context, extensionRendererMode: Int, mediaCodecSelector: MediaCodecSelector, enableDecoderFallback: Boolean,
                eventHandler: Handler, eventListener: VideoRendererEventListener, allowedVideoJoiningTimeMs: Long, out: ArrayList<Renderer>,
            ) {
                super.buildVideoRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs, out)
                val i = out.indexOfFirst { it.javaClass == MediaCodecVideoRenderer::class.java }
                if (i < 0) return
                out[i] = ThinningVideoRenderer(
                    MediaCodecVideoRenderer.Builder(context)
                        .setMediaCodecSelector(mediaCodecSelector)
                        .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                        .setEnableDecoderFallback(enableDecoderFallback)
                        .setEventHandler(eventHandler)
                        .setEventListener(eventListener)
                        .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
                ).also { thinning = it }
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mime, secure, tunneling ->
                if (mime == hiddenDecoder) emptyList() else MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            }
        // Start fast (1.5 s of picture in hand), but after a stall wait for 5 s before resuming: a stream
        // that hiccups once usually hiccups again, and a cushion turns the next ones into nothing.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 60_000, 1_500, 5_000)
            .setTargetBufferBytes(96 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource, extractors).setLoadErrorHandlingPolicy(Patience()))
            .setLoadControl(loadControl)
            .build().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                // A TV has no headphones to unplug; and keep the processor and Wi-Fi awake while something plays.
                setHandleAudioBecomingNoisy(false)
                setWakeMode(C.WAKE_MODE_NETWORK)
                addListener(Listener())
                setVideoFrameMetadataListener(frameClock)
                // For reading a device's troubles from its log: which decoder took the picture, and whether it keeps up.
                addAnalyticsListener(object : AnalyticsListener {
                    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                        Log.i(TAG, "video decoder: $decoderName")
                        pictureDecoder = decoderName
                        if (decoderName.startsWith("ffmpeg")) softwarePicture = true
                    }

                    override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                        soundDecoder = decoderName
                    }

                    override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                        // A file usually says how many pictures a second it holds; a TV stream rarely does (see [FrameClock]).
                        if (format.frameRate > 0f) { frameClock.declared = true; frameRate = standardRate(format.frameRate) }
                    }

                    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                        Log.w(TAG, "dropped $droppedFrames frames in $elapsedMs ms")
                        dropped += droppedFrames
                    }
                })
            }
    }

    val currentUrl get() = urls.firstOrNull()

    /**
     * [streamUrl] is played; for live TV [alternate] is the same channel in the other container format,
     * tried by itself when the first keeps failing. On-demand streams start at [startAt] and report their end.
     */
    fun play(streamUrl: String, live: Boolean = true, startAt: Long = 0, alternate: String? = null) {
        start(live, listOfNotNull(streamUrl, alternate?.takeIf { it != streamUrl }), startAt, null)
    }

    /**
     * A past programme (catch-up): [first] are the addresses to try for it, one after the other until one plays (the
     * two ways an Xtream server may be asked); [reopen] gives them again for a later moment, for after a cut. Its
     * position counts from the moment asked for, and it reports its end, where the live channel takes over.
     */
    fun playArchive(first: List<String>, reopen: (Long) -> Pair<List<String>, Long>?) {
        start(false, first, 0, reopen)
    }

    private fun start(live: Boolean, urls: List<String>, startAt: Long, reopen: ((Long) -> Pair<List<String>, Long>?)?) {
        cancelJobs()
        this.live = live
        reopenAt = reopen
        archiveBase = 0
        this.urls = urls
        urlIndex = 0
        forceHls = false
        fresh = true
        resumeAt = startAt
        position = startAt
        duration = 0
        failures = 0
        everPlayed = false
        lastError = null
        subtitlesChosen = false
        soundChosen = false
        badAudio.clear()
        paused = false
        recovering = false
        cues = emptyList()
        dropped = 0
        arrivals.clear()
        liveCushion = LIVE_CUSHION
        pace(1f)
        status = PlayStatus.Loading
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setPreferredAudioLanguages(*languageCodes(audioLanguage))
            .setPreferredAudioRoleFlags(C.ROLE_FLAG_MAIN)
            // Subtitles are chosen by hand in [chooseSubtitles], once the tracks are known.
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        open()
        startMonitor()
    }

    /** Stops and frees the provider connection; with [loading], the screen says something is on its way. */
    fun stop(loading: Boolean = false) {
        cancelJobs()
        urls = emptyList()
        reopenAt = null
        exo.stop()
        exo.clearMediaItems()
        position = 0
        duration = 0
        aspect = 0f
        videoHeight = 0
        frameRate = 0f
        cues = emptyList()
        recovering = false
        status = if (loading) PlayStatus.Loading else PlayStatus.Idle
    }

    /** The Retry button: try again now rather than at the next automatic attempt. */
    fun retryNow() {
        if (urls.isEmpty()) return
        retry?.cancel()
        failures = 0
        status = PlayStatus.Loading
        open()
    }

    fun togglePause() {
        if (urls.isEmpty() || status is PlayStatus.Failed) return
        paused = !paused
        exo.playWhenReady = !paused
        lastMove = System.currentTimeMillis()
    }

    /** Reads the playhead into observable state; the UI calls this once a second while a movie plays. */
    fun tick() {
        if (live || urls.isEmpty()) return
        position = archiveBase + exo.currentPosition.coerceAtLeast(0)
        duration = exo.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: duration
    }

    /** Jumps to a point of the film, as a share of its length (a finger on the progress bar). */
    fun seekToFraction(fraction: Float) {
        if (live || urls.isEmpty() || duration <= 0) return
        val target = (duration * fraction.coerceIn(0f, 1f)).toLong().coerceIn(0, maxOf(0, duration - 2000))
        exo.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        exo.seekTo(target)
        position = target
        resumeAt = target
        lastMove = System.currentTimeMillis()
    }

    fun seekBy(deltaMs: Long) {
        if (live || urls.isEmpty()) return
        val max = if (duration > 0) duration - 2000 else Long.MAX_VALUE
        val target = (exo.currentPosition + deltaMs).coerceIn(0, maxOf(0, max))
        // Land on a key frame in the direction of travel: instant, and never back where we were.
        exo.setSeekParameters(if (deltaMs >= 0) SeekParameters.NEXT_SYNC else SeekParameters.PREVIOUS_SYNC)
        exo.seekTo(target)
        position = target
        resumeAt = target
        lastMove = System.currentTimeMillis()
    }

    fun setMuted(muted: Boolean) {
        exo.volume = if (muted) 0f else 1f
    }

    fun release() {
        cancelJobs()
        exo.release()
    }

    private fun cancelJobs() {
        openTimer?.cancel(); openTimer = null
        retry?.cancel(); retry = null
        monitor?.cancel(); monitor = null
    }

    // ---------------------------------------------------------------- opening and reopening

    /** (Re)connects. Live TV always joins at the live edge; a movie carries on from where it was. */
    private fun open() {
        // A past programme is asked for again from where it had got to; anything else on demand is sought back into.
        val reopen = reopenAt
        if (!fresh && reopen != null) {
            val reached = archiveBase + exo.currentPosition.coerceAtLeast(0)
            reopen(reached)?.takeIf { it.first.isNotEmpty() }?.let { (again, at) -> urls = again; urlIndex = urlIndex.coerceAtMost(again.size - 1); archiveBase = at }
        } else if (!fresh && !live) resumeAt = maxOf(resumeAt, exo.currentPosition)
        val u = urls.getOrNull(urlIndex) ?: return
        val item = MediaItem.Builder().setUri(u).apply {
            if (forceHls || u.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8)
        }.build()
        fresh = false
        if (softwarePicture) {
            // What comes next may be for the TV's own decoder, which needs a surface nothing else has drawn on.
            softwarePicture = false
            freshSurface?.invoke()
        }
        frameClock.restart()
        inHand.clear()
        caughtUp = false
        plainSound = wantsPlainSound()
        pictureDecoder = null
        soundDecoder = null
        if (live || reopen != null) exo.setMediaItem(item) else exo.setMediaItem(item, resumeAt)
        exo.prepare()
        exo.playWhenReady = !paused
        bufferingSince = 0
        lastPosition = -1
        // No picture and no error within the time allowed is trouble too: the server accepted and sent nothing.
        openTimer?.cancel()
        openTimer = scope.launch {
            delay(if (live) OPEN_TIMEOUT else 2 * OPEN_TIMEOUT + 5000)
            trouble(null, timedOut = true)
        }
    }

    private fun good() {
        openTimer?.cancel(); openTimer = null
        if (archive) urls.getOrNull(urlIndex)?.let { onArchivePlaying?.invoke(it) }
        if (failures > 0) Log.i(TAG, "back after $failures attempt(s)")
        failures = 0
        lastError = null
        everPlayed = true
        recovering = false
        lastMove = System.currentTimeMillis()
        status = PlayStatus.Playing
    }

    /**
     * Something stopped the stream. Reconnect, sooner at first and then every few seconds, for as long as it
     * takes. The viewer sees "Reconnecting…" over the last picture while that is brief, and the error card
     * (with the reason) once it clearly isn't; the attempts go on behind the card and it lifts by itself.
     */
    private fun trouble(detail: String?, definitive: Boolean = false, timedOut: Boolean = false) {
        if (urls.isEmpty()) return
        openTimer?.cancel(); openTimer = null
        val now = System.currentTimeMillis()
        if (failures == 0) failingSince = now
        failures++
        if (detail != null) lastError = detail
        Log.w(TAG, "trouble #$failures: ${detail ?: "nothing received"}")

        // The same channel in the other container format often works when one of them doesn't: at once when
        // the provider refuses this one outright, after two failed attempts otherwise.
        // (So are the two ways of asking for a past programme.)
        val swap = (live || archive) && urls.size > 1 && (definitive || failures % 2 == 0)
        if (swap) { urlIndex = (urlIndex + 1) % urls.size; forceHls = false }

        val tellViewer = when {
            everPlayed -> now - failingSince > (if (live) 20_000 else 30_000)
            // A past programme is given up on only once each way of asking for it has been tried.
            else -> (timedOut || definitive || failures >= 3) && !(archive && failures < urls.size)
        }
        status = if (tellViewer) PlayStatus.Failed(lastError) else PlayStatus.Loading
        recovering = everPlayed && !tellViewer

        val pause = when {
            swap && failures <= 2 -> 300L
            definitive -> minOf(5_000L * failures, 20_000L) // the provider said no: asking faster only burns connections
            else -> longArrayOf(300, 1_000, 2_000, 4_000, 6_000, 8_000)[minOf(failures - 1, 5)]
        }
        retry?.cancel()
        retry = scope.launch {
            delay(pause)
            open()
        }
    }

    /**
     * Watches for the failures that raise no error: buffering that never ends, and a picture that has
     * stopped moving while the player reports that all is well.
     */
    private fun startMonitor() {
        monitor?.cancel()
        monitor = scope.launch {
            while (true) {
                delay(1000)
                if (urls.isEmpty() || paused || status is PlayStatus.Failed || retry?.isActive == true) continue
                val now = System.currentTimeMillis()
                when (exo.playbackState) {
                    Player.STATE_BUFFERING -> if (everPlayed) {
                        if (bufferingSince == 0L) bufferingSince = now
                        if (now - bufferingSince > (if (live) 12_000 else 25_000)) { bufferingSince = 0; trouble(tr("The stream stopped sending")) }
                    }
                    Player.STATE_READY -> {
                        bufferingSince = 0
                        if (live) followLive()
                        val p = exo.currentPosition
                        if (p != lastPosition) { lastPosition = p; lastMove = now }
                        // Not moving although nothing asked it to wait (another app borrowing the sound does).
                        else if (exo.playWhenReady && exo.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE && now - lastMove > 8_000) {
                            lastMove = now
                            trouble(tr("The picture froze"))
                        }
                    }
                    else -> bufferingSince = 0
                }
            }
        }
    }

    private inner class Listener : Player.Listener {
        override fun onRenderedFirstFrame() = good()

        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> good() // also covers radio streams, which never render a frame
                Player.STATE_BUFFERING -> if (status is PlayStatus.Playing && !paused) {
                    // A short wait for data. Not a failure yet; the monitor decides if it lasts.
                    status = PlayStatus.Loading
                    recovering = true
                    // It ran dry: whatever was being done to get closer to live was too much for this line.
                    if (live && closeToLive) { liveCushion = minOf(liveCushion * 2, 16_000L); pace(1f); inHand.clear() }
                }
                Player.STATE_ENDED -> if (urls.isNotEmpty()) {
                    val left = duration - exo.currentPosition
                    when {
                        // Live TV has no end: the provider dropped the connection.
                        live -> trouble(tr("The provider closed the stream"))
                        // A movie that "ends" with half an hour to go was cut off, not finished.
                        duration > 0 && left > 45_000 -> trouble(tr("The connection was cut"))
                        else -> { cancelJobs(); onEnded?.invoke() }
                    }
                }
                else -> Unit
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Another app can take the sound away (the assistant, a call on a connected phone): show it as a pause.
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) paused = !playWhenReady
        }

        override fun onPlayerError(error: PlaybackException) {
            val http = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            val message = describe(error, http)
            when {
                // An address with no extension can still be an HLS playlist: try again as one.
                !forceHls && error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> {
                    forceHls = true
                    open()
                }
                // Fell too far behind a live HLS stream: just rejoin the live edge.
                error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                    exo.seekToDefaultPosition()
                    exo.prepare()
                }
                // One sound track the TV can't play must not take the whole film down: use another.
                audioFailed(error) && switchAwayFromBadAudio() -> open()
                else -> trouble(message, definitive = http != null && http in 400..499 && http != 408 && http != 429)
            }
        }

        override fun onVideoSizeChanged(size: VideoSize) {
            if (size.width > 0 && size.height > 0) {
                aspect = size.width * size.pixelWidthHeightRatio / size.height
                videoHeight = size.height
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            undecodablePicture(tracks)?.let { noPicture(it); return }
            if (!subtitlesChosen && tracks.groups.isNotEmpty()) { subtitlesChosen = true; chooseSubtitles(tracks) }
            if (leaveDescription(tracks)) return
            refreshTracks(tracks)
        }

        override fun onCues(cueGroup: CueGroup) {
            cues = cueGroup.cues
        }
    }

    /**
     * The stream has a picture and this device has no decoder for any version of it: what it is
     * ("HEVC 1920×1080"), else null. Left alone, the player would play the sound over a black screen
     * and call that playing.
     */
    private fun undecodablePicture(tracks: Tracks): String? {
        val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        if (video.isEmpty() || video.any { it.isSupported }) return null
        return pictureName(video.first().getTrackFormat(0))
    }

    /** There is no showing this stream here, and asking the provider again won't change that: say so and stop. */
    private fun noPicture(what: String) {
        Log.w(TAG, "no decoder for the picture: $what")
        openTimer?.cancel(); openTimer = null
        retry?.cancel(); retry = null
        exo.stop()
        recovering = false
        lastError = tr("No decoder for %s", what)
        status = PlayStatus.Failed(lastError, unplayable = what)
    }

    private fun describe(error: PlaybackException, http: Int?): String = when {
        http == 401 || http == 403 -> "HTTP $http · " + tr("The provider refused this stream")
        http == 404 -> "HTTP 404 · " + tr("The provider doesn't have this stream")
        http == 429 || http == 458 || http == 509 -> "HTTP $http · " + tr("Too many connections on this account")
        http != null -> "HTTP $http · " + tr("Provider server error")
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> tr("Can't connect to the provider")
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> tr("The provider took too long to answer")
        error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> tr("The stream is in a format Tuner can't read")
        error.errorCode in 4000..4999 -> tr("This TV can't decode the stream (%s)", error.errorCodeName.removePrefix("ERROR_CODE_"))
        else -> error.errorCodeName.removePrefix("ERROR_CODE_").replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }

    // ---------------------------------------------------------------- sound and subtitles

    /** "fr" → the spellings a file may use for it. */
    private fun languageCodes(lang: String): Array<String> = when (lang.lowercase().take(2)) {
        "fr" -> arrayOf("fr", "fra", "fre")
        "en" -> arrayOf("en", "eng")
        "es" -> arrayOf("es", "spa")
        "de" -> arrayOf("de", "deu", "ger")
        "it" -> arrayOf("it", "ita")
        "pt" -> arrayOf("pt", "por")
        "ar" -> arrayOf("ar", "ara")
        else -> arrayOf(lang)
    }

    private fun speaks(format: Format, lang: String): Boolean {
        val l = format.language?.lowercase() ?: return false
        return languageCodes(lang).any { l == it || l.startsWith("$it-") }
    }

    private fun groups(tracks: Tracks, type: Int) = tracks.groups.filter { it.type == type && it.isSupported }

    private fun isForced(format: Format) =
        format.selectionFlags and C.SELECTION_FLAG_FORCED != 0 || format.label?.contains("forc", ignoreCase = true) == true

    /**
     * Picks subtitles the way a viewer would. With the sound in their language: only the "forced" track,
     * the one that translates the odd foreign line. With the sound in another language (an original
     * version): full subtitles in their language. Files flag tracks as "default" far too freely to trust that.
     */
    private fun chooseSubtitles(tracks: Tracks) {
        val text = groups(tracks, C.TRACK_TYPE_TEXT)
        if (text.isEmpty() || subtitleMode == SubtitleMode.Off) return
        val mine = text.filter { speaks(it.getTrackFormat(0), audioLanguage) }
        val audio = groups(tracks, C.TRACK_TYPE_AUDIO)
        val soundIsMine = audio.isEmpty() || audio.any { speaks(it.getTrackFormat(0), audioLanguage) } ||
            audio.all { it.getTrackFormat(0).language.let { l -> l == null || l == "und" } }
        val pick = when {
            subtitleMode == SubtitleMode.Always -> mine.firstOrNull { !isForced(it.getTrackFormat(0)) } ?: mine.firstOrNull()
            soundIsMine -> mine.firstOrNull { isForced(it.getTrackFormat(0)) }
            else -> mine.firstOrNull { !isForced(it.getTrackFormat(0)) } ?: mine.firstOrNull()
        } ?: return
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(pick.mediaTrackGroup, 0)).build()
    }

    /**
     * French channels carry a track for blind viewers, a voice describing the picture over the sound, under
     * the language code "qad". When a channel tags its ordinary sound "qaa" (original version) instead of
     * "fra", nothing matches the viewer's language and the player may land on the description. Unless the
     * viewer chose it, another track is taken: their language, else the original version, else the first.
     */
    private fun leaveDescription(tracks: Tracks): Boolean {
        if (soundChosen) return false
        val audio = groups(tracks, C.TRACK_TYPE_AUDIO)
        val on = audio.firstOrNull { it.isSelected } ?: return false
        if (on.getTrackFormat(0).language?.lowercase() != DESCRIPTION) return false
        val others = audio.filter { it.getTrackFormat(0).language?.lowercase() != DESCRIPTION }
        val next = others.firstOrNull { speaks(it.getTrackFormat(0), audioLanguage) } ?: others.firstOrNull { it.getTrackFormat(0).language?.lowercase() == ORIGINAL } ?: others.firstOrNull() ?: return false
        Log.i(TAG, "leaving the audio description for ${next.getTrackFormat(0).language}")
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(next.mediaTrackGroup, 0)).build()
        return true
    }

    private fun audioFailed(error: PlaybackException): Boolean {
        val e = error as? ExoPlaybackException ?: return false
        return e.type == ExoPlaybackException.TYPE_RENDERER && MimeTypes.isAudio(e.rendererFormat?.sampleMimeType)
    }

    private fun trackId(format: Format) = format.sampleMimeType.orEmpty() + "/" + format.id.orEmpty()

    /** Selects a sound track other than the one that just failed. False when there is none left. */
    private fun switchAwayFromBadAudio(): Boolean {
        val audio = groups(exo.currentTracks, C.TRACK_TYPE_AUDIO)
        val failed = audio.firstOrNull { it.isSelected } ?: return false
        badAudio += trackId(failed.getTrackFormat(0))
        val candidates = audio.filter { trackId(it.getTrackFormat(0)) !in badAudio }
        val next = candidates.firstOrNull { speaks(it.getTrackFormat(0), audioLanguage) } ?: candidates.firstOrNull() ?: return false
        Log.w(TAG, "sound track ${failed.getTrackFormat(0).sampleMimeType} can't be played, switching to ${next.getTrackFormat(0).sampleMimeType}")
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(next.mediaTrackGroup, 0)).build()
        return true
    }

    private fun refreshTracks(tracks: Tracks) {
        val audio = groups(tracks, C.TRACK_TYPE_AUDIO)
        audioCount = audio.size
        audioLabel = audio.firstOrNull { it.isSelected }?.let { label(it, sound = true) ?: if (audio.size > 1) tr("Audio %d", audio.indexOf(it) + 1) else null }
        val text = groups(tracks, C.TRACK_TYPE_TEXT)
        subtitleCount = text.size
        subtitleLabel = text.firstOrNull { it.isSelected }?.let { label(it, sound = false) ?: tr("Subtitles %d", text.indexOf(it) + 1) }
        tracksSeen++
    }

    /** "Français · 5.1", "English (forced)": the language (or the provider's own label) plus what tells two tracks apart. */
    private fun label(group: Tracks.Group, sound: Boolean): String? {
        val format = group.getTrackFormat(0)
        val lang = languageLabel(format.language)
        val name = (lang ?: format.label?.takeIf { it.isNotBlank() })?.replaceFirstChar { it.uppercase() } ?: return null
        val extra = when {
            sound && format.channelCount >= 8 -> " · 7.1"
            sound && format.channelCount >= 6 -> " · 5.1"
            !sound && isForced(format) -> " " + tr("(forced)")
            else -> ""
        }
        return name + extra
    }

    /** The sound tracks to choose from, in the stream's order. */
    fun soundChoices(): List<TrackChoice> {
        tracksSeen // read: a list on screen follows the tracks
        val audio = groups(exo.currentTracks, C.TRACK_TYPE_AUDIO)
        return apart(audio.mapIndexed { i, g -> label(g, sound = true) ?: tr("Audio %d", i + 1) }, audio).mapIndexed { i, l -> TrackChoice(l, audio[i].isSelected) }
    }

    /**
     * A film often has two tracks that read the same ("Français" twice: one in Dolby, one in DTS; subtitles
     * once as text and once as pictures). Those get what tells them apart added: the track's own title when
     * it has one, else its format.
     */
    private fun apart(labels: List<String>, tracks: List<Tracks.Group>): List<String> = labels.mapIndexed { i, l ->
        if (labels.count { it == l } < 2) return@mapIndexed l
        val format = tracks[i].getTrackFormat(0)
        val own = format.label?.takeIf { it.isNotBlank() && !it.equals(l, ignoreCase = true) }
        val kind = if (MimeTypes.isAudio(format.sampleMimeType)) soundName(format).substringBeforeLast(' ') else when {
            "pgs" in format.sampleMimeType.orEmpty() -> "PGS"
            "subrip" in format.sampleMimeType.orEmpty() -> "SRT"
            "ssa" in format.sampleMimeType.orEmpty() -> "ASS"
            "dvbsubs" in format.sampleMimeType.orEmpty() -> "DVB"
            "vobsub" in format.sampleMimeType.orEmpty() -> "VobSub"
            else -> null
        }
        listOfNotNull(l, own ?: kind).joinToString(" · ")
    }

    /** No subtitles first, then every subtitle track. */
    fun subtitleChoices(): List<TrackChoice> {
        tracksSeen
        val text = groups(exo.currentTracks, C.TRACK_TYPE_TEXT)
        return listOf(TrackChoice(tr("Subtitles off"), text.none { it.isSelected })) +
            apart(text.mapIndexed { i, g -> label(g, sound = false) ?: tr("Subtitles %d", i + 1) }, text).mapIndexed { i, l -> TrackChoice(l, text[i].isSelected) }
    }

    /** Takes the sound track at [index] of [soundChoices]. */
    fun pickSound(index: Int) {
        val next = groups(exo.currentTracks, C.TRACK_TYPE_AUDIO).getOrNull(index) ?: return
        soundChosen = true
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(next.mediaTrackGroup, 0)).build()
    }

    /** Takes the entry at [index] of [subtitleChoices]: 0 switches subtitles off. */
    fun pickSubtitles(index: Int) {
        val params = exo.trackSelectionParameters.buildUpon()
        val next = groups(exo.currentTracks, C.TRACK_TYPE_TEXT).getOrNull(index - 1)
        if (next == null) {
            params.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            cues = emptyList()
        } else params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(next.mediaTrackGroup, 0))
        exo.trackSelectionParameters = params.build()
    }

    // ---------------------------------------------------------------- rhythm, lip-sync and what the info panel shows

    private fun pace(speed: Float) {
        if (exo.playbackParameters.speed == speed) return
        Log.i(TAG, "speed $speed, ${exo.totalBufferedDuration} ms in hand")
        exo.setPlaybackSpeed(speed)
    }

    /** What was in hand at each of the last seconds, and whether this stream has already been brought close to live once. */
    private val inHand = ArrayDeque<Long>()
    private var caughtUp = false

    /**
     * Once a second while live TV plays. A provider sends its stream in lumps, several seconds at a time, so
     * what is in hand swings up and down; what tells how far behind the player is, is the lowest point of
     * the swing, just before a lump arrives. Live TV is played 5 % faster while that low point is above the
     * cushion, and at its own pace for good once it has come down to it. (Judged on the reading of the
     * moment, every lump looked like being behind again, and the speed never settled.) Only a new stock
     * arriving, six seconds above the mark, starts it again.
     */
    private fun followLive() {
        if (!closeToLive || paused) { inHand.clear(); return pace(1f) }
        inHand.addLast(exo.totalBufferedDuration)
        while (inHand.size > LOW_POINT_SECONDS) inHand.removeFirst()
        val fast = exo.playbackParameters.speed > 1f
        // Nothing is decided before a whole swing has been seen.
        if (inHand.size < LOW_POINT_SECONDS && !fast) return
        val low = inHand.min()
        if (fast && low <= liveCushion) {
            pace(1f)
            caughtUp = true
            inHand.clear()
        } else if (!fast && low > liveCushion + if (caughtUp) 6_000 else 2_000) pace(1.05f)
    }

    /**
     * Works out how many pictures a second a stream shows from the time between them, for the streams that
     * don't say (most TV channels). Called on the playback thread for every picture; it speaks once it has
     * two seconds' worth, and again only if the answer changes.
     */
    private inner class FrameClock : VideoFrameMetadataListener {
        /** The stream gave its own figure: that one is exact, nothing to measure. */
        @Volatile var declared = false
        @Volatile private var fresh = true
        private var last = 0L
        private val gaps = LongArray(48)
        private var n = 0
        private var said = 0f

        fun restart() { declared = false; fresh = true }

        override fun onVideoFrameAboutToBeRendered(presentationTimeUs: Long, releaseTimeNs: Long, format: Format, mediaFormat: MediaFormat?) {
            if (declared) return
            // The small window leaves pictures out: its rhythm is not the stream's.
            if (small) { fresh = true; return }
            if (fresh) { fresh = false; n = 0; said = 0f; last = presentationTimeUs; return }
            val gap = presentationTimeUs - last
            last = presentationTimeUs
            // A jump in the film or a hole in the stream says nothing about its rhythm.
            if (gap <= 0 || gap > 250_000) { n = 0; return }
            gaps[n++] = gap
            if (n < gaps.size) return
            n = 0
            // Pictures the decoder skipped leave gaps twice as long: they are left out of the average.
            val median = gaps.sorted()[gaps.size / 2]
            val steady = gaps.filter { it < median * 3 / 2 }
            val rate = standardRate(1_000_000f / (steady.sum().toFloat() / steady.size))
            if (rate != said) { said = rate; main.post { if (!declared) frameRate = rate } }
        }
    }

    /**
     * The sound's own clock is what the picture follows. Reading it [soundDelay] ahead makes every picture
     * come that much before its sound, which is the sound played that much later (and the other way round).
     */
    private inner class Shifted(sink: AudioSink) : ForwardingAudioSink(sink) {
        override fun getCurrentPositionUs(sourceEnded: Boolean): Long =
            super.getCurrentPositionUs(sourceEnded).let { if (it == AudioSink.CURRENT_POSITION_NOT_SET) it else it + soundDelayUs }

        // Refusing sound that is still encoded is what makes the renderers decode it (see [plainSound]).
        private fun encoded(format: Format) = plainSound && format.sampleMimeType != MimeTypes.AUDIO_RAW
        override fun supportsFormat(format: Format): Boolean = !encoded(format) && super.supportsFormat(format)
        override fun getFormatSupport(format: Format): Int = if (encoded(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)
    }

    /** Counts what arrives from the provider, for the info panel's megabits a second. */
    private inner class Counter : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            if (isNetwork) received.addAndGet(bytesTransferred.toLong())
        }
    }

    /** What is playing right now, for the info panel, which asks once a second while it is up. Null when nothing plays. */
    fun info(): PlaybackInfo? {
        if (urls.isEmpty()) return null
        val now = System.currentTimeMillis()
        arrivals.addLast(now to received.get())
        while (arrivals.size > 6) arrivals.removeFirst()
        val (t0, b0) = arrivals.first()
        val megabits = if (now - t0 >= 900) (received.get() - b0) * 8f / (now - t0) / 1000f else 0f
        val video = exo.videoFormat
        val audio = exo.audioFormat
        val url = urls.getOrNull(urlIndex).orEmpty().substringBefore('?').lowercase()
        return PlaybackInfo(
            picture = video?.let(::pictureName),
            hdr = when (video?.colorInfo?.colorTransfer) { C.COLOR_TRANSFER_ST2084 -> "HDR10"; C.COLOR_TRANSFER_HLG -> "HLG"; else -> null },
            frameRate = frameRate,
            pictureDecoder = pictureDecoder.takeIf { video != null },
            softwarePicture = pictureDecoder?.let(::isSoftware) == true,
            sound = audio?.let(::soundName),
            soundLanguage = languageLabel(audio?.language)?.replaceFirstChar { it.uppercase() },
            soundDecoder = soundDecoder.takeIf { audio != null }, passedThrough = audio != null && soundDecoder == null && status == PlayStatus.Playing,
            container = when {
                forceHls || url.endsWith(".m3u8") -> "HLS"
                url.endsWith(".ts") -> "MPEG-TS"
                url.endsWith(".mkv") -> "Matroska"
                url.endsWith(".mp4") || url.endsWith(".m4v") -> "MP4"
                url.endsWith(".avi") -> "AVI"
                else -> null
            },
            megabits = megabits, bufferMs = exo.totalBufferedDuration, dropped = dropped, catchingUp = exo.playbackParameters.speed > 1f,
        )
    }

    /**
     * ExoPlayer's own quick retries are kept for network hiccups (they resume a stream without anyone
     * noticing), but not when the provider answers "no" (403, 404, too many connections): repeating that
     * four times a second only uses up the account's connections. Those go straight to [trouble].
     */
    private class Patience : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val code = (info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            return if (code != null && code in 400..499) C.TIME_UNSET else super.getRetryDelayMsFor(info)
        }
    }

    companion object {
        /** "HEVC 1920×1080", "H.264", "MPEG-2 720×576": a picture format as a viewer could repeat it. */
        fun pictureName(format: Format): String {
            val mime = format.sampleMimeType ?: format.codecs.orEmpty()
            val codec = when {
                "hevc" in mime || mime.startsWith("hvc") || mime.startsWith("hev") -> "HEVC"
                "avc" in mime -> "H.264"
                "av01" in mime -> "AV1"
                "vp9" in mime || mime.startsWith("vp09") -> "VP9"
                "mpeg2" in mime -> "MPEG-2"
                "mp4v" in mime -> "MPEG-4"
                "vvc" in mime -> "VVC"
                else -> mime.substringAfter('/').ifEmpty { "unknown" }
            }
            return if (format.width > 0 && format.height > 0) "$codec ${format.width}×${format.height}" else codec
        }

        /**
         * A track's language as a viewer reads it: its own name for itself ("Français", "English"). Two codes
         * are not languages: broadcasters tag the original version "qaa" and the audio description (a voice
         * describing the picture for blind viewers) "qad". Null when the track doesn't say.
         */
        fun languageLabel(code: String?): String? = when (val tag = code?.lowercase()) {
            null, "", "und" -> null
            ORIGINAL -> tr("Original version")
            DESCRIPTION -> tr("Audio description")
            else -> {
                // ExoPlayer writes a language of a family as family-language ("hbs-hrv": Croatian, of Serbo-Croatian),
                // and Android names only the two-letter codes ("hr"): the language is the second part, made two-letter.
                val parts = tag.split('-')
                val three = parts.getOrNull(1)?.takeIf { it.length == 3 } ?: parts[0]
                val lang = if (three.length == 3) TWO_LETTER[three] ?: three else three
                Locale(lang).getDisplayLanguage(Locale(lang)).takeIf { it.isNotBlank() && it != lang } ?: code
            }
        }

        /** "hrv" → "hr": the three-letter codes of the languages Android knows by two letters. */
        private val TWO_LETTER: Map<String, String> by lazy {
            Locale.getISOLanguages().mapNotNull { two -> runCatching { Locale(two).isO3Language to two }.getOrNull() }.toMap()
        }

        /** "Dolby Digital+ 5.1", "AAC stereo": a sound format as a viewer could repeat it. */
        fun soundName(format: Format): String {
            val mime = format.sampleMimeType.orEmpty()
            val codec = when {
                "eac3" in mime -> "Dolby Digital+"
                "ac3" in mime -> "Dolby Digital"
                "ac4" in mime -> "Dolby AC-4"
                "true-hd" in mime -> "Dolby TrueHD"
                "dts" in mime -> "DTS"
                "mp4a" in mime || "aac" in mime -> "AAC"
                "mpeg-l2" in mime -> "MP2"
                "mpeg" in mime -> "MP3"
                "opus" in mime -> "Opus"
                "vorbis" in mime -> "Vorbis"
                "flac" in mime -> "FLAC"
                "raw" in mime -> "PCM"
                else -> mime.substringAfter('/').ifEmpty { tr("unknown") }
            }
            val layout = when (format.channelCount) { 1 -> tr("mono"); 2 -> tr("stereo"); 6 -> "5.1"; 8 -> "7.1"; else -> if (format.channelCount > 0) tr("%d channels", format.channelCount) else "" }
            return listOf(codec, layout).filter { it.isNotEmpty() }.joinToString(" ")
        }

        /** True for a decoder that runs on the processor (the bundled ones, and Android's own) rather than on the TV's video chip. */
        fun isSoftware(decoder: String): Boolean =
            decoder.startsWith("ffmpeg") || decoder.startsWith("libgav1") || decoder.startsWith("c2.android.") || decoder.startsWith("OMX.google.")

        /** The furthest the sound can be moved from the picture, either way, in milliseconds. */
        const val MAX_SOUND_DELAY = 400

        /** What "close to live" keeps in hand to begin with, in ms. */
        private const val LIVE_CUSHION = 4_000L

        /** How many seconds of readings the low point of what is in hand is taken over: longer than a provider's lumps are apart. */
        private const val LOW_POINT_SECONDS = 12

        private const val ORIGINAL = "qaa"
        private const val DESCRIPTION = "qad"
        private const val TAG = "TunerPlayer"
        private const val OPEN_TIMEOUT = 10_000L
    }
}
