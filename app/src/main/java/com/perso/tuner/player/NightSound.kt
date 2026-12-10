package com.perso.tuner.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.tanh

/**
 * Sound for watching late or on a TV's own speakers: voices lifted, bangs held down. A film's 5.1 track
 * keeps its dialogue in the centre channel, far below its effects; and from one channel to the next the
 * level jumps. This narrows the gap: the centre channel is raised against the others, then everything
 * goes through a compressor (what is loud is turned down three to one above a threshold, the whole is
 * turned up again) and a soft ceiling.
 *
 * It sits in the player's audio chain for good and passes the sound through untouched while [on] is
 * false, so that it can be switched while something plays.
 */
@OptIn(UnstableApi::class)
class NightSound : BaseAudioProcessor() {
    @Volatile
    var on = false

    private var channels = 2
    private var attack = 0f
    private var release = 0f
    private var envelope = 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        // Only the usual 16-bit sound is handled; anything else goes by untouched.
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        channels = inputAudioFormat.channelCount
        // The level is followed fast on the way up (2 ms: a bang is caught) and slowly on the way down
        // (a quarter of a second: speech doesn't pump).
        attack = 1f - exp(-1f / (0.002f * inputAudioFormat.sampleRate))
        release = 1f - exp(-1f / (0.25f * inputAudioFormat.sampleRate))
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        // The chain also calls with nothing to give (while it drains): the empty buffer it hands over then is
        // the very one an output of no size would be, and a buffer can't be copied into itself.
        if (!inputBuffer.hasRemaining()) return
        val out = replaceOutputBuffer(inputBuffer.remaining())
        if (!on) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val frame = FloatArray(channels)
        val surround = channels >= 6
        while (inputBuffer.remaining() >= 2 * channels) {
            var peak = 0f
            for (c in 0 until channels) {
                var s = inputBuffer.short / 32768f
                // 5.1 and 7.1 come as left, right, centre, bass, then the surrounds: the centre is the dialogue.
                if (surround) s *= if (c == 2) CENTRE else if (c == 3) BASS else OTHERS
                frame[c] = s
                peak = max(peak, abs(s))
            }
            envelope += (peak - envelope) * if (peak > envelope) attack else release
            val gain = gainFor(envelope)
            for (c in 0 until channels) out.putShort((ceiling(frame[c] * gain) * 32767f).toInt().toShort())
        }
        // A buffer never ends in the middle of a frame; should one, the odd bytes are dropped with it.
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    override fun onFlush() { envelope = 0f }

    companion object {
        private const val CENTRE = 1.41f // +3 dB
        private const val OTHERS = 0.84f // -1.5 dB
        private const val BASS = 0.7f // -3 dB: what wakes the neighbours
        private const val THRESHOLD = 0.063f // -24 dB
        private const val MAKE_UP = 2.8f // +9 dB

        /**
         * How much to turn the sound up or down when its level is [level] (0 to 1): quiet passages get the
         * full lift, and above the threshold every 3 dB more in gives 1 dB more out.
         */
        fun gainFor(level: Float): Float =
            if (level <= THRESHOLD) MAKE_UP else MAKE_UP * cbrt((THRESHOLD / level) * (THRESHOLD / level))

        /** Rounds off what would still go over full scale (the level follower takes 2 ms to react to a bang) instead of clipping it. */
        fun ceiling(sample: Float): Float {
            val a = abs(sample)
            if (a <= 0.9f) return sample
            val soft = 0.9f + 0.1f * tanh((a - 0.9f) / 0.1f)
            return if (sample < 0) -soft else soft
        }
    }
}
