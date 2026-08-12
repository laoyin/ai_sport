package com.aisport.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlin.math.abs
import kotlin.math.max

/** Voice activity based, hands-free command capture for workouts. */
class HandsFreeVoiceMonitor(
    private val context: Context,
    private val decoderProvider: () -> AsrDecoder,
    private val onResult: (String) -> Unit
) {
    companion object {
        private const val TAG = "HandsFreeVoice"
        private const val SAMPLE_RATE = 16_000
        private const val MIN_SPEECH_THRESHOLD = 220
        private const val NOISE_CALIBRATION_CHUNKS = 10
        private const val END_SILENCE_MS = 800
        private const val MIN_SPEECH_MS = 450
        private const val MAX_SPEECH_MS = 8_000

        // The bundled sherpa JNI and the app pose runtime currently use incompatible
        // MNN thread-pool builds. Running Silero alongside pose inference can SIGSEGV.
        private const val SILERO_VAD_ENABLED = false
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    @Volatile private var capturingSpeech = false
    private var worker: Thread? = null
    private var silero: SileroVadSegmenter? = null

    fun isRunning(): Boolean = running
    fun isCapturingSpeech(): Boolean = capturingSpeech

    @SuppressLint("MissingPermission")
    fun start() {
        if (running || !decoderProvider().isReady()) {
            VoiceRuntimeLog.log("monitor_start_skipped running=$running decoder_ready=${decoderProvider().isReady()}")
            return
        }
        running = true
        if (SILERO_VAD_ENABLED && silero == null) {
            silero = SileroVadSegmenter.createOrNull(context)
        }
        silero?.reset()
        if (!SILERO_VAD_ENABLED) {
            VoiceRuntimeLog.log("silero_disabled reason=incompatible_concurrent_mnn_runtime")
        }
        VoiceRuntimeLog.log(
            "monitor_start vad=${if (silero != null) "silero" else "adaptive_energy"} " +
                "adaptive_threshold_min=$MIN_SPEECH_THRESHOLD"
        )
        worker = Thread {
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val chunkSize = max(minBuffer, SAMPLE_RATE / 10)
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                chunkSize * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                VoiceRuntimeLog.log("audio_record_init_failed")
                running = false
                recorder.release()
                return@Thread
            }
            val chunk = ShortArray(chunkSize)
            val speech = ArrayList<ShortArray>()
            var speechSamples = 0
            var silentSamples = 0
            var active = false
            var noiseFloor = 0f
            var calibrationChunks = 0
            recorder.startRecording()
            try {
                while (running) {
                    val count = recorder.read(chunk, 0, chunk.size)
                    if (count <= 0) continue
                    val sileroVad = silero
                    if (sileroVad != null) {
                        val input = FloatArray(count) { index -> chunk[index] / 32768f }
                        val wasCapturing = capturingSpeech
                        val segments = sileroVad.accept(input)
                        capturingSpeech = sileroVad.isSpeechDetected()
                        if (!wasCapturing && capturingSpeech) VoiceRuntimeLog.log("silero_speech_start")
                        segments.forEach { segment ->
                            VoiceRuntimeLog.log("silero_segment samples=${segment.size} duration_ms=${segment.size * 1000 / SAMPLE_RATE}")
                            decodeSamples(segment)
                        }
                        continue
                    }
                    val level = chunk.take(count).sumOf { abs(it.toInt()) }.toLong() / count
                    if (calibrationChunks < NOISE_CALIBRATION_CHUNKS) {
                        noiseFloor = (noiseFloor * calibrationChunks + level) / (calibrationChunks + 1)
                        calibrationChunks += 1
                        if (calibrationChunks == NOISE_CALIBRATION_CHUNKS) {
                            VoiceRuntimeLog.log("vad_calibrated noise_floor=${noiseFloor.toInt()}")
                        }
                        continue
                    }
                    val threshold = max(MIN_SPEECH_THRESHOLD.toFloat(), noiseFloor * 2.0f).toLong()
                    if (level >= threshold) {
                        if (!active) VoiceRuntimeLog.log("vad_speech_start level=$level threshold=$threshold")
                        active = true
                        capturingSpeech = true
                        silentSamples = 0
                    } else if (active) {
                        silentSamples += count
                    } else {
                        noiseFloor = noiseFloor * 0.98f + level * 0.02f
                    }
                    if (active) {
                        speech += chunk.copyOf(count)
                        speechSamples += count
                    }
                    val silenceEnded = silentSamples >= SAMPLE_RATE * END_SILENCE_MS / 1000
                    val reachedLimit = speechSamples >= SAMPLE_RATE * MAX_SPEECH_MS / 1000
                    if (active && (silenceEnded || reachedLimit)) {
                        val voicedSamples = speechSamples - silentSamples
                        VoiceRuntimeLog.log(
                            "vad_speech_end total_ms=${speechSamples * 1000 / SAMPLE_RATE} " +
                                "voiced_ms=${voicedSamples * 1000 / SAMPLE_RATE} silence_ended=$silenceEnded"
                        )
                        if (voicedSamples >= SAMPLE_RATE * MIN_SPEECH_MS / 1000) {
                            decode(speech, speechSamples)
                        } else {
                            VoiceRuntimeLog.log("vad_segment_discarded reason=too_short voiced_ms=${voicedSamples * 1000 / SAMPLE_RATE}")
                        }
                        speech.clear()
                        speechSamples = 0
                        silentSamples = 0
                        active = false
                        capturingSpeech = false
                    }
                }
            } finally {
                runCatching { recorder.stop() }
                recorder.release()
            }
        }.also { it.name = "sport-voice-monitor"; it.start() }
    }

    fun stop(reason: String = "external") {
        VoiceRuntimeLog.log("monitor_stop reason=$reason capturing_speech=$capturingSpeech")
        running = false
        capturingSpeech = false
    }

    private fun decode(chunks: List<ShortArray>, total: Int) {
        val samples = FloatArray(total)
        var index = 0
        chunks.forEach { values -> values.forEach { samples[index++] = it / 32768f } }
        decodeSamples(samples)
    }

    private fun decodeSamples(rawSamples: FloatArray) {
        val tailPadding = SAMPLE_RATE * 400 / 1000
        val samples = rawSamples.copyOf(rawSamples.size + tailPadding)
        val recognized = runCatching { decoderProvider().decode(samples, SAMPLE_RATE) }
            .onFailure {
                Log.e(TAG, "decode failed", it)
                VoiceRuntimeLog.log("asr_decode_failed type=${it.javaClass.simpleName} message=${it.message}")
            }
            .getOrDefault("")
            .trim()
        VoiceRuntimeLog.log("asr_result length=${recognized.length} text=$recognized")
        if (recognized.isNotBlank()) mainHandler.post { onResult(recognized) }
    }
}
