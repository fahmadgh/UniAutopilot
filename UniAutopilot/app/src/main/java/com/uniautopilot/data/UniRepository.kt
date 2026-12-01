package com.uniautopilot.data

import com.uniautopilot.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

data class DataSnapshot(
    val profile: UserProfile,
    val modules: List<UniModule>,
    val topics: List<Topic>,
    val tasks: List<Task>,
    val subtasks: List<Subtask>,
    val weak: List<WeakTopic>,
    val events: List<TimetableEvent>,
    val sessions: List<StudySession>,
    val assessments: List<Assessment>,
    val emails: List<ImportedEmail>,
    val announcements: List<ImportedAnnouncement>,
    val reports: List<WeeklyReport>,
    val notif: NotificationSetting,
)

data class DeadlineItem(val title: String, val moduleCode: String, val dueAt: Long, val kind: String, val overdue: Boolean)

data class PlanBundle(
    val snap: DataSnapshot,
    val now: Long,
    val plan: Plan,
    val neglect: List<NeglectItem>,
    val todayEvents: List<TimetableEvent>,
    val deadlines: List<DeadlineItem>,
    val progress: List<ModuleProgress>,
    val overallProgress: Float,
    val gradeSoFar: Double?,
    val availableMinutes: Int,
    val latestReport: WeeklyReport?,
)

object SkipReason {
    const val NO_TIME = "No time"
    const val TOO_DIFFICULT = "Too difficult"
    const val WAITING = "Waiting for information"
    const val NOT_IMPORTANT = "Not important anymore"
    const val NEED_HELP = "Need help"
    val all = listOf(NO_TIME, TOO_DIFFICULT, WAITING, NOT_IMPORTANT, NEED_HELP)
}

@Singleton
class UniRepository @Inject constructor(private val dao: AppDao) {
    private val refresh = MutableStateFlow(0)
    val ready = MutableStateFlow(false)
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private fun now() = System.currentTimeMillis()

    @Suppress("UNCHECKED_CAST")
    private fun build(a: Array<Any?>) = DataSnapshot(
        (a[0] as UserProfile?) ?: UserProfile(), a[1] as List<UniModule>, a[2] as List<Topic>, a[3] as List<Task>,
        a[4] as List<Subtask>, a[5] as List<WeakTopic>, a[6] as List<TimetableEvent>, a[7] as List<StudySession>,
        a[8] as List<Assessment>, a[9] as List<ImportedEmail>, a[10] as List<ImportedAnnouncement>,
        a[11] as List<WeeklyReport>, (a[12] as NotificationSetting?) ?: NotificationSetting(),
    )

    val snapshot: Flow<DataSnapshot> = combine(
        listOf<Flow<Any?>>(
            dao.profile(), dao.modules(), dao.topics(), dao.tasks(), dao.subtasks(), dao.weakTopics(), dao.events(),
            dao.sessions(), dao.assessments(), dao.emails(), dao.announcements(), dao.reports(), dao.notif(),
        ),
    ) { a -> build(a) }

    private val ticker = flow { while (true) { emit(Unit); delay(60_000) } }

    /** Re-emits whenever data changes, every minute, and when [rebuild] is called. */
    val planBundle: Flow<PlanBundle> = combine(snapshot, refresh, ticker) { s, _, _ -> bundle(s, now()) }.flowOn(Dispatchers.Default)

    fun availableMinutes(p: UserProfile, now: Long): Int =
        if (p.availableDay == Dates.epochDay(now, zone)) p.availableMinutes else p.defaultMinutes

    fun bundle(s: DataSnapshot, now: Long): PlanBundle {
        val weakIds = s.weak.filter { it.manual }.map { it.topicId }.toSet()
        val avail = availableMinutes(s.profile, now)
        val plan = PlanEngine.build(PlanInput(s.tasks, s.modules, s.topics, weakIds, s.events, s.sessions, s.assessments,
            avail, s.profile.preferredStartMin, s.profile.preferredEndMin, now, zone))
        val ctx = PlanContext(s.modules, s.topics, s.tasks, s.sessions, s.assessments, now)
        val neglect = NeglectDetector.detect(ctx, weakIds, s.emails)
        val dow = Dates.dow(now, zone)
        val modCode = s.modules.associate { it.id to it.code }
        val dl = s.tasks.filter { !it.done && it.deadline != null }.map {
            DeadlineItem(it.display, modCode[it.moduleId] ?: "", it.deadline!!, it.type, it.deadline!! < now)
        } + s.assessments.filter { it.type == "exam" && it.dueAt > now }.map {
            DeadlineItem(it.title, modCode[it.moduleId] ?: "", it.dueAt, "exam", false)
        }
        val progress = s.modules.map { Progress.forModule(it, s.tasks, s.topics, s.assessments, ctx) }
        val real = s.tasks.filter { it.type != "personal" }
        return PlanBundle(
            s, now, plan, neglect, s.events.filter { it.day == dow }.sortedBy { it.startMin },
            dl.sortedBy { it.dueAt }.take(6), progress, Progress.taskProgress(real),
            Progress.weightedGrade(s.assessments), avail, s.reports.firstOrNull(),
        )
    }

    fun rebuild() { refresh.value += 1 }

    // ---------- plan actions ----------
    suspend fun setAvailable(minutes: Int) {
        val p = snapshot.first().profile
        dao.saveProfile(p.copy(availableMinutes = minutes, availableDay = Dates.epochDay(now(), zone)))
    }

    suspend fun completeTask(t: Task, minutes: Int, notes: String = "", startedAt: Long = now()) {
        val n = now()
        dao.saveSession(StudySession(taskId = t.id, moduleId = t.moduleId, topicId = t.topicId, startedAt = startedAt, minutes = max(1, minutes), completed = true, notes = notes))
        dao.saveTask(t.copy(done = true, progress = 100, completedAt = n))
        touchTopic(t.topicId, minutes, true, n)
        dao.markEmailHandledByTask(t.id)
        ensureRevisionTasks()
    }

    suspend fun logPartialSession(t: Task, minutes: Int, notes: String = "") {
        val n = now()
        dao.saveSession(StudySession(taskId = t.id, moduleId = t.moduleId, topicId = t.topicId, startedAt = n - minutes * 60_000L, minutes = max(1, minutes), completed = false, notes = notes))
        val bump = if (t.estimatedMinutes > 0) minutes * 100 / t.estimatedMinutes else 10
        dao.saveTask(t.copy(progress = min(90, t.progress + bump), notes = if (notes.isBlank()) t.notes else (t.notes + "\n" + notes).trim()))
        touchTopic(t.topicId, minutes, false, n)
    }

    private suspend fun touchTopic(topicId: Long?, minutes: Int, completed: Boolean, now: Long) {
        val tp = topicId?.let { dao.topicById(it) } ?: return
        val conf = if (completed) min(100, tp.confidence + if (tp.confidence < 50) 15 else 10) else tp.confidence
        dao.saveTopic(tp.copy(confidence = conf, lastStudiedAt = now, studyMinutes = tp.studyMinutes + minutes))
        if (conf >= 60) dao.deleteWeak(tp.id)
    }

    suspend fun skipTask(t: Task, reason: String) {
        val n = now()
        var u = t.copy(skipCount = t.skipCount + 1, skipReason = reason, lastSkippedAt = n, skippedOnDay = Dates.epochDay(n, zone))
        when (reason) {
            SkipReason.TOO_DIFFICULT -> u = u.copy(estimatedMinutes = max(15, t.estimatedMinutes / 2), notes = (t.notes + "\nSplit smaller after being skipped as too difficult.").trim())
            SkipReason.WAITING -> u = u.copy(snoozedUntil = n + 2 * Dates.DAY)
            SkipReason.NOT_IMPORTANT -> u = u.copy(priority = 1)
            SkipReason.NEED_HELP -> dao.saveTask(Task(
                title = "Get help with: ${t.display}", action = "Ask your lecturer or a classmate for help with: ${t.display}",
                moduleId = t.moduleId, topicId = t.topicId, deadline = n + 2 * Dates.DAY, estimatedMinutes = 10, priority = 4,
                type = "email", source = "auto", createdAt = n,
            ))
        }
        dao.saveTask(u)
        t.topicId?.let { id -> dao.topicById(id)?.let { dao.saveTopic(it.copy(skipCount = it.skipCount + 1)) } }
    }

    suspend fun snoozeTask(t: Task, hours: Int = 2) { dao.saveTask(t.copy(snoozedUntil = now() + hours * 3_600_000L)) }
    suspend fun addMinutes(t: Task, m: Int = 15) { dao.saveTask(t.copy(estimatedMinutes = t.estimatedMinutes + m)) }
    suspend fun setDuration(t: Task, m: Int) { dao.saveTask(t.copy(estimatedMinutes = m, progress = 0)) }

    /** "Rebuild my plan": clears today's skips and snoozes and recalculates. */
    suspend fun rebuildPlan() {
        val today = Dates.epochDay(now(), zone)
        snapshot.first().tasks.filter { !it.done && (it.snoozedUntil > now() || it.skippedOnDay == today) }
            .forEach { dao.saveTask(it.copy(snoozedUntil = 0, skippedOnDay = -1)) }
        ensureRevisionTasks()
        rebuild()
    }

    suspend fun ensureRevisionTasks() {
        val s = snapshot.first(); val n = now()
        val manual = s.weak.filter { it.manual }.map { it.topicId }.toSet()
        val avail = availableMinutes(s.profile, n)
        for (tp in WeakTopics.detect(s.topics, manual, n).take(3)) {
            if (s.tasks.any { !it.done && it.type == "revision" && it.topicId == tp.id }) continue
            val mod = s.modules.find { it.id == tp.moduleId }
            val sug = RevisionPlanner.generate(tp, mod?.name ?: "", if (avail >= 15) min(avail, 45) else 30, (tp.studyMinutes / 30)) ?: continue
            dao.saveTask(Task(title = sug.title, action = sug.action, moduleId = tp.moduleId, topicId = tp.id, estimatedMinutes = sug.minutes,
                priority = 3, type = "revision", source = "auto", createdAt = n))
        }
    }

    /** Creates (or reuses) a revision task for a topic and pins it to today. Returns the task. */
    suspend fun startRevision(topicId: Long): Task? {
        val tp = dao.topicById(topicId) ?: return null
        val s = snapshot.first(); val n = now()
        val existing = s.tasks.firstOrNull { !it.done && it.type == "revision" && it.topicId == topicId }
        val mod = s.modules.find { it.id == tp.moduleId }
        val avail = availableMinutes(s.profile, n)
        val task = existing ?: run {
            val sug = RevisionPlanner.generate(tp, mod?.name ?: "", max(avail, 30), tp.studyMinutes / 30) ?: return null
            val t = Task(title = sug.title, action = sug.action, moduleId = tp.moduleId, topicId = tp.id, estimatedMinutes = sug.minutes, priority = 3, type = "revision", source = "auto", createdAt = n)
            t.copy(id = dao.saveTask(t))
        }
        val pinned = task.copy(pinnedOn = Dates.epochDay(n, zone), skippedOnDay = -1, snoozedUntil = 0)
        dao.saveTask(pinned)
        return pinned
    }

    suspend fun addNeglectToPlan(item: NeglectItem) {
        val s = snapshot.first(); val n = now(); val today = Dates.epochDay(n, zone)
        when {
            item.taskId != null -> s.tasks.find { it.id == item.taskId }?.let {
                dao.saveTask(it.copy(pinnedOn = today, skippedOnDay = -1, snoozedUntil = 0, estimatedMinutes = if (it.skipCount >= 3) max(15, it.estimatedMinutes / 2) else it.estimatedMinutes))
            }
            item.topicId != null -> startRevision(item.topicId)
            item.moduleId != null -> {
                val topic = s.topics.filter { it.moduleId == item.moduleId && !it.mastered }.minByOrNull { it.confidence }
                if (topic != null) startRevision(topic.id) else {
                    val m = s.modules.find { it.id == item.moduleId }
                    dao.saveTask(Task(title = "${m?.name ?: "Module"}: catch-up review", action = "Review your latest ${m?.name ?: ""} lecture notes and write a five-bullet summary",
                        moduleId = item.moduleId, estimatedMinutes = min(30, max(15, availableMinutes(s.profile, n))), priority = 3, type = "revision", source = "auto", pinnedOn = today, createdAt = n))
                }
            }
        }
    }

    // ---------- reports ----------
    suspend fun acknowledgeReport(r: WeeklyReport) {
        dao.saveReport(r.copy(acknowledged = true))
        dao.saveProfile(snapshot.first().profile.copy(ackReportId = r.id))
    }

    suspend fun buildMondayPlan(r: WeeklyReport) {
        val monday = Dates.mondayOf(now(), zone).let { if (Dates.dow(now(), zone) == 1) it else it + 7 }
        val s = snapshot.first()
        r.mondayTaskIds.split(",").mapNotNull { it.toLongOrNull() }.forEach { id ->
            s.tasks.find { it.id == id && !it.done }?.let { dao.saveTask(it.copy(pinnedOn = monday)) }
        }
        acknowledgeReport(r)
    }

    suspend fun generateWeeklyReport(): WeeklyReport {
        val s = snapshot.first(); val n = now()
        val weak = s.weak.filter { it.manual }.map { it.topicId }.toSet()
        val r = WeeklyReportGenerator.generate(Dates.mondayOf(n, zone), n, s.tasks, s.modules, s.topics, s.sessions, s.assessments, s.emails, weak, s.events, zone)
        val id = dao.saveReport(r)
        return r.copy(id = id)
    }

    // ---------- add / edit ----------
    suspend fun addTask(t: Task, subtasks: List<String>): Long {
        val id = dao.saveTask(t.copy(createdAt = now()))
        subtasks.filter { it.isNotBlank() }.forEach { dao.saveSubtask(Subtask(taskId = id, title = it.trim())) }
        return id
    }
    suspend fun addModule(m: UniModule): Long = dao.saveModule(m)
    suspend fun updateModule(m: UniModule) { dao.saveModule(m) }
    suspend fun addTopic(t: Topic): Long = dao.saveTopic(t)
    suspend fun addAssessment(a: Assessment): Long = dao.saveAssessment(a)
    suspend fun setAssessmentScore(a: Assessment, score: Int) { dao.saveAssessment(a.copy(score = score)) }
    suspend fun addAnnouncement(a: ImportedAnnouncement): Long = dao.saveAnnouncement(a.copy(createdAt = now()))
    suspend fun markEmailHandled(e: ImportedEmail) { dao.saveEmail(e.copy(handled = true)) }
    suspend fun saveNotif(n: NotificationSetting) = dao.saveNotif(n)

    suspend fun rateTopic(t: Topic, confidence: Int) {
        dao.saveTopic(t.copy(confidence = confidence.coerceIn(0, 100), mastered = if (confidence < 85) false else t.mastered))
        if (confidence >= 60) dao.deleteWeak(t.id)
    }
    suspend fun setWeak(t: Topic, weak: Boolean) {
        if (weak) { dao.saveWeak(WeakTopic(topicId = t.id, moduleId = t.moduleId, reason = "Marked weak by you", manual = true, flaggedAt = now())); dao.saveTopic(t.copy(mastered = false)) }
        else dao.deleteWeak(t.id)
        ensureRevisionTasks()
    }
    suspend fun setMastered(t: Topic) { dao.saveTopic(t.copy(mastered = true, confidence = 100)); dao.deleteWeak(t.id) }
    suspend fun recordMistake(t: Topic) { dao.saveTopic(t.copy(mistakes = t.mistakes + 1, confidence = max(0, t.confidence - 5), mastered = false)); ensureRevisionTasks() }

    suspend fun saveTimetable(entries: List<ParsedEntry>, replace: Boolean) {
        if (replace) dao.clearEvents()
        val s = snapshot.first()
        val mods = s.modules.toMutableList()
        for (e in entries) {
            if (e.day == null || !e.validTimes) continue
            var mod = mods.find { it.code.equals(e.code, true) }
            if (mod == null && e.code.isNotBlank()) {
                val m = UniModule(code = e.code.uppercase(), name = e.name.ifBlank { e.code })
                mod = m.copy(id = dao.saveModule(m)); mods += mod
            }
            dao.saveEvent(TimetableEvent(moduleId = mod?.id, moduleCode = e.code.uppercase(), title = e.name.ifBlank { mod?.name ?: e.code },
                day = e.day, startMin = e.startMin!!, endMin = e.endMin!!, room = e.room, classType = e.type.ifBlank { "Lecture" }, weeks = e.weeks))
        }
    }

    suspend fun saveEmail(p: ParsedEmail, body: String, title: String, action: String, deadline: Long?, type: String, replyRequired: Boolean,
                          moduleId: Long?, minutes: Int, createTask: Boolean, source: String = "email") {
        val s = snapshot.first(); val n = now()
        val code = s.modules.find { it.id == moduleId }?.code ?: p.moduleCode ?: ""
        var taskId: Long? = null
        if (createTask) {
            val urgent = deadline != null && deadline - n < 3 * Dates.DAY
            taskId = dao.saveTask(Task(title = action, action = action, moduleId = moduleId, deadline = deadline, estimatedMinutes = minutes,
                priority = if (urgent) 4 else 3, type = if (type == "exam") "coursework" else type.ifBlank { "email" }, source = source, createdAt = n))
        }
        if (source == "email") dao.saveEmail(ImportedEmail(title = title, sender = p.sender, body = body, moduleCode = code, action = action, deadline = deadline,
            type = type, links = p.links.joinToString("\n"), replyRequired = replyRequired, handled = false, receivedAt = n, taskId = taskId))
        else dao.saveAnnouncement(ImportedAnnouncement(moduleId = moduleId, title = title, body = body, source = source, createdAt = n))
    }

    // ---------- demo data ----------
    suspend fun seedIfEmpty() {
        if (dao.moduleCount() > 0) { ready.value = true; return }
        val n = now(); val day = Dates.DAY; val hr = 3_600_000L
        fun at(d: Int, h: Int, m: Int = 0): Long = Dates.startOfDay(Dates.epochDay(n, zone) + d, zone) + h * hr + m * 60_000L
        dao.saveProfile(UserProfile(availableMinutes = 180, availableDay = Dates.epochDay(n, zone)))
        dao.saveNotif(NotificationSetting())
        val dl = dao.saveModule(UniModule(code = "COM1031", name = "Digital Logic", importance = 4, targetGrade = 75))
        val ca = dao.saveModule(UniModule(code = "COM1032", name = "Computer Architecture", importance = 4, targetGrade = 70))
        val pr = dao.saveModule(UniModule(code = "COM1028", name = "Programming", importance = 3, targetGrade = 70))
        val el = dao.saveModule(UniModule(code = "EEE1035", name = "Electronics", importance = 3, targetGrade = 65))
        suspend fun topic(m: Long, name: String, conf: Int, studiedDaysAgo: Int, mistakes: Int = 0, minutes: Int = 0) =
            dao.saveTopic(Topic(moduleId = m, name = name, confidence = conf, lastStudiedAt = if (studiedDaysAgo < 0) 0 else n - studiedDaysAgo * day, mistakes = mistakes, studyMinutes = minutes))
        val tBool = topic(dl, "Boolean algebra", 45, 5, 1, 90); val tKar = topic(dl, "Karnaugh maps", 30, 9, 3, 60)
        topic(dl, "Sequential circuits", 62, 6, 0, 120); val tProp = topic(dl, "Propagation delay", 38, 12, 1, 30)
        val tFde = topic(ca, "Fetch-decode-execute cycle", 35, 10, 2, 45); val tPipe = topic(ca, "Pipelining", 25, 14, 2, 20)
        topic(ca, "Memory hierarchy", 50, 11, 0, 40); topic(ca, "Instruction sets", 58, 13, 0, 50)
        val tPtr = topic(pr, "Pointers", 40, 4, 2, 80); topic(pr, "Recursion", 65, 3, 0, 100); topic(pr, "Arrays and loops", 82, 2, 0, 150); topic(pr, "Debugging", 72, 6, 0, 60)
        topic(el, "Ohm's law and circuits", 72, 7, 0, 110); val tOp = topic(el, "Op-amps", 35, 8, 1, 40); topic(el, "Diodes", 55, 10, 0, 60); topic(el, "Transient RC response", 45, 9, 0, 50)
        dao.saveWeak(WeakTopic(topicId = tKar, moduleId = dl, reason = "Low quiz score", manual = true, flaggedAt = n))
        dao.saveWeak(WeakTopic(topicId = tPipe, moduleId = ca, reason = "Marked weak", manual = true, flaggedAt = n))
        val aLab = dao.saveAssessment(Assessment(moduleId = dl, title = "Digital Logic lab report", dueAt = at(4, 17), weightPct = 20))
        dao.saveAssessment(Assessment(moduleId = dl, title = "Digital Logic exam", type = "exam", dueAt = at(25, 10), weightPct = 60))
        dao.saveAssessment(Assessment(moduleId = ca, title = "Computer Architecture exam", type = "exam", dueAt = at(18, 14), weightPct = 70))
        val aProg = dao.saveAssessment(Assessment(moduleId = pr, title = "Programming coursework 2", dueAt = at(9, 17), weightPct = 30))
        dao.saveAssessment(Assessment(moduleId = pr, title = "Programming exam", type = "exam", dueAt = at(30, 9), weightPct = 50))
        dao.saveAssessment(Assessment(moduleId = pr, title = "Programming coursework 1", dueAt = at(-20, 17), weightPct = 20, score = 74))
        val aEl = dao.saveAssessment(Assessment(moduleId = el, title = "Electronics lab quiz", dueAt = at(6, 12), weightPct = 15))
        dao.saveAssessment(Assessment(moduleId = el, title = "Electronics exam", type = "exam", dueAt = at(28, 14), weightPct = 60))

        val intro = dao.saveTask(Task(title = "Digital Logic report introduction", action = "Write the introduction for the Digital Logic coursework", moduleId = dl, assessmentId = aLab, deadline = at(4, 17), estimatedMinutes = 45, priority = 5, progress = 10, type = "coursework", createdAt = n))
        dao.saveSubtask(Subtask(taskId = intro, title = "Outline the three key points"))
        dao.saveSubtask(Subtask(taskId = intro, title = "Draft two paragraphs"))
        dao.saveSubtask(Subtask(taskId = intro, title = "Proofread and cite"))
        dao.saveTask(Task(title = "Digital Logic report conclusion", action = "Write the conclusion for the Digital Logic report", moduleId = dl, assessmentId = aLab, deadline = at(4, 17), estimatedMinutes = 30, priority = 4, dependsOnTaskId = intro, createdAt = n))
        dao.saveTask(Task(title = "Boolean algebra questions", action = "Complete Boolean algebra questions 1–5", moduleId = dl, topicId = tBool, deadline = at(3, 12), estimatedMinutes = 30, priority = 3, type = "revision", createdAt = n))
        dao.saveTask(Task(title = "Karnaugh map practice", action = "Revise Karnaugh maps and complete five practice questions", moduleId = dl, topicId = tKar, estimatedMinutes = 35, priority = 3, type = "revision", source = "auto", createdAt = n))
        dao.saveTask(Task(title = "Computer Architecture lecture 4", action = "Review Computer Architecture lecture 4 and explain the fetch-decode-execute cycle from memory", moduleId = ca, topicId = tFde, estimatedMinutes = 30, priority = 3, type = "revision", createdAt = n))
        dao.saveTask(Task(title = "Programming brief", action = "Read the coursework brief and highlight the three required deliverables", moduleId = pr, assessmentId = aProg, deadline = at(9, 17), estimatedMinutes = 20, priority = 3, type = "reading", createdAt = n))
        dao.saveTask(Task(title = "Pointer exercises", action = "Complete three pointer exercises without notes", moduleId = pr, topicId = tPtr, deadline = at(6, 17), estimatedMinutes = 40, priority = 3, type = "revision", createdAt = n))
        dao.saveTask(Task(title = "Electronics transient response", action = "Plot the RC transient response and label the rise time", moduleId = el, assessmentId = aEl, deadline = at(6, 12), estimatedMinutes = 40, priority = 3, createdAt = n))
        dao.saveTask(Task(title = "Email lecturer", action = "Email the lecturer about the propagation-delay requirement", moduleId = dl, topicId = tProp, deadline = at(2, 17), estimatedMinutes = 10, priority = 4, type = "email", createdAt = n))
        dao.saveTask(Task(title = "Electronics pre-lab worksheet", action = "Submit the Electronics pre-lab worksheet", moduleId = el, deadline = at(-2, 17), estimatedMinutes = 25, priority = 4, type = "coursework", createdAt = n - 6 * day))
        dao.saveTask(Task(title = "Tutorial sheet 2", action = "Finish Digital Logic tutorial sheet 2", moduleId = dl, deadline = at(-1, 12), estimatedMinutes = 40, priority = 3, skipCount = 3, skipReason = SkipReason.TOO_DIFFICULT, lastSkippedAt = n - 2 * day, type = "coursework", createdAt = n - 8 * day))
        dao.saveTask(Task(title = "Optional reading", action = "Organise optional reading for next week", estimatedMinutes = 20, priority = 1, type = "personal", createdAt = n))
        // Completed work last week
        for ((i, p) in listOf(Triple("Op-amp worksheet", el, -3), Triple("Recursion exercises", pr, -4), Triple("Sequential circuits notes", dl, -5), Triple("Instruction set summary", ca, -12)).withIndex()) {
            dao.saveTask(Task(title = p.first, action = p.first, moduleId = p.second, estimatedMinutes = 30, done = true, progress = 100, completedAt = n + p.third * day, type = "coursework", createdAt = n - 15 * day))
        }
        // Study sessions (Computer Architecture last studied 10 days ago)
        listOf(Triple(dl, -1, 45), Triple(dl, -3, 60), Triple(pr, -2, 50), Triple(pr, -4, 40), Triple(el, -3, 35), Triple(el, -6, 45),
            Triple(ca, -10, 30), Triple(ca, -13, 40), Triple(dl, -5, 40), Triple(pr, -8, 60)).forEach { (m, d, mins) ->
            dao.saveSession(StudySession(moduleId = m, startedAt = n + d * day, minutes = mins, completed = d != -6, notes = ""))
        }
        // Timetable
        fun ev(d: Int, s: Int, e: Int, m: Long, code: String, name: String, room: String, type: String) =
            TimetableEvent(moduleId = m, moduleCode = code, title = name, day = d, startMin = s * 60, endMin = e * 60, room = room, classType = type)
        listOf(ev(1, 9, 11, dl, "COM1031", "Digital Logic", "A101", "Lecture"), ev(1, 14, 16, el, "EEE1035", "Electronics", "Lab 2.01", "Lab"),
            ev(2, 10, 11, ca, "COM1032", "Computer Architecture", "LT1", "Lecture"), ev(3, 9, 11, pr, "COM1028", "Programming", "PC Lab 3", "Lab"),
            ev(3, 13, 14, dl, "COM1031", "Digital Logic", "B204", "Seminar"), ev(4, 11, 13, el, "EEE1035", "Electronics", "LT2", "Lecture"),
            ev(5, 10, 12, ca, "COM1032", "Computer Architecture", "Lab 1.07", "Lab")).forEach { dao.saveEvent(it) }
        dao.saveEmail(ImportedEmail(title = "Reminder: COM1031 lab report", sender = "Dr Patel", body = "Reminder: COM1031 lab report must be submitted by Friday at 5pm. Please make sure Section 2 includes your calculations.",
            moduleCode = "COM1031", action = "Complete and submit Section 2 calculations", deadline = at(4, 17), type = "coursework", replyRequired = false, receivedAt = n - 2 * day))
        dao.saveAnnouncement(ImportedAnnouncement(moduleId = el, title = "Lab 4 moved to Room 3.02", body = "Thursday's Electronics lab moves to Room 3.02.", createdAt = n - day))
        val s = snapshot.first()
        val r = WeeklyReportGenerator.generate(Dates.mondayOf(n, zone) - 7, Dates.startOfDay(Dates.mondayOf(n, zone), zone) - hr * 5, s.tasks, s.modules, s.topics, s.sessions, s.assessments, s.emails, setOf(tKar, tPipe), s.events, zone)
        dao.saveReport(r.copy(createdAt = n - hr))
        ensureRevisionTasks()
        ready.value = true
    }
}
