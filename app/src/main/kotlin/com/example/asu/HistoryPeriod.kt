package com.example.asu

import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

internal fun historyPeriod(period: String, zone: ZoneId = ZoneId.systemDefault(),
                           today: LocalDate = LocalDate.now(zone), locale: Locale = Locale.getDefault()): LongRange {
    val start = when (period) {
        "TODAY" -> today
        "WEEK" -> today.with(WeekFields.of(locale).dayOfWeek(), 1)
        "MONTH" -> today.withDayOfMonth(1)
        else -> return Long.MIN_VALUE..Long.MAX_VALUE
    }
    val end = when (period) {
        "WEEK" -> start.plusWeeks(1)
        "MONTH" -> start.plusMonths(1)
        else -> start.plusDays(1)
    }
    return start.atStartOfDay(zone).toInstant().toEpochMilli() until end.atStartOfDay(zone).toInstant().toEpochMilli()
}
