package com.uniautopilot.domain

import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ParsedEmail(
    val title: String,
    val sender: String,
    val moduleCode: String?,
    val action: String,
    val deadline: Long?,
    val type: String,
    val links: List<String>,
    val replyRequired: Boolean,
)

object EmailParser {
    private val code = Regex("""\b[A-Z]{3,4}\d{4}\b""")
    private val link = Regex("""https?://[^\s<>")]+""")
    private val actionVerbs = Regex("""(?i)\b(submit|submitted|complete|prepare|bring|read|attend|register|send|upload|review|reply|respond|make sure|ensure|sign up|book)\b""")
    private val dateWords = Regex("""(?i)\b(by|due|before|deadline|submitted|until)\b""")

    fun formatDeadline(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("EEE d MMM, HH:mm").format(Dates.zdt(ms, zone))

    fun parse(raw: String, now: Long, zone: ZoneId = ZoneId.systemDefault()): ParsedEmail {
        val text = raw.trim()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val subject = lines.firstOrNull { it.startsWith("subject:", true) }?.substringAfter(":")?.trim()
        val sender = lines.firstOrNull { it.startsWith("from:", true) }?.substringAfter(":")?.trim() ?: ""
        val bodyLines = lines.filterNot { it.startsWith("subject:", true) || it.startsWith("from:", true) || it.startsWith("to:", true) || it.startsWith("date:", true) }
        val body = bodyLines.joinToString(" ")
        val sentences = body.split(Regex("""(?<=[.!?])\s+""")).map { it.trim() }.filter { it.isNotEmpty() }
        val title = (subject ?: sentences.firstOrNull() ?: "Imported email").take(80)
        val moduleCode = code.find(text)?.value
        val links = link.findAll(text).map { it.value.trimEnd('.', ',', ';') }.toList()
        val lower = text.lowercase()

        val deadlineSentence = sentences.firstOrNull { dateWords.containsMatchIn(it) && DeadlineParser.parse(it, now, zone) != null }
        val deadline = deadlineSentence?.let { DeadlineParser.parse(it, now, zone) } ?: DeadlineParser.parse(text, now, zone)

        val replyRequired = Regex("""please (reply|respond|confirm|let (me|us) know)|reply by|rsvp|get back to""").containsMatchIn(lower)
        val type = when {
            Regex("""\b(exam|test|quiz)\b""").containsMatchIn(lower) -> "exam"
            Regex("""coursework|report|assignment|\blab\b|submit|submission|deadline""").containsMatchIn(lower) -> "coursework"
            replyRequired -> "email"
            else -> "announcement"
        }

        val section = Regex("""(?i)section\s+(\d+)\s+(?:includes|should include|must include|contains)\s+(?:your\s+)?(\w+)""").find(body)
        val action = when {
            section != null && Regex("(?i)submit").containsMatchIn(body) ->
                "Complete and submit Section ${section.groupValues[1]} ${section.groupValues[2]}"
            else -> {
                val s = sentences.firstOrNull { actionVerbs.containsMatchIn(it) } ?: title
                var a = s.replace(Regex("""(?i)^(reminder|reminder:|important|fwd|re):?\s*"""), "")
                    .replace(Regex("""(?i)^(please|kindly)\s+"""), "")
                    .replace(code, "").replace(Regex("\\s+"), " ").trim().trimEnd('.', '!')
                Regex("""(?i)^(.+?)\s+(?:must|should|needs to|need to) be submitted""").find(a)?.let { a = "Submit ${it.groupValues[1].trim()}" }
                a.replaceFirstChar { it.uppercase() }.ifBlank { title }
            }
        }
        return ParsedEmail(title, sender, moduleCode, action, deadline, type, links, replyRequired)
    }
}
