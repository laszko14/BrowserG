package com.jhaiian.clint.util

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import androidx.preference.PreferenceManager
import java.util.Locale

object LocaleHelper {
    const val PREF_APP_LANGUAGE = "app_language"
    const val LANGUAGE_SYSTEM = "system"
    const val LANGUAGE_ENGLISH = "en"
    const val LANGUAGE_ARABIC = "ar"
    const val LANGUAGE_CHINESE_SIMPLIFIED = "zh-CN"
    const val LANGUAGE_FRENCH = "fr"
    const val LANGUAGE_GERMAN = "de"
    const val LANGUAGE_FILIPINO = "fil"
    const val LANGUAGE_HINDI = "hi"
    const val LANGUAGE_INDONESIAN = "in"
    const val LANGUAGE_POLISH = "pl"
    const val LANGUAGE_PORTUGUESE_BRAZIL = "pt-BR"
    const val LANGUAGE_RUSSIAN = "ru"
    const val LANGUAGE_SPANISH = "es"
    const val LANGUAGE_VIETNAMESE = "vi"
    const val BASE_LANGUAGE_TAG = LANGUAGE_ENGLISH

    private val LEGACY_LANGUAGE_TAGS = listOf(
        LANGUAGE_ENGLISH,
        LANGUAGE_ARABIC,
        LANGUAGE_CHINESE_SIMPLIFIED,
        LANGUAGE_FILIPINO,
        LANGUAGE_FRENCH,
        LANGUAGE_GERMAN,
        LANGUAGE_HINDI,
        LANGUAGE_INDONESIAN,
        LANGUAGE_PORTUGUESE_BRAZIL,
        LANGUAGE_RUSSIAN,
        LANGUAGE_SPANISH,
        LANGUAGE_VIETNAMESE
    )

    private val supportedLanguageTags = LEGACY_LANGUAGE_TAGS + LANGUAGE_POLISH

    fun selectedLanguage(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getString(PREF_APP_LANGUAGE, LANGUAGE_SYSTEM) ?: LANGUAGE_SYSTEM

    fun wrapContext(context: Context): Context {
        val config = Configuration()
        config.setLocale(resolveEffectiveLocale(context))
        return context.createConfigurationContext(config)
    }

    fun resolveEffectiveLocale(context: Context): Locale =
        resolveLocale(selectedLanguage(context), supportedLanguageTags)

    fun resolveLegacyLocale(context: Context): Locale =
        resolveLocale(runCatching { readLegacyPolicy(context) }.getOrNull() ?: selectedLanguage(context), LEGACY_LANGUAGE_TAGS)

    @Synchronized
    fun saveUiLanguage(context: Context, language: String): Boolean {
        if (language != LANGUAGE_SYSTEM && language !in supportedLanguageTags) return false
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val previous = prefs.getString(PREF_APP_LANGUAGE, null)
        if ((previous ?: LANGUAGE_SYSTEM) == language) return true

        if (!preserveLegacyPolicy(context)) return false

        if (prefs.edit().putString(PREF_APP_LANGUAGE, language).commit()) return true
        // SharedPreferences updates its in-memory map even when persistence fails.
        prefs.edit().putString(PREF_APP_LANGUAGE, previous).commit()
        return false
    }

    @Synchronized
    fun preserveLegacyPolicy(context: Context): Boolean {
        try {
            if (readLegacyPolicy(context) == null) {
                val policy = selectedLanguage(context).takeIf { it in LEGACY_LANGUAGE_TAGS } ?: LANGUAGE_SYSTEM
                val file = legacyPolicyFile(context)
                val stream = file.startWrite()
                try {
                    stream.write(policy.toByteArray(Charsets.UTF_8))
                    file.finishWrite(stream)
                } catch (failure: IOException) {
                    file.failWrite(stream)
                    return false
                }
                if (readLegacyPolicy(context) != policy) return false
            }
        } catch (_: IOException) {
            return false
        }

        return true
    }

    private fun legacyPolicyFile(context: Context) =
        AtomicFile(File(context.noBackupFilesDir, "browser_locale_policy_v1"))

    private fun readLegacyPolicy(context: Context): String? = try {
        legacyPolicyFile(context).openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
            .takeIf { it == LANGUAGE_SYSTEM || it in LEGACY_LANGUAGE_TAGS }
    } catch (_: FileNotFoundException) {
        null
    }

    private fun resolveLocale(tag: String, supported: List<String>): Locale {
        if (tag in supported) return Locale.forLanguageTag(tag)
        val system = Resources.getSystem().configuration.locales[0]
        return when (system.language) {
            "tl" -> Locale.forLanguageTag(LANGUAGE_FILIPINO)
            "id" -> Locale.forLanguageTag(LANGUAGE_INDONESIAN)
            "pt" -> Locale.forLanguageTag(LANGUAGE_PORTUGUESE_BRAZIL)
            "zh" -> Locale.forLanguageTag(if (isTraditionalChinese(system)) BASE_LANGUAGE_TAG else LANGUAGE_CHINESE_SIMPLIFIED)
            in supported -> system
            else -> Locale.forLanguageTag(BASE_LANGUAGE_TAG)
        }
    }

    private fun isTraditionalChinese(locale: Locale): Boolean {
        if (locale.script.isNotEmpty()) return locale.script == "Hant"
        return locale.country in setOf("TW", "HK", "MO")
    }
}
