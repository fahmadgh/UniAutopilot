package com.uniautopilot.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

object Dates {
    const val DAY = 86_400_000L
    fun zdt(ms: Long, z: ZoneId = ZoneId.systemDefault()): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(z)
    fun epochDay(ms: Long, z: ZoneId = ZoneId.systemDefault()): Long = zdt(ms, z).toLocalDate().toEpochDay()
    /** 1 = Monday ... 7 = Sunday */
    fun dow(ms: Long, z: ZoneId = ZoneId.systemDefault()): Int = zdt(ms, z).dayOfWeek.value
    fun minuteOfDay(ms: Long, z: ZoneId = ZoneId.systemDefault()): Int = zdt(ms, z).let { it.hour * 60 + it.minute }
    fun startOfDay(epochDay: Long, z: ZoneId = ZoneId.systemDefault()): Long =
        LocalDate.ofEpochDay(epochDay).atStartOfDay(z).toInstant().toEpochMilli()
    fun mondayOf(ms: Long, z: ZoneId = ZoneId.systemDefault()): Long {
        val d = zdt(ms, z).toLocalDate()
        return d.minusDays((d.dayOfWeek.value - 1).toLong()).toEpochDay()
    }
    fun fmtTime(min: Int): String = "%02d:%02d".format(min / 60, min % 60)
}
