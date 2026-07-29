package com.aisport.ui

import android.content.Context
import org.json.JSONObject
import java.util.Locale

/** Loads UI copy from assets so Kotlin sources stay language-neutral and ASCII-safe. */
class AppLocalizer(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences("app_language", Context.MODE_PRIVATE)

    var languageCode: String = preferences.getString(KEY_LANGUAGE, defaultLanguage()) ?: "en"
        private set

    private var copy: Map<String, String> = load(languageCode)

    fun text(key: String, fallback: String = key): String = copy[key] ?: fallback

    fun format(key: String, vararg values: Any): String =
        String.format(Locale.getDefault(), text(key), *values)

    fun setLanguage(code: String) {
        languageCode = if (code == "zh") "zh" else "en"
        copy = load(languageCode)
        preferences.edit().putString(KEY_LANGUAGE, languageCode).apply()
    }

    private fun load(code: String): Map<String, String> = try {
        val payload = appContext.assets.open("i18n/$code.json")
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val root = JSONObject(payload)
        root.keys().asSequence().associateWith { key -> root.optString(key) }
    } catch (_: Throwable) {
        emptyMap()
    }

    private fun defaultLanguage(): String =
        if (Locale.getDefault().language.equals("zh", ignoreCase = true)) "zh" else "en"

    private companion object {
        const val KEY_LANGUAGE = "language"
    }
}
