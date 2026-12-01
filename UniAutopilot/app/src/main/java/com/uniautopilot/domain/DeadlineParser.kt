package com.uniautopilot.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Understands things like "Friday at 5pm", "tomorrow 14:00", "12 Dec", "in 3 days", "2026-12-04 17:00". */
object DeadlineParser {
    private val weekday = Regex("""\b(mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)\b""")
    private val monthDay = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*""")
    private val iso = Regex("""(\d{4})-(\d{2})-(\d{2})""")
    private val inDays = Regex("""\bin\s+(\d{1,2})\s+(day|week)s?\b""")
    private val ampm = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)\b""")
    private val hm = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    fun parse(text: String, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val t = text.lowercase()
        val today = Dates.zdt(now, zone).toLocalDate()
        var date: LocalDate? = null
        var hadTime: LocalTime? = null

        ampm.find(t)?.let {
            var h = it.groupValues[1].toInt() % 12
            if (it.groupValues[3] == "pm") h += 12
            hadTime = LocalTime.of(h, it.groupValues[2].ifBlank { "0" }.toInt())
        }
        if (hadTime == null) hm.find(t)?.let { hadTime = LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        if (hadTime == null && Regex("""\bnoon\b""").containsMatchIn(t)) hadTime = LocalTime.NOON

        iso.find(t)?.let { date = runCatching { LocalDate.of(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }.getOrNull() }
        if (date == null) inDays.find(t)?.let {
            val n = it.groupValues[1].toLong(); date = today.plusDays(if (it.groupValues[2] == "week") n * 7 else n)
        }
        if (date == null && Regex("""\btomorrow\b""").containsMatchIn(t)) date = today.plusDays(1)
        if (date == null && Regex("""\b(today|tonight)\b""").containsMatchIn(t)) date = today
        if (date == null) monthDay.find(t)?.let {
            val m = months.indexOf(it.groupValues[2]) + 1
            val cand = runCatching { LocalDate.of(today.year, m, it.groupValues[1].toInt()) }.getOrNull()
            date = if (cand != null && cand.isBefore(today)) cand.plusYears(1) else cand
        }
        if (date == null) weekday.find(t)?.let {
            val target = when (it.groupValues[1].take(3)) {
                "mon" -> DayOfWeek.MONDAY; "tue" -> DayOfWeek.TUESDAY; "wed" -> DayOfWeek.WEDNESDAY
                "thu" -> DayOfWeek.THURSDAY; "fri" -> DayOfWeek.FRIDAY; "sat" -> DayOfWeek.SATURDAY; else -> DayOfWeek.SUNDAY
            }
            var diff = (target.value - today.dayOfWeek.value + 7) % 7
            val time = hadTime ?: LocalTime.of(23, 59)
            if (diff == 0 && Dates.zdt(now, zone).toLocalTime().isAfter(time)) diff = 7
            date = today.plusDays(diff.toLong())
        }
        val d = date
        val tm = hadTime
        if (d == null && tm == null) return null
        val day = d ?: if (Dates.zdt(now, zone).toLocalTime().isAfter(tm!!)) today.plusDays(1) else today
        return day.atTime(tm ?: LocalTime.of(23, 59)).atZone(zone).toInstant().toEpochMilli()
    }
}
