package com.uniautopilot.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.uniautopilot.data.PlanBundle
import com.uniautopilot.data.UniRepository
import com.uniautopilot.data.WeeklyReport
import com.uniautopilot.domain.Dates
import com.uniautopilot.domain.NeglectItem
import com.uniautopilot.domain.PlanItem
import com.uniautopilot.ui.Celebration
import com.uniautopilot.ui.focus.FocusManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(private val repo: UniRepository, private val focus: FocusManager) : ViewModel() {
    val ui: StateFlow<PlanBundle?> = combine(repo.planBundle, repo.ready) { b, r -> if (r) b else null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val celebrations = MutableSharedFlow<Celebration>(extraBufferCapacity = 4)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private fun run(block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (e: Exception) { messages.emit("Something went wrong: ${e.message ?: "unknown error"}") }
    }

    fun start(item: PlanItem) { focus.start(item.task.id, item.minutes) }

    fun complete(item: PlanItem) = run {
        val t = item.task
        val major = t.priority >= 4 || t.estimatedMinutes >= 45 || (t.deadline != null && t.deadline - System.currentTimeMillis() < 5 * Dates.DAY)
        repo.completeTask(t, item.minutes)
        celebrations.emit(Celebration(major))
    }

    fun skip(item: PlanItem, reason: String) = run { repo.skipTask(item.task, reason); messages.emit("Skipped (${reason.lowercase()}). Plan rebuilt.") }
    fun snooze(item: PlanItem) = run { repo.snoozeTask(item.task); messages.emit("Snoozed for 2 hours. Plan rebuilt.") }
    fun add15(item: PlanItem) = run { repo.addMinutes(item.task, 15) }
    fun setDuration(item: PlanItem, minutes: Int) = run { repo.setDuration(item.task, minutes) }
    fun setAvailable(minutes: Int) = run { repo.setAvailable(minutes); messages.emit("Plan rebuilt for ${minutes} minutes.") }
    fun rebuild() = run { repo.rebuildPlan(); messages.emit("Plan rebuilt.") }
    fun addNeglect(n: NeglectItem) = run { repo.addNeglectToPlan(n); messages.emit("Added to today's plan.") }
    fun acknowledge(r: WeeklyReport) = run { repo.acknowledgeReport(r) }
    fun mondayPlan(r: WeeklyReport) = run { repo.buildMondayPlan(r); messages.emit("Monday's priorities pinned.") }
}
