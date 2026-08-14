package com.aisport.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class TtsSpeaker(context: Context) {
    companion object {
        private const val TAG = "SportCoachTts"
        // 看门狗：OEM TTS 引擎（如 vivo aiservice）在播报被 QUEUE_FLUSH/stop 打断或
        // 自身异常时可能不发 onDone/onError，完成回调丢失会导致拾音监听永不恢复。
        // 超时后主动兜底触发回调（重复调用方内部有 running 判重，安全）。
        private const val WATCHDOG_BASE_MS = 10_000L
        private const val WATCHDOG_MS_PER_CHAR = 300L
    }

    private var ready = false
    private var nextId = 0
    private var tts: TextToSpeech? = null
    // 当前播报的 utterance id：speak() 时立即置位，供调用方判断“是否正在播报”，
    // 避免低优先级提示用 QUEUE_FLUSH 打断高优先级问答。引擎回调线程写入，volatile 保证可见性。
    @Volatile private var activeUtteranceId: String? = null
    private val completionCallbacks = ConcurrentHashMap<String, () -> Unit>()
    private val watchdogs = ConcurrentHashMap<String, Runnable>()
    private val handler = Handler(Looper.getMainLooper())

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                val language = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                tts?.setSpeechRate(1.05f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        utteranceId?.let { VoiceRuntimeLog.log("tts_start id=$it") }
                    }
                    override fun onDone(utteranceId: String?) {
                        utteranceId?.let { VoiceRuntimeLog.log("tts_done id=$it") }
                        if (utteranceId != null && activeUtteranceId == utteranceId) activeUtteranceId = null
                        fireCompletion(utteranceId)
                    }
                    override fun onError(utteranceId: String?) {
                        utteranceId?.let { VoiceRuntimeLog.log("tts_error id=$it") }
                        if (utteranceId != null && activeUtteranceId == utteranceId) activeUtteranceId = null
                        fireCompletion(utteranceId)
                    }
                    // 被 QUEUE_FLUSH / stop() 打断时部分引擎只走 onStop 不走 onDone。
                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        utteranceId?.let {
                            VoiceRuntimeLog.log("tts_stopped id=$it interrupted=$interrupted")
                        }
                        // 只清除自己：旧播报迟到的 onStop 不得抹掉新播报的活跃标记，
                        // 否则新播报会失去打断保护。
                        if (utteranceId != null && activeUtteranceId == utteranceId) activeUtteranceId = null
                        fireCompletion(utteranceId)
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
        activeUtteranceId = id
        if (onDone != null) {
            completionCallbacks[id] = onDone
            val timeout = WATCHDOG_BASE_MS + message.length * WATCHDOG_MS_PER_CHAR
            val watchdog = Runnable {
                val current = activeUtteranceId
                if (current != null && current != id) {
                    // 已被新播报顶替：拾音恢复交给新播报的回调/看门狗，
                    // 这里若触发回调会 stop() 掉正在播的新内容。
                    watchdogs.remove(id)
                    completionCallbacks.remove(id)
                    VoiceRuntimeLog.log("tts_watchdog_suppressed id=$id superseded_by=$current")
                    return@Runnable
                }
                if (completionCallbacks.remove(id) != null) {
                    Log.w(TAG, "watchdog fired id=$id (engine lost completion callback)")
                    VoiceRuntimeLog.log("tts_watchdog id=$id timeout_ms=$timeout")
                    onDone.invoke()
                }
            }
            watchdogs[id] = watchdog
            handler.postDelayed(watchdog, timeout)
        }
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    /** 是否有播报已提交且尚未结束（含尚未收到 onStart 的排队间隙）。 */
    fun isSpeaking(): Boolean = activeUtteranceId != null

    // 回调只触发一次：正常完成 / 出错 / 被打断 / 看门狗超时，谁先到谁生效。
    // 被打断的旧播报（已被更新的 speak 顶替）不再触发回调：否则它的
    // “播完恢复拾音”逻辑会在新播报刚开始时调用 stop() 把新播报也杀掉，
    // 形成连环打断。新播报自己的回调/看门狗仍会兼顾拾音恢复。
    private fun fireCompletion(utteranceId: String?) {
        utteranceId ?: return
        watchdogs.remove(utteranceId)?.let { handler.removeCallbacks(it) }
        val superseded = activeUtteranceId != null && activeUtteranceId != utteranceId
        if (!superseded) activeUtteranceId = null
        val callback = completionCallbacks.remove(utteranceId) ?: return
        if (superseded) {
            VoiceRuntimeLog.log("tts_completion_suppressed id=$utteranceId superseded_by=$activeUtteranceId")
            return
        }
        callback.invoke()
    }

    fun stop() {
        activeUtteranceId = null
        tts?.stop()
    }

    fun release() {
        tts?.stop()
        tts?.shutdown()
        watchdogs.values.forEach { handler.removeCallbacks(it) }
        watchdogs.clear()
        completionCallbacks.clear()
        tts = null
        ready = false
    }
}

