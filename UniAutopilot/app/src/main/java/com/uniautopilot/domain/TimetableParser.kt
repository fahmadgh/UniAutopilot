package com.uniautopilot.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

data class ParsedEntry(
    val day: Int? = null,
    val startMin: Int? = null,
    val endMin: Int? = null,
    val code: String = "",
    val name: String = "",
    val room: String = "",
    val type: String = "",
    val weeks: String = "",
) {
    val validTimes: Boolean get() = startMin != null && endMin != null && endMin > startMin
    val uncertain: Boolean get() = day == null || !validTimes || code.isBlank() || name.isBlank() || type.isBlank()
}

data class OcrLine(val text: String, val left: Int, val top: Int, val height: Int)

object TimetableParser {
    private val timeRange = Regex("""(\d{1,2})[:.](\d{2})\s*(?:-|–|—|to)\s*(\d{1,2})[:.](\d{2})""")
    private val dayRegex = Regex("""\b(mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)\b""", RegexOption.IGNORE_CASE)
    private val dayOnly = Regex("""^(mon(?:day)?|tue(?:s(?:day)?)?|wed(?:nesday)?|thu(?:r(?:s(?:day)?)?)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)\.?$""", RegexOption.IGNORE_CASE)
    private val codeRegex = Regex("""\b[A-Z]{3,4}\d{4}\b""")
    private val typeRegex = Regex("""\b(lecture|laboratory|lab|seminar|tutorial|workshop|practical)\b""", RegexOption.IGNORE_CASE)
    private val roomLabel = Regex("""\b(?:room|rm|location|venue)\b[:\s]+([A-Za-z0-9.\-]{1,10})""", RegexOption.IGNORE_CASE)
    private val roomPattern = Regex("""\b[A-Z]{1,3}[ -]?\d{1,3}(?:\.\d{1,2})?[A-Z]?\b""")
    private val weeksRegex = Regex("""\b(?:wks?|weeks?)\s*[\d\-, ]+|\bsemester\s*\d\b""", RegexOption.IGNORE_CASE)

    fun dayIndex(s: String): Int? = when (s.lowercase().take(3)) {
        "mon" -> 1; "tue" -> 2; "wed" -> 3; "thu" -> 4; "fri" -> 5; "sat" -> 6; "sun" -> 7; else -> null
    }

    /** Groups raw OCR lines that sit on the same visual row, left to right. */
    fun groupRows(lines: List<OcrLine>): List<String> {
        if (lines.isEmpty()) return emptyList()
        val sorted = lines.sortedWith(compareBy({ it.top }, { it.left }))
        val rows = mutableListOf<MutableList<OcrLine>>()
        for (l in sorted) {
            val row = rows.lastOrNull()
            if (row != null && kotlin.math.abs(l.top - row.first().top) < maxOf(8, (row.first().height * 0.6).toInt())) row += l
            else rows += mutableListOf(l)
        }
        return rows.map { r -> r.sortedBy { it.left }.joinToString(" ") { it.text.trim() } }
    }

    fun parse(lines: List<String>): List<ParsedEntry> {
        val out = mutableListOf<ParsedEntry>()
        var currentDay: Int? = null
        val clean = lines.map { it.trim() }.filter { it.isNotEmpty() }
        for ((i, line) in clean.withIndex()) {
            if (line.length <= 12 && dayOnly.matches(line) && !timeRange.containsMatchIn(line)) { currentDay = dayIndex(line); continue }
            val tr = timeRange.find(line) ?: continue
            // gather context until next time-range or day header
            val ctx = StringBuilder(line.replace(tr.value, " "))
            var j = i + 1
            while (j < clean.size && j <= i + 3 && !timeRange.containsMatchIn(clean[j]) && !(clean[j].length <= 12 && dayOnly.matches(clean[j]))) { ctx.append(' ').append(clean[j]); j++ }
            var text = ctx.toString()
            if (!codeRegex.containsMatchIn(text) && i > 0 && !timeRange.containsMatchIn(clean[i - 1]) && codeRegex.containsMatchIn(clean[i - 1])) text = clean[i - 1] + " " + text

            val sh = tr.groupValues[1].toInt(); val sm = tr.groupValues[2].toInt()
            val eh = tr.groupValues[3].toInt(); val em = tr.groupValues[4].toInt()
            val ok = sh < 24 && eh < 24 && sm < 60 && em < 60
            val day = dayRegex.find(line)?.let { dayIndex(it.value) } ?: currentDay

            val code = codeRegex.find(text)?.value ?: ""
            val type = typeRegex.find(text)?.value?.let { normaliseType(it) } ?: ""
            val weeks = weeksRegex.find(text)?.value?.trim() ?: ""
            var rest = text
            for (r in listOf(code, weeks)) if (r.isNotEmpty()) rest = rest.replace(r, " ")
            val labelled = roomLabel.find(rest)
            var room = labelled?.groupValues?.get(1) ?: ""
            if (labelled != null) rest = rest.replace(labelled.value, " ")
            rest = typeRegex.replace(rest, " ")
            rest = dayRegex.replace(rest, " ")
            if (room.isEmpty()) roomPattern.find(rest)?.let { room = it.value; rest = rest.replace(it.value, " ") }
            val name = rest.replace(Regex("""[^A-Za-z&' ]"""), " ").replace(Regex("\\s+"), " ").trim()
                .let { if (it.count { c -> c.isLetter() } >= 3) it else "" }
            out += ParsedEntry(day, if (ok) sh * 60 + sm else null, if (ok) eh * 60 + em else null, code, name, room, type, weeks)
        }
        return out
    }

    private fun normaliseType(s: String) = when (s.lowercase()) {
        "lecture" -> "Lecture"; "lab", "laboratory", "practical" -> "Lab"; "seminar" -> "Seminar"
        "tutorial" -> "Tutorial"; else -> "Workshop"
    }
}

object IcsParser {
    private val codeRegex = Regex("""\b[A-Z]{3,4}\d{4}\b""")

    fun parse(text: String, zone: ZoneId = ZoneId.systemDefault()): List<ParsedEntry> {
        val unfolded = text.replace("\r\n", "\n").replace(Regex("\n[ \t]"), "").lines()
        val out = mutableListOf<ParsedEntry>()
        var inEvent = false
        var summary = ""; var start: LocalDateTime? = null; var end: LocalDateTime? = null; var loc = ""
        for (raw in unfolded) {
            val line = raw.trim()
            when {
                line == "BEGIN:VEVENT" -> { inEvent = true; summary = ""; start = null; end = null; loc = "" }
                line == "END:VEVENT" -> {
                    val s = start; val e = end
                    if (inEvent && s != null && e != null) {
                        val code = codeRegex.find(summary)?.value ?: ""
                        val type = Regex("(?i)lecture|laboratory|lab|seminar|tutorial|workshop|practical").find(summary)?.value?.let { it.replaceFirstChar { c -> c.uppercase() } } ?: ""
                        val name = summary.replace(code, "").replace(Regex("(?i)lecture|laboratory|lab|seminar|tutorial|workshop|practical"), "").replace(Regex("[-–:|]"), " ").replace(Regex("\\s+"), " ").trim()
                        out += ParsedEntry(s.dayOfWeek.value, s.hour * 60 + s.minute, e.hour * 60 + e.minute, code, name, loc, type)
                    }
                    inEvent = false
                }
                !inEvent -> {}
                line.startsWith("SUMMARY") -> summary = line.substringAfter(":")
                line.startsWith("LOCATION") -> loc = line.substringAfter(":").replace("\\,", ",")
                line.startsWith("DTSTART") -> start = parseDt(line.substringAfter(":"), zone)
                line.startsWith("DTEND") -> end = parseDt(line.substringAfter(":"), zone)
            }
        }
        return out.distinctBy { Triple(it.day, it.startMin, it.code) }
    }

    private fun parseDt(v: String, zone: ZoneId): LocalDateTime? = runCatching {
        val s = v.trim()
        val d = LocalDate.of(s.substring(0, 4).toInt(), s.substring(4, 6).toInt(), s.substring(6, 8).toInt())
        if (s.length < 15) return@runCatching d.atStartOfDay()
        val dt = d.atTime(s.substring(9, 11).toInt(), s.substring(11, 13).toInt())
        if (s.endsWith("Z")) dt.atZone(ZoneId.of("UTC")).withZoneSameInstant(zone).toLocalDateTime() else dt
    }.getOrNull()
}
