package com.jhaiian.clint.util

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import com.jhaiian.clint.R

fun formatUiDateTime(context: Context, millis: Long, includeYear: Boolean = true): String {
    val locale = LocaleHelper.resolveEffectiveLocale(context)
    val date = if (includeYear) "yMMMd" else "MMMd"
    val time = if (DateFormat.is24HourFormat(context)) "Hm" else "hm"
    return SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, date + time), locale)
        .format(Date(millis))
}

fun formatRelativeTimestamp(context: Context, millis: Long): String {
    val localized = LocaleHelper.wrapContext(context)
    val locale = localized.resources.configuration.locales[0]
    val itemCal = Calendar.getInstance().apply { timeInMillis = millis }
    val now = Calendar.getInstance()
    val yesterday = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }

    fun sameDay(first: Calendar, second: Calendar): Boolean =
        first.get(Calendar.YEAR) == second.get(Calendar.YEAR) &&
            first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR)

    val time = if (DateFormat.is24HourFormat(localized)) "Hm" else "hm"
    val timePart = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, time), locale).format(itemCal.time)
    return when {
        sameDay(itemCal, now) -> timePart
        sameDay(itemCal, yesterday) -> localized.getString(R.string.relative_timestamp_yesterday, timePart)
        else -> formatUiDateTime(localized, millis, itemCal.get(Calendar.YEAR) != now.get(Calendar.YEAR))
    }
}
