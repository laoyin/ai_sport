package com.aisport.voice

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object VoiceRuntimeLog {
    private val lock = Any()
    private var file: File? = null
    private val session = StringBuilder()

    fun initialize(context: Context) {
        synchronized(lock) {
            val root = File(context.getExternalFilesDir(null) ?: context.filesDir, "labels").apply { mkdirs() }
            file = File(root, "voice_runtime.log")
        }
    }

    fun beginSession() {
        synchronized(lock) {
            session.clear()
            file?.writeText("", Charsets.UTF_8)
            appendLocked("voice_session_start")
        }
    }

    fun log(message: String) {
        synchronized(lock) { appendLocked(message) }
    }

    fun sessionText(): String = synchronized(lock) { session.toString() }

    fun path(): String = synchronized(lock) { file?.absolutePath.orEmpty() }

    private fun appendLocked(message: String) {
        val wallTime = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val line = "$wallTime elapsed=${SystemClock.elapsedRealtime()} $message\n"
        session.append(line)
        runCatching { file?.appendText(line, Charsets.UTF_8) }
    }
}
