package com.aisport.voice

/**
 * Offline speech-to-text decoder. Kept as an interface so the app compiles and plays
 * (typed input) WITHOUT the Sherpa-ONNX libraries present. Wire a real implementation
 * backed by Sherpa-ONNX OfflineRecognizer per docs/语音接入指南.md, then assign it via
 * GameController.asrDecoder.
 */
interface AsrDecoder {
    /** True once the model is loaded and decoding is possible. */
    fun isReady(): Boolean

    /**
     * Decode mono PCM float samples in [-1, 1] at [sampleRate] Hz into recognized text.
     * Called on a background (recorder) thread. Return "" if nothing recognized.
     */
    fun decode(samples: FloatArray, sampleRate: Int): String

    fun release() {}
}

/** Default no-op decoder: voice input is unavailable until a real decoder is wired in. */
object UnavailableDecoder : AsrDecoder {
    override fun isReady(): Boolean = false
    override fun decode(samples: FloatArray, sampleRate: Int): String = ""
}
