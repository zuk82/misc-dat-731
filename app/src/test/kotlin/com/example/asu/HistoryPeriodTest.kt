package com.example.asu

import java.time.*
import java.util.Locale
import org.junit.Test

class HistoryPeriodTest {
    @Test fun midnightAndLocale() {
        val zone = ZoneId.of("Asia/Jakarta")
        fun day(date: String) = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli()
        val date = LocalDate.parse("2025-01-01")
        check(historyPeriod("WEEK", zone, date, Locale.UK) == day("2024-12-30") until day("2025-01-06"))
        check(historyPeriod("WEEK", zone, date, Locale.US) == day("2024-12-29") until day("2025-01-05"))
        val feb = historyPeriod("MONTH",zone,LocalDate.parse("2024-02-29"))
        check(feb == day("2024-02-01") until day("2024-03-01"))
        check(day("2024-02-01")-1 !in feb && day("2024-03-01") !in feb)
        val dst = historyPeriod("TODAY",ZoneId.of("America/New_York"),LocalDate.parse("2025-03-09"))
        check(dst.last - dst.first + 1 == 23 * 3600000L)
    }
}
