package com.uniautopilot.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    @Query("SELECT * FROM UserProfile WHERE id = 1") fun profile(): Flow<UserProfile?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveProfile(p: UserProfile)

    @Query("SELECT * FROM UniModule ORDER BY name") fun modules(): Flow<List<UniModule>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveModule(m: UniModule): Long
    @Query("SELECT COUNT(*) FROM UniModule") suspend fun moduleCount(): Int

    @Query("SELECT * FROM Topic ORDER BY name") fun topics(): Flow<List<Topic>>
    @Query("SELECT * FROM Topic WHERE id = :id") suspend fun topicById(id: Long): Topic?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveTopic(t: Topic): Long

    @Query("SELECT * FROM Task ORDER BY id") fun tasks(): Flow<List<Task>>
    @Query("SELECT * FROM Task WHERE id = :id") suspend fun taskById(id: Long): Task?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveTask(t: Task): Long
    @Delete suspend fun deleteTask(t: Task)

    @Query("SELECT * FROM Subtask ORDER BY id") fun subtasks(): Flow<List<Subtask>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveSubtask(s: Subtask): Long

    @Query("SELECT * FROM Assessment ORDER BY dueAt") fun assessments(): Flow<List<Assessment>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveAssessment(a: Assessment): Long

    @Query("SELECT * FROM TimetableEvent ORDER BY day, startMin") fun events(): Flow<List<TimetableEvent>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveEvent(e: TimetableEvent): Long
    @Query("DELETE FROM TimetableEvent") suspend fun clearEvents()

    @Query("SELECT * FROM StudySession ORDER BY startedAt DESC") fun sessions(): Flow<List<StudySession>>
    @Insert suspend fun saveSession(s: StudySession): Long

    @Query("SELECT * FROM WeakTopic") fun weakTopics(): Flow<List<WeakTopic>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveWeak(w: WeakTopic): Long
    @Query("DELETE FROM WeakTopic WHERE topicId = :topicId") suspend fun deleteWeak(topicId: Long)

    @Query("SELECT * FROM ImportedEmail ORDER BY receivedAt DESC") fun emails(): Flow<List<ImportedEmail>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveEmail(e: ImportedEmail): Long
    @Query("UPDATE ImportedEmail SET handled = 1 WHERE taskId = :taskId") suspend fun markEmailHandledByTask(taskId: Long)

    @Query("SELECT * FROM ImportedAnnouncement ORDER BY createdAt DESC") fun announcements(): Flow<List<ImportedAnnouncement>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveAnnouncement(a: ImportedAnnouncement): Long

    @Query("SELECT * FROM WeeklyReport ORDER BY createdAt DESC") fun reports(): Flow<List<WeeklyReport>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveReport(r: WeeklyReport): Long

    @Query("SELECT * FROM NotificationSetting WHERE id = 1") fun notif(): Flow<NotificationSetting?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveNotif(n: NotificationSetting)
}

@Database(
    entities = [
        UserProfile::class, UniModule::class, Topic::class, Task::class, Subtask::class, Assessment::class,
        TimetableEvent::class, StudySession::class, WeakTopic::class, ImportedEmail::class,
        ImportedAnnouncement::class, WeeklyReport::class, NotificationSetting::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao
}
