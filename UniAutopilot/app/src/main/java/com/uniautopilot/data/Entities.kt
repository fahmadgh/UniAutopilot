package com.uniautopilot.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity
data class UserProfile(
    @PrimaryKey val id: Int = 1,
    val name: String = "Alex",
    val course: String = "Computer Science and Electronic Engineering",
    val defaultMinutes: Int = 180,
    val availableMinutes: Int = 180,
    val availableDay: Long = 0,
    val preferredStartMin: Int = 9 * 60,
    val preferredEndMin: Int = 21 * 60,
    val ackReportId: Long = 0,
)

@Entity
data class UniModule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val code: String,
    val name: String,
    val importance: Int = 3,
    val targetGrade: Int = 70,
    val pageUrl: String = "",
    val pageText: String = "",
)

@Entity
data class Topic(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val moduleId: Long,
    val name: String,
    val confidence: Int = 50,
    val lastStudiedAt: Long = 0,
    val studyMinutes: Int = 0,
    val mistakes: Int = 0,
    val skipCount: Int = 0,
    val mastered: Boolean = false,
    val quizScore: Int = -1,
)

@Entity
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val action: String = "",
    val moduleId: Long? = null,
    val topicId: Long? = null,
    val assessmentId: Long? = null,
    val description: String = "",
    val notes: String = "",
    val deadline: Long? = null,
    val estimatedMinutes: Int = 30,
    val priority: Int = 3,
    val progress: Int = 0,
    val dependsOnTaskId: Long? = null,
    /** coursework, revision, reading, email, personal, goal, exam */
    val type: String = "coursework",
    val source: String = "manual",
    val done: Boolean = false,
    val completedAt: Long = 0,
    val skipCount: Int = 0,
    val skipReason: String = "",
    val lastSkippedAt: Long = 0,
    val skippedOnDay: Long = -1,
    val snoozedUntil: Long = 0,
    val pinnedOn: Long = -1,
    val createdAt: Long = 0,
) {
    val display: String get() = action.ifBlank { title }
}

@Entity
data class Subtask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val title: String,
    val done: Boolean = false,
)

@Entity
data class Assessment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val moduleId: Long,
    val title: String,
    /** exam or coursework */
    val type: String = "coursework",
    val dueAt: Long,
    val weightPct: Int = 20,
    val score: Int = -1,
)

@Entity
data class TimetableEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val moduleId: Long? = null,
    val moduleCode: String = "",
    val title: String = "",
    /** 1 = Monday ... 7 = Sunday */
    val day: Int,
    val startMin: Int,
    val endMin: Int,
    val room: String = "",
    val classType: String = "Lecture",
    val weeks: String = "",
)

@Entity
data class StudySession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long? = null,
    val moduleId: Long? = null,
    val topicId: Long? = null,
    val startedAt: Long,
    val minutes: Int,
    val completed: Boolean = true,
    val notes: String = "",
)

@Entity
data class WeakTopic(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val topicId: Long,
    val moduleId: Long,
    val reason: String = "",
    val manual: Boolean = false,
    val flaggedAt: Long = 0,
)

@Entity
data class ImportedEmail(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val sender: String = "",
    val body: String = "",
    val moduleCode: String = "",
    val action: String = "",
    val deadline: Long? = null,
    val type: String = "announcement",
    val links: String = "",
    val replyRequired: Boolean = false,
    val handled: Boolean = false,
    val receivedAt: Long = 0,
    val taskId: Long? = null,
)

@Entity
data class ImportedAnnouncement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val moduleId: Long? = null,
    val title: String,
    val body: String = "",
    val source: String = "manual",
    val createdAt: Long = 0,
)

@Entity
data class WeeklyReport(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val weekStartDay: Long,
    val createdAt: Long,
    val planned: Int,
    val completed: Int,
    val missed: Int,
    val skipped: Int,
    val overdue: Int,
    val missedSessions: Int,
    val unansweredEmails: Int,
    val onTrack: Boolean,
    val summary: String,
    val urgentText: String,
    val neglectedText: String,
    val weakText: String,
    val minutesByModule: String,
    val mondayPriorities: String,
    val mondayTaskIds: String,
    val acknowledged: Boolean = false,
)

@Entity
data class NotificationSetting(
    @PrimaryKey val id: Int = 1,
    val classes: Boolean = true,
    val deadlines: Boolean = true,
    val study: Boolean = true,
    val emails: Boolean = true,
    val overdue: Boolean = true,
    val weekly: Boolean = true,
    val leadMinutes: Int = 15,
)
