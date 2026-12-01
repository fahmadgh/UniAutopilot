package com.uniautopilot.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.uniautopilot.data.UniRepository
import com.uniautopilot.domain.Dates
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

object Scheduler {
    fun schedule(c: Context) {
        val wm = WorkManager.getInstance(c)
        wm.enqueueUniquePeriodicWork("reminders", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ReminderWorker>(15, TimeUnit.MINUTES).build())
        scheduleWeekly(c)
    }

    /** Next Sunday 18:00 local time. */
    fun scheduleWeekly(c: Context) {
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.now(zone)
        var next = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).withHour(18).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusWeeks(1)
        val delay = java.time.Duration.between(now, next).toMillis()
        WorkManager.getInstance(c).enqueueUniqueWork("weekly_report", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<WeeklyReportWorker>().setInitialDelay(delay, TimeUnit.MILLISECONDS).build())
    }
}

@HiltWorker
class WeeklyReportWorker @AssistedInject constructor(
    @Assisted private val ctx: Context, @Assisted params: WorkerParameters, private val repo: UniRepository,
) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val report = repo.generateWeeklyReport()
        if (repo.snapshot.first().notif.weekly)
            Notifier.post(ctx, 9001, Notifier.CH_REPORT, "Your weekly damage report",
                "${report.summary}\nMonday's priorities:\n${report.mondayPriorities}")
        Scheduler.scheduleWeekly(ctx)
        return Result.success()
    }
}

/** Runs every ~15 minutes; notifies sparingly (deduped, max 3 per day). */
@HiltWorker
class ReminderWorker @AssistedInject constructor(
    @Assisted private val ctx: Context, @Assisted params: WorkerParameters, private val repo: UniRepository,
) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val prefs = ctx.getSharedPreferences("notified", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val today = Dates.epochDay(now)
        val countKey = "count_$today"
        var count = prefs.getInt(countKey, 0)
        fun once(key: String, channel: String, id: Int, title: String, text: String) {
            if (count >= 3 || prefs.getBoolean(key, false)) return
            Notifier.post(ctx, id, channel, title, text)
            prefs.edit().putBoolean(key, true).putInt(countKey, ++count).apply()
        }
        val s = repo.snapshot.first()
        val b = repo.bundle(s, now)
        val n = s.notif
        val nowMin = Dates.minuteOfDay(now)
        val dow = Dates.dow(now)

        if (n.classes) s.events.filter { it.day == dow && it.startMin - nowMin in 0..(n.leadMinutes + 14) }.forEach {
            once("cls_${it.id}_$today", Notifier.CH_CLASS, 100 + it.id.toInt(), "${it.classType} soon: ${it.title}", "${Dates.fmtTime(it.startMin)}${if (it.room.isNotBlank()) " in ${it.room}" else ""}")
        }
        if (n.study) {
            val first = b.plan.items.firstOrNull()
            if (first != null && nowMin in 8 * 60..11 * 60)
                once("next_$today", Notifier.CH_PLAN, 200, "Today's first action", "${first.task.display} — ${first.minutes} minutes")
            b.plan.items.firstOrNull { it.startMin != null && it.startMin - nowMin in 0..14 }?.let {
                once("study_${it.task.id}_$today", Notifier.CH_PLAN, 300 + it.task.id.toInt(), "Study session starting", "${it.task.display} (${it.minutes} min)")
            }
        }
        if (n.deadlines) s.tasks.filter { !it.done && it.deadline != null && it.deadline > now && it.deadline - now < Dates.DAY }.take(1).forEach {
            once("dl_${it.id}_$today", Notifier.CH_PLAN, 400 + it.id.toInt(), "Due within 24 hours", it.display)
        }
        if (n.overdue) {
            val over = s.tasks.count { !it.done && it.deadline != null && it.deadline < now }
            if (over > 0 && nowMin >= 9 * 60) once("overdue_$today", Notifier.CH_PLAN, 500, "$over overdue task${if (over > 1) "s" else ""}", "Open Uni Autopilot to clear them.")
        }
        if (n.emails) s.emails.firstOrNull { !it.handled && now - it.receivedAt > Dates.DAY }?.let {
            once("email_${it.id}", Notifier.CH_PLAN, 600 + it.id.toInt(), "Email still needs action", it.title)
        }
        return Result.success()
    }
}
