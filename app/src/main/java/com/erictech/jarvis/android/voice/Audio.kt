package com.erictech.jarvis.android.voice

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import java.util.concurrent.LinkedBlockingQueue

/** Microphone as 16 kHz 16-bit mono PCM in 100 ms chunks (what Gemini Live takes). Echo cancellation when the phone has it. */
class MicStreamer(private val onChunk: (ByteArray) -> Unit, private val onFail: (String) -> Unit) {
    @Volatile private var running = false
    private var thread: Thread? = null

    @SuppressLint("MissingPermission") // the caller checks RECORD_AUDIO first
    fun start() {
        if (running) return
        val rate = 16000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) { onFail("This phone can't record 16 kHz audio."); return }
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 6400))
        } catch (e: Exception) { onFail("Couldn't open the microphone: ${e.message}"); return }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); onFail("The microphone is busy or blocked."); return }
        if (AcousticEchoCanceler.isAvailable()) try { AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true } catch (e: Exception) {}
        if (NoiseSuppressor.isAvailable()) try { NoiseSuppressor.create(rec.audioSessionId)?.enabled = true } catch (e: Exception) {}
        running = true
        thread = Thread {
            val buf = ByteArray(3200)
            try {
                rec.startRecording()
                while (running) {
                    var got = 0
                    while (got < buf.size && running) {
                        val n = rec.read(buf, got, buf.size - got)
                        if (n < 0) { onFail("The microphone stopped (code $n)."); running = false; break }
                        got += n
                    }
                    if (running && got == buf.size) onChunk(buf.copyOf())
                }
            } catch (e: Exception) {
                onFail("Microphone error: ${e.message}")
            } finally {
                try { rec.stop() } catch (e: Exception) {}
                rec.release()
            }
        }.also { it.isDaemon = true; it.name = "jarvis-mic"; it.start() }
    }

    fun stop() { running = false }
}

/**
 * Plays Gemini's 24 kHz PCM voice. [flush] drops what is queued, instantly (the user cut in).
 *
 * Playback goes through the *media* path (USAGE_MEDIA / loudspeaker), not the voice-call path — the voice-call
 * stream (USAGE_VOICE_COMMUNICATION) is capped quiet and often lands in the earpiece, which is why Live used to
 * sound inaudible. On top of that, `volume` can be pushed past the AudioTrack.setVolume() ceiling of 1.0 with
 * `boost`, a software gain applied to every 16-bit sample, so the voice can be made extremely loud.
 */
class PcmPlayer(
    private val rate: Int = 24000,
    private val volume: () -> Float = { 1f },
    private val boost: () -> Float = { 1f },
) {
    private val queue = LinkedBlockingQueue<ByteArray>()
    private var track: AudioTrack? = null
    @Volatile private var running = false
    private var thread: Thread? = null
    private var lastVolume = -1f

    fun start() {
        if (running) return
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min, 9600))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        running = true
        applyVolume(t)
        t.play()
        thread = Thread {
            while (running) {
                val chunk = try { queue.take() } catch (e: InterruptedException) { break }
                if (chunk.isEmpty()) continue
                applyVolume(t)
                val out = amplify(chunk, boost())
                try { t.write(out, 0, out.size) } catch (e: Exception) { break }
            }
        }.also { it.isDaemon = true; it.name = "jarvis-play"; it.start() }
    }

    /** Pushes the configured voice volume onto the track, only when it actually changed. */
    private fun applyVolume(t: AudioTrack) {
        val v = volume().coerceIn(0f, 1f)
        if (v != lastVolume) { try { t.setVolume(v) } catch (e: Exception) {}; lastVolume = v }
    }

    /**
     * Software gain for 16-bit little-endian mono PCM, with a soft knee so extreme boost stays loud without the
     * harsh crackle of a hard clip. gain <= 1.0 returns the buffer untouched.
     */
    private fun amplify(pcm: ByteArray, gain: Float): ByteArray {
        if (gain <= 1.001f) return pcm
        val threshold = 24576f        // ~0.75 full scale: leave headroom before the limiter
        val out = ByteArray(pcm.size)
        var i = 0
        while (i + 1 < pcm.size) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()   // already sign-extended
            val s = ((hi shl 8) or lo).toFloat() * gain
            val v = when {
                s > threshold -> threshold + (32767f - threshold) * (s - threshold) / (s - threshold + 8192f)
                s < -threshold -> -threshold - (32768f - threshold) * (-s - threshold) / (-s - threshold + 8192f)
                else -> s
            }.toInt().coerceIn(-32768, 32767)
            out[i] = (v and 0xFF).toByte()
            out[i + 1] = ((v shr 8) and 0xFF).toByte()
            i += 2
        }
        return out
    }

    fun play(pcm: ByteArray) { if (running) queue.offer(pcm) }

    fun flush() {
        queue.clear()
        val t = track ?: return
        try { t.pause(); t.flush(); t.play() } catch (e: Exception) {}
    }

    fun stop() {
        running = false
        queue.clear(); queue.offer(ByteArray(0))
        try { track?.stop() } catch (e: Exception) {}
        try { track?.release() } catch (e: Exception) {}
        track = null
    }
}
