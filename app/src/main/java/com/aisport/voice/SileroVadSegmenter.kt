package com.aisport.voice

import android.content.Context
import com.k2fsa.sherpa.mnn.SileroVadModelConfig
import com.k2fsa.sherpa.mnn.Vad
import com.k2fsa.sherpa.mnn.VadModelConfig

class SileroVadSegmenter private constructor(private val vad: Vad) {
    fun accept(samples: FloatArray): List<FloatArray> {
        vad.acceptWaveform(samples)
        val segments = mutableListOf<FloatArray>()
        while (!vad.empty()) {
            segments += vad.front().samples
            vad.pop()
        }
        return segments
    }

    fun isSpeechDetected(): Boolean = vad.isSpeechDetected()
    fun reset() = vad.reset()
    fun release() = vad.release()

    companion object {
        fun createOrNull(context: Context): SileroVadSegmenter? = runCatching {
            val config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = "silero_vad.onnx",
                    threshold = 0.45f,
                    minSilenceDuration = 0.80f,
                    minSpeechDuration = 0.25f,
                    windowSize = 512,
                    maxSpeechDuration = 8.0f
                ),
                sampleRate = 16_000,
                numThreads = 1,
                provider = "cpu",
                debug = false
            )
            SileroVadSegmenter(Vad(context.assets, config))
        }.onFailure {
            VoiceRuntimeLog.log("silero_init_failed type=${it.javaClass.simpleName} message=${it.message}")
        }.getOrNull()
    }
}
