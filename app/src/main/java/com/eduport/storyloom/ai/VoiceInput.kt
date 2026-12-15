package com.eduport.storyloom.ai

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import io.aatricks.llmedge.speech.stt.Whisper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/**
 * Offline speech-to-text: records the microphone (16 kHz mono) and transcribes with Whisper
 * (whisper.cpp via llmedge). Stops by itself after a pause in speech, or when [stopRequested].
 */
class VoiceInput {

    private var whisper: Whisper? = null
    private var loadedPath: String? = null
    private val lock = Mutex()

    @Volatile var stopRequested = false

    suspend fun load(model: File) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (whisper != null && loadedPath == model.absolutePath) return@withLock
            runCatching { whisper?.close() }
            whisper = Whisper.load(model.absolutePath, useGpu = false)
            loadedPath = model.absolutePath
        }
    }

    /**
     * Records until ~1.4 s of silence after speech (or [maxSeconds]); returns the audio, or null if
     * nothing was said. [onLevel] gets a 0..1 loudness value for the on-screen meter.
     */
    @SuppressLint("MissingPermission") // checked by the UI before calling
    suspend fun record(
        maxSeconds: Int = 30, onLevel: (Float) -> Unit = {},
        /** Called every ~2.5 s with the audio so far, for live text while talking. */
        onSnapshot: ((FloatArray) -> Unit)? = null,
        /** Manual dictation waits longer before treating a pause as "finished". */
        silenceMs: Int = 1400,
    ): FloatArray? = withContext(Dispatchers.IO) {
        stopRequested = false
        val rate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, rate))
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); error("Microphone not available") }
        val out = ArrayList<Short>(rate * 10)
        val chunk = ShortArray(rate / 10) // 100 ms
        var heardSpeech = false
        var silentMs = 0
        var noiseFloor = 0.004f
        try {
            rec.startRecording()
            var elapsed = 0
            while (coroutineContext.isActive && !stopRequested && elapsed < maxSeconds * 1000) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n <= 0) continue
                var sum = 0.0
                for (i in 0 until n) { val v = chunk[i] / 32768f; sum += v * v; out.add(chunk[i]) }
                val rms = sqrt(sum / n).toFloat()
                onLevel((rms * 12f).coerceIn(0f, 1f))
                elapsed += n * 1000 / rate
                // Simple voice activity detection: speech is clearly louder than the room.
                if (elapsed < 400) noiseFloor = maxOf(noiseFloor, rms * 0.9f)
                val speaking = rms > maxOf(0.012f, noiseFloor * 2.5f)
                if (speaking) { heardSpeech = true; silentMs = 0 } else if (heardSpeech) silentMs += 100
                if (heardSpeech && silentMs >= silenceMs) break
                if (onSnapshot != null && heardSpeech && elapsed % 2500 < 100 && out.size > 16_000) {
                    onSnapshot(FloatArray(out.size) { out[it] / 32768f })
                }
                if (!heardSpeech && elapsed > 8000) break // nobody spoke
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
            onLevel(0f)
        }
        if (!heardSpeech && !stopRequested) return@withContext null
        FloatArray(out.size) { out[it] / 32768f }
    }

    suspend fun transcribe(audio: FloatArray): String = withContext(Dispatchers.Default) {
        lock.withLock {
            val w = whisper ?: error("Voice model not loaded")
            w.transcribe(audio, Whisper.TranscribeParams(nThreads = 4, language = "en"))
                .joinToString(" ") { it.text.trim() }
                .replace(Regex("\\[[^\\]]*\\]|\\([^)]*\\)"), "") // drop [BLANK_AUDIO], (music) etc.
                .replace(Regex("\\s+"), " ")
                .trim()
        }
    }

    fun close() {
        runCatching { whisper?.close() }
        whisper = null
        loadedPath = null
    }
}
