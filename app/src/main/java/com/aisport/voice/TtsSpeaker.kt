package com.aisport.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class TtsSpeaker(context: Context) {
    companion object { private const val TAG = "SportCoachTts" }

    private var ready = false
    private var nextId = 0
    private var tts: TextToSpeech? = null
    private val completionCallbacks = ConcurrentHashMap<String, () -> Unit>()

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                val language = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                tts?.setSpeechRate(1.05f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) {
                        utteranceId?.let { completionCallbacks.remove(it) }?.invoke()
                    }
                    override fun onError(utteranceId: String?) {
                        utteranceId?.let { completionCallbacks.remove(it) }?.invoke()
                    }
                })
                Log.i(TAG, "ready language=$language")
            } else {
                Log.w(TAG, "initialization failed status=$status")
            }
        }
    }

    fun speak(message: String, onDone: (() -> Unit)? = null) {
        if (!ready || message.isBlank()) {
            onDone?.invoke()
            return
        }
        val id = "coach_${nextId++}"
        if (onDone != null) completionCallbacks[id] = onDone
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    fun stop() = tts?.stop().let { Unit }

    fun release() {
        tts?.stop()
        tts?.shutdown()
        completionCallbacks.clear()
        tts = null
        ready = false
    }
}
