package com.uniautopilot

import com.uniautopilot.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

private val UTC2 = ZoneId.of("UTC")
private val NOW2 = LocalDateTime.of(2026, 11, 30, 10, 0).atZone(UTC2).toInstant().toEpochMilli() // Monday

class DeadlineParserTest {
    private fun p(s: String) = DeadlineParser.parse(s, NOW2, UTC2)?.let { Dates.zdt(it, UTC2) }
    @Test fun fridayAtFive() { val d = p("Friday at 5pm")!!; assertEquals(5, d.dayOfWeek.value); assertEquals(17, d.hour); assertEquals(4, d.dayOfMonth) }
    @Test fun tomorrow() { val d = p("tomorrow 14:00")!!; assertEquals(1, d.dayOfMonth); assertEquals(12, d.monthValue); assertEquals(14, d.hour) }
    @Test fun isoAndMonthNames() { assertEquals(17, p("2026-12-04 17:00")!!.hour); assertEquals(12, p("12 Dec")!!.dayOfMonth); assertEquals(3, p("in 3 days")!!.dayOfMonth) }
    @Test fun garbageIsNull() { assertNull(p("hello there")) }
}

class EmailParserTest {
    private val sample = "Reminder: COM1031 lab report must be submitted by Friday at 5pm. Please make sure Section 2 includes your calculations."
    @Test fun parsesExampleEmail() {
        val e = EmailParser.parse(sample, NOW2, UTC2)
        assertEquals("COM1031", e.moduleCode)
        assertEquals("Complete and submit Section 2 calculations", e.action)
        assertEquals("coursework", e.type)
        val d = Dates.zdt(e.deadline!!, UTC2); assertEquals(5, d.dayOfWeek.value); assertEquals(17, d.hour)
    }
    @Test fun extractsLinksSenderAndReply() {
        val e = EmailParser.parse("From: Dr Patel\nSubject: Exam info\nThe COM1032 exam is on 15 Dec. Details at https://example.ac.uk/exam. Please confirm you received this.", NOW2, UTC2)
        assertEquals("Dr Patel", e.sender); assertEquals("Exam info", e.title); assertEquals("exam", e.type)
        assertEquals(listOf("https://example.ac.uk/exam"), e.links); assertTrue(e.replyRequired)
    }
    @Test fun mustBeSubmittedBecomesSubmit() {
        val e = EmailParser.parse("The programming assignment must be submitted by Monday 9am.", NOW2, UTC2)
        assertTrue(e.action.startsWith("Submit"))
    }
}

class TimetableParserTest {
    private val lines = listOf("Monday", "09:00 - 11:00 COM1031 Digital Logic Lecture A101", "14:00-16:00", "EEE1035 Electronics Lab Room 2.01", "Tuesday", "10:00-11:00 COM1032 Computer Architecture Lecture LT1")
    @Test fun parsesListStyleTimetable() {
        val r = TimetableParser.parse(lines)
        assertEquals(3, r.size)
        assertEquals(ParsedEntry(1, 540, 660, "COM1031", "Digital Logic", "A101", "Lecture", ""), r[0])
        assertEquals("EEE1035", r[1].code); assertEquals("Lab", r[1].type); assertEquals("2.01", r[1].room); assertEquals(1, r[1].day); assertEquals("Electronics", r[1].name)
        assertEquals(2, r[2].day); assertEquals("LT1", r[2].room); assertFalse(r[2].uncertain)
    }
    @Test fun flagsUncertainEntries() {
        val r = TimetableParser.parse(listOf("09:00-10:00 Something"))
        assertEquals(1, r.size); assertTrue(r[0].uncertain); assertNull(r[0].day)
    }
    @Test fun dayInsideLineAndBadTimes() {
        val r = TimetableParser.parse(listOf("Wed 13:00-14:00 COM1031 Digital Logic Seminar B204", "Thu 25:00-26:00 COM1032"))
        assertEquals(3, r[0].day); assertEquals("Seminar", r[0].type); assertFalse(r[1].validTimes)
    }
    @Test fun groupsOcrRows() {
        val rows = TimetableParser.groupRows(listOf(OcrLine("COM1031", 200, 102, 20), OcrLine("09:00-11:00", 10, 100, 20), OcrLine("Tuesday", 10, 300, 20)))
        assertEquals(listOf("09:00-11:00 COM1031", "Tuesday"), rows)
    }
    @Test fun parsesIcs() {
        val ics = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nSUMMARY:COM1031 Digital Logic Lecture\r\nDTSTART:20261201T090000\r\nDTEND:20261201T110000\r\nLOCATION:A101\r\nEND:VEVENT\r\nEND:VCALENDAR"
        val r = IcsParser.parse(ics)
        assertEquals(1, r.size); assertEquals(2, r[0].day); assertEquals(540, r[0].startMin); assertEquals("COM1031", r[0].code); assertEquals("Lecture", r[0].type); assertEquals("A101", r[0].room)
    }
}
