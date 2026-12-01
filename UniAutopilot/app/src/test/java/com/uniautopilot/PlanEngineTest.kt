package com.uniautopilot

import com.uniautopilot.data.*
import com.uniautopilot.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

private val UTC = ZoneId.of("UTC")
// Monday 30 Nov 2026, 10:00 UTC
private val NOW = LocalDateTime.of(2026, 11, 30, 10, 0).atZone(UTC).toInstant().toEpochMilli()
private const val DAY = Dates.DAY

private fun task(id: Long, days: Double? = null, prio: Int = 3, est: Int = 30, progress: Int = 0, module: Long? = 1L, topic: Long? = null, dep: Long? = null) =
    Task(id = id, title = "T$id", action = "Action $id", moduleId = module, topicId = topic, deadline = days?.let { NOW + (it * DAY).toLong() },
        estimatedMinutes = est, priority = prio, progress = progress, dependsOnTaskId = dep)

private val mods = listOf(UniModule(id = 1, code = "COM1031", name = "Digital Logic"), UniModule(id = 2, code = "COM1032", name = "Computer Architecture"))
private fun input(tasks: List<Task>, avail: Int = 120, events: List<TimetableEvent> = emptyList(), topics: List<Topic> = emptyList(), sessions: List<StudySession> = emptyList(), assessments: List<Assessment> = emptyList()) =
    PlanInput(tasks, mods, topics, emptySet(), events, sessions, assessments, avail, nowMillis = NOW, zone = UTC)

class PlanEngineTest {
    @Test fun deadlineUrgencyGrowsAsDeadlineApproaches() {
        val w = PlanWeights()
        assertTrue(PlanEngine.deadlineUrgency(NOW + DAY, NOW, w) > PlanEngine.deadlineUrgency(NOW + 10 * DAY, NOW, w))
        assertTrue(PlanEngine.deadlineUrgency(NOW + 10 * DAY, NOW, w) > 0)
        assertEquals(w.deadline, PlanEngine.deadlineUrgency(NOW - DAY, NOW, w), 0.0001)
        assertTrue(PlanEngine.deadlineUrgency(null, NOW, w) < PlanEngine.deadlineUrgency(NOW + 30 * DAY, NOW, w) + 5)
    }

    @Test fun overdueDetection() {
        assertTrue(PlanEngine.isOverdue(task(1, -1.0), NOW))
        assertFalse(PlanEngine.isOverdue(task(2, 1.0), NOW))
        assertFalse(PlanEngine.isOverdue(task(3, -1.0).copy(done = true), NOW))
        assertFalse(PlanEngine.isOverdue(task(4, null), NOW))
        assertEquals(3, PlanEngine.overdueDays(task(5, -2.5), NOW))
    }

    @Test fun overdueTaskOutranksSimilarFutureTask() {
        val plan = PlanEngine.build(input(listOf(task(1, 3.0), task(2, -1.0))))
        assertEquals(2L, plan.items.first().task.id)
        assertTrue(plan.items.first().reason.startsWith("Overdue"))
    }

    @Test fun urgentHighPriorityFirst() {
        val plan = PlanEngine.build(input(listOf(task(1, 20.0, prio = 2), task(2, 2.0, prio = 5), task(3, null, prio = 1))))
        assertEquals(listOf(2L, 1L, 3L), plan.items.map { it.task.id })
    }

    @Test fun neverSchedulesMoreThanAvailableTime() {
        val tasks = (1L..8L).map { task(it, it.toDouble(), est = 20 + (it * 7 % 40).toInt()) }
        for (avail in 10..300 step 5) {
            val p = PlanEngine.build(input(tasks, avail))
            assertTrue("avail=$avail used=${p.workMinutes + p.breakMinutes}", p.workMinutes + p.breakMinutes <= avail)
        }
    }

    @Test fun lessTimeProducesSmallerPlan() {
        val tasks = (1L..5L).map { task(it, it.toDouble(), est = 40) }
        val big = PlanEngine.build(input(tasks, 240)); val small = PlanEngine.build(input(tasks, 45))
        assertTrue(small.items.size < big.items.size)
        assertTrue(small.workMinutes <= 45)
    }

    @Test fun bigTaskIsBrokenIntoBlocks() {
        val p = PlanEngine.build(input(listOf(task(1, 2.0, est = 180)), 240))
        assertEquals(45, p.items.first().minutes)
        assertTrue(p.items.first().partial)
    }

    @Test fun plannedSlotsNeverOverlapClasses() {
        val ev = listOf(TimetableEvent(day = 1, startMin = 10 * 60, endMin = 12 * 60), TimetableEvent(day = 1, startMin = 14 * 60, endMin = 15 * 60))
        val p = PlanEngine.build(input((1L..4L).map { task(it, it.toDouble(), est = 45) }, 240, ev))
        assertNotNull(p.currentClass)
        p.items.filter { it.startMin != null }.forEach { i -> ev.forEach { e -> assertTrue(i.endMin!! <= e.startMin || i.startMin!! >= e.endMin) } }
    }

    @Test fun planRebuildsAfterCompleteSkipAndSnooze() {
        val tasks = listOf(task(1, 1.0, prio = 5), task(2, 2.0), task(3, 5.0))
        val first = PlanEngine.build(input(tasks)).items.first().task.id
        assertEquals(1L, first)
        val done = PlanEngine.build(input(tasks.map { if (it.id == 1L) it.copy(done = true) else it }))
        assertFalse(done.items.any { it.task.id == 1L }); assertEquals(2L, done.items.first().task.id)
        val skipped = PlanEngine.build(input(tasks.map { if (it.id == 1L) it.copy(skippedOnDay = Dates.epochDay(NOW, UTC)) else it }))
        assertFalse(skipped.items.any { it.task.id == 1L })
        val snoozed = PlanEngine.build(input(tasks.map { if (it.id == 1L) it.copy(snoozedUntil = NOW + 3_600_000) else it }))
        assertFalse(snoozed.items.any { it.task.id == 1L })
    }

    @Test fun blockedTasksWaitForDependencies() {
        val p = PlanEngine.build(input(listOf(task(1, 3.0), task(2, 1.0, dep = 1L))))
        assertEquals(listOf(1L), p.items.map { it.task.id }); assertEquals(1, p.blocked.size)
        val unblocked = PlanEngine.build(input(listOf(task(1, 3.0).copy(done = true), task(2, 1.0, dep = 1L))))
        assertEquals(2L, unblocked.items.first().task.id)
    }

    @Test fun neglectedModuleGetsBoost() {
        val sessions = listOf(StudySession(moduleId = 1, startedAt = NOW - DAY, minutes = 60))
        val p = PlanEngine.build(input(listOf(task(1, null, module = 1), task(2, null, module = 2)), sessions = sessions))
        assertEquals(2L, p.items.first().task.id)
    }

    @Test fun weakTopicBoostsScore() {
        val weak = Topic(id = 7, moduleId = 1, name = "Karnaugh maps", confidence = 20)
        val strong = Topic(id = 8, moduleId = 1, name = "Recursion", confidence = 95)
        val p = PlanEngine.build(input(listOf(task(1, null, topic = 8), task(2, null, topic = 7)), topics = listOf(weak, strong)))
        assertEquals(2L, p.items.first().task.id)
    }

    @Test fun repeatedSkipsLowerScoreButStayInPlan() {
        val p = PlanEngine.build(input(listOf(task(1, 5.0).copy(skipCount = 4), task(2, 5.0))))
        assertEquals(2L, p.items.first().task.id); assertEquals(2, p.items.size)
    }

    @Test fun weightsAreConfigurable() {
        val tasks = listOf(task(1, 1.0, prio = 1), task(2, 30.0, prio = 5))
        assertEquals(1L, PlanEngine.build(input(tasks)).items.first().task.id)
        val noUrgency = input(tasks).copy(weights = PlanWeights(deadline = 0.0, impactPerPriority = 20.0))
        assertEquals(2L, PlanEngine.build(noUrgency).items.first().task.id)
    }
}

class TimetableTest {
    private fun ev(d: Int, s: Int, e: Int) = TimetableEvent(day = d, startMin = s, endMin = e, moduleCode = "X")
    @Test fun overlapDetection() {
        assertTrue(TimetableUtils.overlaps(ev(1, 540, 660), ev(1, 600, 720)))
        assertFalse(TimetableUtils.overlaps(ev(1, 540, 600), ev(1, 600, 660)))
        assertFalse(TimetableUtils.overlaps(ev(1, 540, 660), ev(2, 540, 660)))
        assertEquals(1, TimetableUtils.conflicts(listOf(ev(1, 540, 660), ev(1, 600, 700), ev(2, 600, 700))).size)
    }
    @Test fun freeWindowsSkipClasses() {
        val w = TimetableUtils.freeWindows(listOf(ev(1, 600, 720), ev(1, 840, 900)), 1, 540, 1260)
        assertEquals(listOf(Window(540, 600), Window(720, 840), Window(900, 1260)), w)
    }
}

class WeakTopicAndRevisionTest {
    private val t = Topic(id = 1, moduleId = 1, name = "Karnaugh maps", confidence = 30, mistakes = 2)
    @Test fun detectsWeakTopics() {
        assertTrue(WeakTopics.isWeak(t, NOW))
        assertFalse(WeakTopics.isWeak(t.copy(confidence = 80, mistakes = 0), NOW))
        assertFalse(WeakTopics.isWeak(t.copy(mastered = true), NOW))
        assertTrue(WeakTopics.isWeak(t.copy(confidence = 80, mistakes = 0), NOW, manual = true))
        assertTrue(WeakTopics.isWeak(t.copy(confidence = 65, mistakes = 0, lastStudiedAt = NOW - 30 * DAY), NOW))
        val sorted = WeakTopics.detect(listOf(t.copy(id = 2, confidence = 45), t), emptySet(), NOW)
        assertEquals(1L, sorted.first().id)
    }
    @Test fun revisionSessionsAreSpecific() {
        for (seed in 0..6) {
            val s = RevisionPlanner.generate(t, "Digital Logic", 60, seed)!!
            assertTrue(s.action.contains("Karnaugh maps")); assertTrue(s.minutes in 15..40)
            assertFalse(s.action.equals("Study Digital Logic", true))
        }
    }
    @Test fun revisionRespectsAvailableTime() {
        assertNull(RevisionPlanner.generate(t, "DL", 10))
        assertTrue(RevisionPlanner.generate(t, "DL", 20)!!.minutes <= 20)
        assertTrue(RevisionPlanner.generate(t, "DL", 30)!!.minutes <= 30)
    }
}

class ProgressAndNeglectTest {
    @Test fun weightedGrade() {
        val a = listOf(Assessment(moduleId = 1, title = "a", dueAt = 0, weightPct = 20, score = 80), Assessment(moduleId = 1, title = "b", dueAt = 0, weightPct = 60, score = 60), Assessment(moduleId = 1, title = "c", dueAt = 0, weightPct = 20))
        assertEquals(65.0, Progress.weightedGrade(a)!!, 0.001)
        assertNull(Progress.weightedGrade(listOf(a[2])))
    }
    @Test fun taskProgressAverages() {
        assertEquals(0.5f, Progress.taskProgress(listOf(task(1).copy(done = true), task(2))), 0.001f)
        assertEquals(0f, Progress.taskProgress(emptyList()), 0.001f)
    }
    @Test fun detectsNeglectedModuleWithExam() {
        val sessions = listOf(StudySession(moduleId = 2, startedAt = NOW - 10 * DAY, minutes = 30))
        val ass = listOf(Assessment(moduleId = 2, title = "CA exam", type = "exam", dueAt = NOW + 18 * DAY))
        val ctx = PlanContext(mods, emptyList(), emptyList(), sessions, ass, NOW)
        val n = NeglectDetector.detect(ctx, emptySet(), emptyList()).first { it.kind == "module" }
        assertTrue(n.message.contains("10 days")); assertTrue(n.message.contains("18 days"))
    }
    @Test fun detectsOverdueAndApproachingDeadlines() {
        val tasks = listOf(task(1, -2.0), task(2, 2.0, progress = 10))
        val ctx = PlanContext(mods, emptyList(), tasks, emptyList(), emptyList(), NOW)
        val kinds = NeglectDetector.detect(ctx, emptySet(), emptyList()).map { it.kind }
        assertTrue("overdue" in kinds); assertTrue("deadline" in kinds)
    }
    @Test fun unhandledEmailIsFlagged() {
        val ctx = PlanContext(mods, emptyList(), emptyList(), emptyList(), emptyList(), NOW)
        val n = NeglectDetector.detect(ctx, emptySet(), listOf(ImportedEmail(id = 1, title = "Lab", replyRequired = true)))
        assertTrue(n.any { it.kind == "email" })
    }
}

class WeeklyReportTest {
    @Test fun generatesReport() {
        val monday = Dates.mondayOf(NOW, UTC)
        val start = Dates.startOfDay(monday, UTC)
        val tasks = listOf(
            task(1, null).copy(done = true, completedAt = start + DAY),
            task(2, null).copy(done = true, completedAt = start + 2 * DAY),
            task(3, -0.5, prio = 4), // overdue
            task(4, 2.0).copy(lastSkippedAt = start + DAY),
        )
        val sessions = listOf(StudySession(moduleId = 1, startedAt = start + DAY, minutes = 45), StudySession(moduleId = 1, startedAt = start + 2 * DAY, minutes = 20, completed = false))
        val r = WeeklyReportGenerator.generate(monday, NOW, tasks, mods, emptyList(), sessions, emptyList(), emptyList(), emptySet(), zone = UTC)
        assertEquals(2, r.completed); assertEquals(1, r.overdue); assertEquals(1, r.skipped); assertEquals(1, r.missedSessions)
        assertTrue(r.planned >= r.completed); assertFalse(r.onTrack)
        assertTrue(r.minutesByModule.contains("Digital Logic: 65 min"))
        assertTrue(r.mondayPriorities.isNotBlank()); assertTrue(r.summary.startsWith("You completed 2 of"))
        assertTrue(r.mondayTaskIds.split(",").size <= 3)
    }
}
