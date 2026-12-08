package com.jhaiian.clint.util

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.preference.PreferenceManager
import java.util.Locale

const val PREF_MEASUREMENT_SYSTEM = "measurement_system"
const val MEASUREMENT_SYSTEM_BINARY = "binary"
const val MEASUREMENT_SYSTEM_DECIMAL = "decimal"
const val DEFAULT_MEASUREMENT_SYSTEM = MEASUREMENT_SYSTEM_BINARY

@Volatile
private var decimalUnitsEnabled = false

@Volatile
private var formatEpoch = 0

val measurementSystemEpoch: Int get() = formatEpoch

fun loadMeasurementSystemPreference(context: Context) {
    decimalUnitsEnabled = PreferenceManager.getDefaultSharedPreferences(context)
        .getString(PREF_MEASUREMENT_SYSTEM, DEFAULT_MEASUREMENT_SYSTEM) == MEASUREMENT_SYSTEM_DECIMAL
}

fun setMeasurementSystemDecimal(decimal: Boolean) {
    if (decimalUnitsEnabled != decimal) {
        decimalUnitsEnabled = decimal
        formatEpoch++
    }
}

fun formatFileSize(bytes: Long): String {
    val kb = if (decimalUnitsEnabled) 1000.0 else 1024.0
    val mb = kb * kb
    val gb = mb * kb
    return when {
        bytes >= gb -> String.format(Locale.US, "%.1f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}

@Composable
fun formatUiFileSize(bytes: Long): String =
    formatUiBytes(bytes, LocalResources.current.configuration.locales[0], fractionDigits = 1)

fun formatUiFileSize(context: Context, bytes: Long): String =
    formatUiBytes(bytes, LocaleHelper.resolveEffectiveLocale(context), fractionDigits = 1)

fun formatStorageBytes(context: Context, bytes: Long): String =
    formatUiBytes(bytes, LocaleHelper.resolveEffectiveLocale(context), fractionDigits = 2)

private fun formatUiBytes(bytes: Long, locale: Locale, fractionDigits: Int): String {
    val kb = if (decimalUnitsEnabled) 1000.0 else 1024.0
    val mb = kb * kb
    val gb = mb * kb
    val kiloByteLabel = if (locale.language == LocaleHelper.LANGUAGE_POLISH) "kB" else "KB"
    return when {
        bytes >= gb -> String.format(locale, "%,.${fractionDigits}f GB", bytes / gb)
        bytes >= mb -> String.format(locale, "%,.${fractionDigits}f MB", bytes / mb)
        bytes >= kb -> String.format(locale, "%,.${fractionDigits}f %s", bytes / kb, kiloByteLabel)
        else -> String.format(locale, "%,d B", bytes)
    }
}
