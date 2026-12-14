package com.perso.tuner.player

import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import java.io.File
import java.nio.ByteBuffer

/*
 * What the picture costs while it is only the small window over the menus.
 *
 * Measured on a TCL Google TV (four cores) going through the films with a 50-pictures-a-second channel in the
 * corner: decoding, sound and putting every picture on screen took about two of the four cores, against
 * none with the window off, and the player's threads, which ask for a higher rank than the menus, won every
 * contest for a core. The menus' drawing threads spent 1.6 s of every 7 waiting for one, and keys answered
 * late. While the window is small, the menus come first and the window shows at most about 30 pictures a
 * second, which nobody can tell apart at that size.
 */

/** The platform's video renderer, able to leave out every other picture of a 50 or 60 a second stream while [thin] is on. */
@OptIn(UnstableApi::class)
internal class ThinningVideoRenderer(builder: Builder) : MediaCodecVideoRenderer(builder) {
    @Volatile var thin = false

    /** When the last picture put on screen was due, in the stream's time. */
    private var lastShownUs = C.TIME_UNSET

    override fun processOutputBuffer(
        positionUs: Long, elapsedRealtimeUs: Long, codec: MediaCodecAdapter?, buffer: ByteBuffer?, bufferIndex: Int, bufferFlags: Int,
        sampleCount: Int, bufferPresentationTimeUs: Long, isDecodeOnlyBuffer: Boolean, isLastBuffer: Boolean, format: Format,
    ): Boolean {
        // Decoded all the same (the next pictures are built from it), only not shown.
        if (thin && codec != null && !isDecodeOnlyBuffer && !isLastBuffer && lastShownUs != C.TIME_UNSET &&
            bufferPresentationTimeUs > lastShownUs && bufferPresentationTimeUs - lastShownUs < MIN_GAP_US
        ) {
            skipOutputBuffer(codec, bufferIndex, bufferPresentationTimeUs)
            return true
        }
        val shown = decoderCounters.renderedOutputBufferCount
        return super.processOutputBuffer(positionUs, elapsedRealtimeUs, codec, buffer, bufferIndex, bufferFlags, sampleCount, bufferPresentationTimeUs, isDecodeOnlyBuffer, isLastBuffer, format)
            .also { if (decoderCounters.renderedOutputBufferCount != shown) lastShownUs = bufferPresentationTimeUs }
    }

    override fun onPositionReset(positionUs: Long, joining: Boolean) {
        lastShownUs = C.TIME_UNSET
        super.onPositionReset(positionUs, joining)
    }

    private companion object {
        /** 30 ms: 50 and 60 a second become 25 and 30; 25 and 30 a second are left whole. */
        const val MIN_GAP_US = 30_000L
    }
}

/**
 * Puts the player's threads below the menus' and back. Decoding and sound ask for a high rank, right while
 * the picture is the whole screen; behind the small window it only made the menus wait. Threads that appear
 * later (a decoder opened again) are caught by calling [lower] again; [restore] gives each its old rank back.
 */
internal class PlayerRanks {
    private val was = HashMap<Int, Pair<String, Int>>()

    @Synchronized
    fun lower() {
        val tasks = File("/proc/self/task").listFiles() ?: return
        for (dir in tasks) {
            val tid = dir.name.toIntOrNull() ?: continue
            val name = nameOf(tid) ?: continue
            if (THREADS.none { name.startsWith(it) }) continue
            val rank = runCatching { Process.getThreadPriority(tid) }.getOrNull() ?: continue
            if (rank >= YIELDED) continue
            if (runCatching { Process.setThreadPriority(tid, YIELDED) }.isSuccess) was.putIfAbsent(tid, name to rank)
        }
    }

    @Synchronized
    fun restore() {
        for ((tid, old) in was) if (nameOf(tid) == old.first) runCatching { Process.setThreadPriority(tid, old.second) }
        was.clear()
    }

    private fun nameOf(tid: Int) = runCatching { File("/proc/self/task/$tid/comm").readText().trim() }.getOrNull()

    private companion object {
        /** The playback loop, the decoders' own loops and ExoPlayer's queueing threads (names cut at 15 characters). */
        val THREADS = listOf("ExoPlayer:Playb", "ExoPlayer:Media", "MediaCodec_loop", "CodecLooper")

        /** An ordinary thread's rank; the menus draw at -10 (display) and above. */
        const val YIELDED = Process.THREAD_PRIORITY_DEFAULT
    }
}
