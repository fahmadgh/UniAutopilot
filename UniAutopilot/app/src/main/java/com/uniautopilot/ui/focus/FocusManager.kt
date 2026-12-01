package com.uniautopilot.ui.focus

import android.content.Context
import android.os.SystemClock
import com.uniautopilot.work.Notifier
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class FocusState(
    val taskId: Long? = null,
    val totalSec: Int = 0,
    val remainingSec: Int = 0,
    val running: Boolean = false,
    val finished: Boolean = false,
    val startedAtWall: Long = 0,
) {
    val elapsedSec: Int get() = (totalSec - remainingSec).coerceAtLeast(0)
    val active: Boolean get() = taskId != null
}

@Singleton
class FocusManager @Inject constructor(@ApplicationContext private val ctx: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(FocusState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var endAt = 0L

    fun start(taskId: Long, minutes: Int) {
        job?.cancel()
        val total = minutes * 60
        _state.value = FocusState(taskId, total, total, running = true, startedAtWall = System.currentTimeMillis())
        run(total * 1000L)
    }

    private fun run(remainingMs: Long) {
        job?.cancel()
        endAt = SystemClock.elapsedRealtime() + remainingMs
        job = scope.launch {
            while (true) {
                val left = endAt - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    _state.value = _state.value.copy(remainingSec = 0, running = false, finished = true)
                    Notifier.post(ctx, 700, Notifier.CH_PLAN, "Focus session complete", "Nice work. Open Uni Autopilot to record it.")
                    break
                }
                _state.value = _state.value.copy(remainingSec = ((left + 999) / 1000).toInt())
                delay(200)
            }
        }
    }

    fun pause() { if (_state.value.running) { job?.cancel(); _state.value = _state.value.copy(running = false) } }
    fun resume() { val s = _state.value; if (s.active && !s.running && !s.finished) { _state.value = s.copy(running = true); run(s.remainingSec * 1000L) } }
    fun addMinutes(m: Int) {
        val s = _state.value; if (!s.active) return
        val add = m * 60
        _state.value = s.copy(totalSec = s.totalSec + add, remainingSec = s.remainingSec + add, finished = false)
        if (s.running || s.finished) { _state.value = _state.value.copy(running = true); run(_state.value.remainingSec * 1000L) }
    }
    fun reset() { job?.cancel(); _state.value = FocusState() }
}
