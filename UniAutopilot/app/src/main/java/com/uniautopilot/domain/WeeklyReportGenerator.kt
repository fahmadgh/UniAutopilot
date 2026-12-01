package com.uniautopilot.domain

import com.uniautopilot.data.Assessment
import com.uniautopilot.data.ImportedEmail
import com.uniautopilot.data.StudySession
import com.uniautopilot.data.Task
import com.uniautopilot.data.Topic
import com.uniautopilot.data.TimetableEvent
import com.uniautopilot.data.UniModule
import com.uniautopilot.data.WeeklyReport
import java.time.ZoneId
import kotlin.math.ceil

object WeeklyReportGenerator {
    fun generate(
        weekStartDay: Long, now: Long,
        tasks: List<Task>, modules: List<UniModule>, topics: List<Topic>, sessions: List<StudySession>,
        assessments: List<Assessment>, emails: List<ImportedEmail>, weakIds: Set<Long>,
        events: List<TimetableEvent> = emptyList(), zone: ZoneId = ZoneId.systemDefault(),
    ): WeeklyReport {
        val start = Dates.startOfDay(weekStartDay, zone)
        val end = Dates.startOfDay(weekStartDay + 7, zone)
        val open = tasks.filter { !it.done }
        val completed = tasks.filter { it.done && it.completedAt in start until end }
        val skipped = tasks.filter { it.lastSkippedAt in start until end }
        val missed = open.filter { it.deadline != null && it.deadline in start until minOf(now, end) }
        val overdue = open.filter { PlanEngine.isOverdue(it, now) }
        val plannedIds = (completed + skipped + missed).map { it.id }.toSet()
        val weekSessions = sessions.filter { it.startedAt in start until end }
        val missedSessions = weekSessions.count { !it.completed }
        val unanswered = emails.count { !it.handled }
        val ctx = PlanContext(modules, topics, tasks, sessions, assessments, now)
        val neglect = NeglectDetector.detect(ctx, weakIds, emails)
        val neglectedModules = neglect.filter { it.kind == "module" || it.kind == "exam" }.mapNotNull { n -> modules.find { it.id == n.moduleId }?.name?.let { it to n } }
        val weak = WeakTopics.detect(topics, weakIds, now).take(3)
        val urgent = open.filter { it.deadline != null && it.deadline >= now && it.deadline - now <= 4 * Dates.DAY }
            .sortedBy { it.deadline }
        val minutes = weekSessions.groupBy { it.moduleId }.map { (mid, ss) -> (modules.find { it.id == mid }?.name ?: "Other") to ss.sumOf { it.minutes } }
            .sortedByDescending { it.second }
        val plan = PlanEngine.build(PlanInput(open, modules, topics, weakIds, emptyList(), sessions, assessments, 240, nowMillis = now, zone = zone))
        val top = plan.items.take(3)
        val rate = if (plannedIds.isEmpty()) 1.0 else completed.size.toDouble() / plannedIds.size
        val onTrack = rate >= 0.6 && overdue.isEmpty() && neglectedModules.isEmpty()

        val summary = buildString {
            append("You completed ${completed.size} of ${plannedIds.size.coerceAtLeast(completed.size)} planned actions. ")
            val onTrackMods = modules.filter { m -> neglectedModules.none { it.first == m.name } && minutes.any { it.first == m.name } }
            if (onTrackMods.isNotEmpty()) append("${onTrackMods.joinToString(" and ") { it.name }} ${if (onTrackMods.size == 1) "is" else "are"} on track. ")
            neglectedModules.firstOrNull()?.let { append("${it.first} was neglected: ${it.second.message.substringAfter("neglecting ${it.first}. ").ifBlank { it.second.message }} ") }
            urgent.firstOrNull()?.let { append("${it.display} is now urgent.") }
        }.trim()

        return WeeklyReport(
            weekStartDay = weekStartDay, createdAt = now,
            planned = plannedIds.size.coerceAtLeast(completed.size), completed = completed.size,
            missed = missed.size, skipped = skipped.size, overdue = overdue.size,
            missedSessions = missedSessions, unansweredEmails = unanswered, onTrack = onTrack, summary = summary,
            urgentText = urgent.take(4).joinToString("\n") { "${it.display} — due in ${ceil((it.deadline!! - now) / Dates.DAY.toDouble()).toInt()}d" },
            neglectedText = neglectedModules.joinToString("\n") { it.second.message },
            weakText = weak.joinToString("\n") { t -> "${t.name} (${t.confidence}%)" },
            minutesByModule = minutes.joinToString("\n") { "${it.first}: ${it.second} min" },
            mondayPriorities = top.joinToString("\n") { "${it.task.display} — ${it.minutes} minutes" },
            mondayTaskIds = top.joinToString(",") { it.task.id.toString() },
        )
    }
}
