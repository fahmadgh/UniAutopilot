package com.uniautopilot.domain

import com.uniautopilot.data.Assessment
import com.uniautopilot.data.StudySession
import com.uniautopilot.data.Task
import com.uniautopilot.data.TimetableEvent
import com.uniautopilot.data.Topic
import com.uniautopilot.data.UniModule
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** All weights of the scoring model. Tweak freely. */
data class PlanWeights(
    val deadline: Double = 45.0,
    val deadlineDecayDays: Double = 4.0,
    val overdueBase: Double = 30.0,
    val overduePerDay: Double = 3.0,
    val overdueCap: Double = 20.0,
    val impactPerPriority: Double = 4.0,
    val neglectPerDay: Double = 1.2,
    val neglectCap: Double = 20.0,
    val neglectGraceDays: Int = 3,
    val dependency: Double = 8.0,
    val dependencyCap: Double = 16.0,
    val targetGrade: Double = 10.0,
    val weakTopic: Double = 15.0,
    val durationPerHour: Double = 3.0,
    val skipPenalty: Double = 1.5,
)

class PlanContext(
    val modules: List<UniModule>,
    val topics: List<Topic>,
    val tasks: List<Task>,
    val sessions: List<StudySession>,
    val assessments: List<Assessment>,
    val now: Long,
) {
    val moduleById = modules.associateBy { it.id }
    val topicById = topics.associateBy { it.id }
    private val lastStudied: Map<Long, Long> = sessions.filter { it.moduleId != null && it.minutes > 0 }
        .groupBy { it.moduleId!! }.mapValues { e -> e.value.maxOf { it.startedAt } }
    private val exams: Map<Long, Double> = assessments.filter { it.type == "exam" && it.dueAt > now }
        .groupBy { it.moduleId }.mapValues { e -> e.value.minOf { (it.dueAt - now) / Dates.DAY.toDouble() } }
    val dependents: Map<Long, Int> = tasks.filter { !it.done && it.dependsOnTaskId != null }
        .groupingBy { it.dependsOnTaskId!! }.eachCount()

    fun daysSinceStudied(moduleId: Long?): Double =
        moduleId?.let { lastStudied[it] }?.let { (now - it) / Dates.DAY.toDouble() } ?: 30.0
    fun nextExamDays(moduleId: Long?): Double? = moduleId?.let { exams[it] }
    fun minutesStudied(moduleId: Long, sinceDays: Int): Int =
        sessions.filter { it.moduleId == moduleId && it.startedAt >= now - sinceDays * Dates.DAY }.sumOf { it.minutes }
}

data class PlanInput(
    val tasks: List<Task>,
    val modules: List<UniModule>,
    val topics: List<Topic>,
    val weakTopicIds: Set<Long>,
    val events: List<TimetableEvent>,
    val sessions: List<StudySession>,
    val assessments: List<Assessment>,
    val availableMinutes: Int,
    val prefStartMin: Int = 9 * 60,
    val prefEndMin: Int = 21 * 60,
    val nowMillis: Long,
    val zone: ZoneId = ZoneId.systemDefault(),
    val weights: PlanWeights = PlanWeights(),
    val breakMinutes: Int = 5,
)

data class Scored(val task: Task, val total: Double, val parts: Map<String, Double>, val reason: String)
data class PlanItem(
    val task: Task, val minutes: Int, val score: Double, val reason: String,
    val startMin: Int?, val endMin: Int?, val partial: Boolean,
)
data class Plan(
    val items: List<PlanItem>,
    val later: List<Task>,
    val blocked: List<Task>,
    val availableMinutes: Int,
    val workMinutes: Int,
    val breakMinutes: Int,
    val currentClass: TimetableEvent?,
)

object PlanEngine {
    private const val DAY = Dates.DAY

    fun remainingMinutes(t: Task): Int {
        val raw = t.estimatedMinutes * (100 - t.progress.coerceIn(0, 100)) / 100.0
        return max(10, (ceil(raw / 5.0) * 5).toInt())
    }

    fun isOverdue(t: Task, now: Long): Boolean = !t.done && t.deadline != null && t.deadline < now
    fun overdueDays(t: Task, now: Long): Int =
        if (!isOverdue(t, now)) 0 else max(1, ceil((now - t.deadline!!) / DAY.toDouble()).toInt())

    fun deadlineUrgency(deadline: Long?, now: Long, w: PlanWeights = PlanWeights()): Double {
        if (deadline == null) return 2.0
        val days = (deadline - now) / DAY.toDouble()
        return if (days <= 0) w.deadline else w.deadline * exp(-days / w.deadlineDecayDays)
    }

    private fun days(n: Int) = if (n == 1) "1 day" else "$n days"

    fun score(t: Task, ctx: PlanContext, w: PlanWeights, weakIds: Set<Long>, today: Long): Scored {
        val now = ctx.now
        val parts = linkedMapOf<String, Double>()
        parts["urgency"] = deadlineUrgency(t.deadline, now, w)
        parts["overdue"] = if (isOverdue(t, now)) w.overdueBase + min(w.overdueCap, overdueDays(t, now) * w.overduePerDay) else 0.0
        val exam = ctx.nextExamDays(t.moduleId)
        val examBonus = if (t.type == "revision" && exam != null && exam <= 30) 15.0 * (1 - exam / 30.0) else 0.0
        parts["impact"] = t.priority * w.impactPerPriority + examBonus
        val ds = ctx.daysSinceStudied(t.moduleId)
        parts["neglect"] = if (t.moduleId != null && ds > w.neglectGraceDays) min(w.neglectCap, (ds - w.neglectGraceDays) * w.neglectPerDay) else 0.0
        parts["dependency"] = min(w.dependencyCap, (ctx.dependents[t.id] ?: 0) * w.dependency)
        val mod = t.moduleId?.let { ctx.moduleById[it] }
        parts["target"] = if (mod != null) mod.targetGrade / 100.0 * w.targetGrade * mod.importance / 3.0 else 0.0
        val topic = t.topicId?.let { ctx.topicById[it] }
        val weak = topic != null && WeakTopics.isWeak(topic, now, weakIds.contains(topic.id))
        parts["weak"] = if (weak && topic != null) (100 - topic.confidence) / 100.0 * w.weakTopic else 0.0
        parts["duration"] = -(remainingMinutes(t) / 60.0) * w.durationPerHour
        parts["skips"] = -min(6.0, t.skipCount * w.skipPenalty)
        parts["pinned"] = if (t.pinnedOn == today) 100.0 else 0.0

        val reasons = mutableListOf<Pair<Double, String>>()
        if (parts["overdue"]!! > 0) reasons += 100.0 to "Overdue by ${days(overdueDays(t, now))}"
        else if (t.deadline != null && parts["urgency"]!! >= 8) {
            val d = ceil((t.deadline - now) / DAY.toDouble()).toInt()
            reasons += parts["urgency"]!! to when (d) { 0 -> "Due today"; 1 -> "Due tomorrow"; else -> "Due in ${days(d)}" }
        }
        if (parts["pinned"]!! > 0) reasons += 90.0 to "Added from your neglect list"
        if (weak && topic != null) reasons += (parts["weak"]!! + 8) to "Weak topic detected (confidence ${topic.confidence}%)"
        if (examBonus > 0 && exam != null) reasons += (examBonus + 4) to "Exam in ${days(ceil(exam).toInt())}"
        if (parts["neglect"]!! > 4 && mod != null) reasons += parts["neglect"]!! to "${mod.name} not studied for ${days(ds.toInt())}"
        if (parts["dependency"]!! > 0) reasons += (parts["dependency"]!! + 2) to "Unblocks other tasks"
        if (t.priority >= 4) reasons += 12.0 to "High priority"
        if (t.progress < 30 && t.deadline != null && parts["urgency"]!! >= 8) reasons += 7.0 to "incomplete"
        val txt = reasons.sortedByDescending { it.first }.take(2).joinToString(", ") { it.second }
        val reason = if (txt.isBlank()) "Keeps your plan balanced" else txt.replaceFirstChar { it.uppercase() } + "."
        return Scored(t, parts.values.sum(), parts, reason)
    }

    fun build(input: PlanInput): Plan {
        val now = input.nowMillis
        val today = Dates.epochDay(now, input.zone)
        val ctx = PlanContext(input.modules, input.topics, input.tasks, input.sessions, input.assessments, now)
        val openIds = input.tasks.filter { !it.done }.map { it.id }.toSet()
        val open = input.tasks.filter { !it.done }
        val blocked = open.filter { it.dependsOnTaskId != null && it.dependsOnTaskId in openIds }
        val candidates = open.filter {
            it !in blocked && it.snoozedUntil <= now && it.skippedOnDay != today
        }
        val ranked = candidates.map { score(it, ctx, input.weights, input.weakTopicIds, today) }
            .sortedWith(compareByDescending<Scored> { it.total }.thenBy { it.task.deadline ?: Long.MAX_VALUE })

        val items = mutableListOf<Scored>() to mutableListOf<Int>()
        var used = 0
        var shrunk = false
        val laterTasks = mutableListOf<Task>()
        for (s in ranked) {
            val full = min(remainingMinutes(s.task), 45).let { if (remainingMinutes(s.task) <= 55) remainingMinutes(s.task) else it }
            val gap = if (items.first.isEmpty()) 0 else input.breakMinutes
            if (used + gap + full <= input.availableMinutes) {
                items.first += s; items.second += full; used += gap + full
            } else if (!shrunk) {
                val left = input.availableMinutes - used - gap
                val m = (left / 5) * 5
                if (m >= 10) { items.first += s; items.second += m; used += gap + m; shrunk = true } else laterTasks += s.task
            } else laterTasks += s.task
        }
        val breaks = if (items.first.size > 1) (items.first.size - 1) * input.breakMinutes else 0
        val work = items.second.sum()

        // Place items into free windows around fixed classes.
        val dow = Dates.dow(now, input.zone)
        val nowMin = Dates.minuteOfDay(now, input.zone)
        val from = max(input.prefStartMin, ((nowMin + 4) / 5) * 5)
        val windows = TimetableUtils.freeWindows(input.events, dow, from, input.prefEndMin)
        var cursor = 0
        val planItems = items.first.mapIndexed { i, s ->
            val m = items.second[i]
            var slot: Pair<Int, Int>? = null
            for (wd in windows) {
                val st = max(cursor, wd.start)
                if (st + m <= wd.end) { slot = st to st + m; break }
            }
            if (slot != null) cursor = slot.second + input.breakMinutes
            PlanItem(s.task, m, s.total, s.reason, slot?.first, slot?.second, m < remainingMinutes(s.task))
        }
        val cur = input.events.firstOrNull { it.day == dow && nowMin >= it.startMin && nowMin < it.endMin }
        return Plan(planItems, laterTasks, blocked, input.availableMinutes, work, breaks, cur)
    }
}
