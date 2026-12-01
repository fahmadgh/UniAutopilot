package com.uniautopilot.domain

import com.uniautopilot.data.ImportedEmail
import kotlin.math.ceil
import kotlin.math.min

data class NeglectItem(
    val kind: String,
    val title: String,
    val message: String,
    val severity: Int,
    val moduleId: Long? = null,
    val topicId: Long? = null,
    val taskId: Long? = null,
    val emailId: Long? = null,
)

object NeglectDetector {
    private fun d(n: Int) = if (n == 1) "1 day" else "$n days"

    fun detect(ctx: PlanContext, weakIds: Set<Long>, emails: List<ImportedEmail>): List<NeglectItem> {
        val now = ctx.now
        val out = mutableListOf<NeglectItem>()
        val open = ctx.tasks.filter { !it.done }
        val flaggedModules = mutableSetOf<Long>()

        // 1. Overdue
        for (t in open.filter { PlanEngine.isOverdue(it, now) }) {
            val n = PlanEngine.overdueDays(t, now)
            out += NeglectItem("overdue", "Overdue: ${t.display}", "This was due ${d(n)} ago and is still unfinished.", 95 + min(5, n), t.moduleId, null, t.id)
        }
        // 2. Deadline close with little progress
        for (t in open.filter { it.deadline != null && !PlanEngine.isOverdue(it, now) }) {
            val left = ceil((t.deadline!! - now) / Dates.DAY.toDouble()).toInt()
            if (left <= 5 && t.progress < 40)
                out += NeglectItem("deadline", "Deadline approaching: ${t.display}",
                    "Due in ${d(left)} but only ${t.progress}% done.", 80 - left, t.moduleId, null, t.id)
        }
        // 3 + 9. Modules not studied / exams without revision
        for (m in ctx.modules) {
            val ds = ctx.daysSinceStudied(m.id).toInt()
            val exam = ctx.nextExamDays(m.id)?.let { ceil(it).toInt() }
            val revMin = ctx.minutesStudied(m.id, 14)
            if (ds >= 7) {
                flaggedModules += m.id
                val msg = if (exam != null) "You are neglecting ${m.name}. You have not studied it for ${d(ds)} and the exam is in ${d(exam)}."
                else "You have not studied ${m.name} for ${d(ds)}."
                out += NeglectItem("module", "Neglecting ${m.name}", msg, 60 + min(30, ds) + if (exam != null && exam <= 21) 10 else 0, m.id)
            } else if (exam != null && exam <= 21 && revMin < 120) {
                flaggedModules += m.id
                out += NeglectItem("exam", "Exam revision behind: ${m.name}",
                    "The exam is in ${d(exam)} but only $revMin minutes of study were logged in the last two weeks.", 85 - exam, m.id)
            }
        }
        // 8. Under-studied modules
        for (m in ctx.modules.filter { it.id !in flaggedModules }) {
            val mins = ctx.minutesStudied(m.id, 14)
            if (mins < m.importance * 45)
                out += NeglectItem("underStudied", "Low study time: ${m.name}", "Only $mins minutes in the last two weeks.", 35, m.id)
        }
        // 4 + 11. Weak and forgotten topics
        val weakTopics = WeakTopics.detect(ctx.topics, weakIds, now)
        for (tp in weakTopics.take(3)) {
            val mod = ctx.moduleById[tp.moduleId]
            out += NeglectItem("weak", "Weak topic: ${tp.name}", "${mod?.name ?: ""} confidence is ${tp.confidence}%. A focused revision session would help.",
                55 + (100 - tp.confidence) / 4, tp.moduleId, tp.id)
        }
        val weakIdSet = weakTopics.map { it.id }.toSet()
        for (tp in ctx.topics.filter { it.id !in weakIdSet && !it.mastered && it.lastStudiedAt > 0 && it.confidence < 75 }) {
            val ds = ((now - tp.lastStudiedAt) / Dates.DAY).toInt()
            if (ds >= 21) out += NeglectItem("forgotten", "Fading: ${tp.name}", "Not reviewed for ${d(ds)}.", 45, tp.moduleId, tp.id)
        }
        // 5. Assessments with nothing planned
        for (a in ctx.assessments.filter { it.dueAt > now && (it.dueAt - now) / Dates.DAY <= 30 }) {
            val planned = open.any { it.assessmentId == a.id } ||
                (a.type == "exam" && open.any { it.moduleId == a.moduleId && it.type == "revision" })
            if (!planned) out += NeglectItem("unplanned", "Nothing planned for ${a.title}",
                "Due in ${d(ceil((a.dueAt - now) / Dates.DAY.toDouble()).toInt())} and no tasks are linked to it.", 50, a.moduleId)
        }
        // 6. Emails
        for (e in emails.filter { !it.handled && (it.replyRequired || it.deadline != null || it.taskId == null) }) {
            out += NeglectItem("email", "Unhandled email: ${e.title}", "An imported email still needs action.", 65, null, null, e.taskId, e.id)
        }
        // 7. Repeatedly skipped
        for (t in open.filter { it.skipCount >= 3 })
            out += NeglectItem("skipped", "Skipped ${t.skipCount} times: ${t.display}",
                "You keep putting this off${if (t.skipReason.isNotBlank()) " (${t.skipReason.lowercase()})" else ""}. Try a shorter first step.", 62, t.moduleId, null, t.id)
        // 10. Coursework not started
        for (t in open.filter { it.type == "coursework" && it.progress == 0 && it.deadline != null && !PlanEngine.isOverdue(it, now) }) {
            val left = ceil((t.deadline!! - now) / Dates.DAY.toDouble()).toInt()
            if (left <= 10) out += NeglectItem("notStarted", "Not started: ${t.display}", "Due in ${d(left)} and you have not begun.", 58, t.moduleId, null, t.id)
        }
        return out.distinctBy { it.kind + it.title }.sortedByDescending { it.severity }.take(10)
    }
}
