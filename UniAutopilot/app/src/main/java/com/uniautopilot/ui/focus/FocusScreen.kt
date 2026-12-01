package com.uniautopilot.ui.focus

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.uniautopilot.data.Task
import com.uniautopilot.data.UniModule
import com.uniautopilot.data.UniRepository
import com.uniautopilot.domain.PlanItem
import com.uniautopilot.ui.*
import com.uniautopilot.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FocusUi(val state: FocusState, val task: Task?, val module: UniModule?, val next: PlanItem?)
data class SessionSummary(val title: String, val minutes: Int, val completed: Boolean)

@HiltViewModel
class FocusViewModel @Inject constructor(private val repo: UniRepository, private val focus: FocusManager) : ViewModel() {
    val ui: StateFlow<FocusUi?> = combine(focus.state, repo.planBundle) { s, b ->
        val task = b.snap.tasks.find { it.id == s.taskId }
        FocusUi(s, task, b.snap.modules.find { it.id == task?.moduleId }, b.plan.items.firstOrNull { it.task.id != s.taskId })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val summary = MutableStateFlow<SessionSummary?>(null)
    val celebrations = MutableSharedFlow<Celebration>(extraBufferCapacity = 2)

    fun pause() = focus.pause()
    fun resume() = focus.resume()
    fun add15() = focus.addMinutes(15)
    fun startItem(i: PlanItem) { summary.value = null; focus.start(i.task.id, i.minutes) }
    fun dismissSummary() { summary.value = null }
    fun abandon() = focus.reset()

    fun finish(completed: Boolean, notes: String) {
        val u = ui.value ?: return
        val task = u.task ?: return
        val minutes = maxOf(1, (u.state.elapsedSec + 30) / 60)
        val started = u.state.startedAtWall
        viewModelScope.launch {
            if (completed) repo.completeTask(task, minutes, notes, started) else repo.logPartialSession(task, minutes, notes)
            focus.reset()
            summary.value = SessionSummary(task.display, minutes, completed)
            if (completed) celebrations.emit(Celebration(task.priority >= 4 || task.estimatedMinutes >= 45))
        }
    }
}

private fun mmss(sec: Int) = "%02d:%02d".format(sec / 60, sec % 60)

@Composable
fun FocusScreen(onHome: () -> Unit, vm: FocusViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val summary by vm.summary.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    var celebrate by remember { mutableStateOf<Celebration?>(null) }
    var notes by remember { mutableStateOf("") }
    var confirmAbandon by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.celebrations.collect { haptic.performHapticFeedback(HapticFeedbackType.LongPress); celebrate = it } }
    val u = ui

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp).widthIn(max = 640.dp).align(Alignment.TopCenter),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Focus", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.align(Alignment.Start))
            when {
                u == null -> { Skeleton(300) }
                summary != null -> SummaryView(summary!!, u.next, onStart = { vm.startItem(it) }, onHome = { vm.dismissSummary(); notes = ""; onHome() })
                u.state.active && u.task != null -> ActiveView(u, notes, { notes = it }, vm, onAbandon = { confirmAbandon = true })
                else -> IdleView(u.next, onStart = { notes = ""; vm.startItem(it) })
            }
        }
        celebrate?.let { CelebrationOverlay(it.major) { celebrate = null } }
    }
    if (confirmAbandon) AlertDialog(onDismissRequest = { confirmAbandon = false }, title = { Text("Abandon this session?") },
        text = { Text("The timer stops and nothing is recorded.") },
        confirmButton = { TextButton({ vm.abandon(); confirmAbandon = false }) { Text("Abandon", color = Danger) } },
        dismissButton = { TextButton({ confirmAbandon = false }) { Text("Keep going") } })
}

@Composable
private fun IdleView(next: PlanItem?, onStart: (PlanItem) -> Unit) {
    UCard(brush = MissionBrush) {
        Label("READY TO FOCUS?")
        if (next == null) EmptyState("Nothing queued", "Add a task or rebuild your plan on Home.")
        else {
            Text(next.task.display, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp))
            Text("${fmtMin(next.minutes)} · ${next.reason}", color = Color(0xFFBFEFE3), modifier = Modifier.padding(top = 4.dp))
            Button({ onStart(next) }, Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) {
                Icon(Icons.Rounded.PlayArrow, null); Text("Start focus session")
            }
        }
    }
}

@Composable
private fun ActiveView(u: FocusUi, notes: String, onNotes: (String) -> Unit, vm: FocusViewModel, onAbandon: () -> Unit) {
    val s = u.state
    val task = u.task!!
    val reduced = rememberReducedMotion()
    val frac by animateFloatAsState(if (s.totalSec == 0) 0f else s.remainingSec / s.totalSec.toFloat(), tween(if (reduced) 0 else 300), label = "ring")
    Label(u.module?.let { "${it.code} · ${it.name}" } ?: "Personal")
    Text(task.display, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 18.dp.toPx(); val inset = w / 2
            val sz = Size(size.width - w, size.height - w)
            drawArc(Color.White.copy(alpha = 0.1f), -90f, 360f, false, Offset(inset, inset), sz, style = Stroke(w, cap = StrokeCap.Round))
            drawArc(Brush.sweepGradient(listOf(Emerald, Teal, Gold, Emerald)), -90f, 360f * frac, false, Offset(inset, inset), sz, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(mmss(s.remainingSec), fontSize = 54.sp, fontWeight = FontWeight.Bold)
            Text(if (s.finished) "Time's up" else if (s.running) "Focusing" else "Paused", color = TextLo)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (s.running) FilledTonalButton({ vm.pause() }) { Icon(Icons.Rounded.Pause, null); Text("Pause") }
        else if (!s.finished) Button({ vm.resume() }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) { Icon(Icons.Rounded.PlayArrow, null); Text("Resume") }
        OutlinedButton({ vm.add15() }) { Text("+15 min") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton({ vm.finish(false, notes) }) { Text("Finish") }
        Button({ vm.finish(true, notes) }) { Icon(Icons.Rounded.Check, null); Text("Mark complete") }
        TextButton(onAbandon) { Text("Abandon", color = Danger) }
    }
    Field("Notes after the session", notes, onNotes, singleLine = false, minLines = 3)

    if (s.finished) AlertDialog(onDismissRequest = {}, title = { Text("Session finished 🎉") },
        text = { Text("Was \"${task.display}\" completed?") },
        confirmButton = { TextButton({ vm.finish(true, notes) }) { Text("Yes, completed") } },
        dismissButton = { Row { TextButton({ vm.add15() }) { Text("+15 min") }; TextButton({ vm.finish(false, notes) }) { Text("Not yet") } } })
}

@Composable
private fun SummaryView(s: SessionSummary, next: PlanItem?, onStart: (PlanItem) -> Unit, onHome: () -> Unit) {
    UCard(brush = MissionBrush) {
        Label(if (s.completed) "TASK COMPLETE" else "SESSION RECORDED")
        Text(s.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 6.dp))
        Text("${s.minutes} min logged. Your plan has been rebuilt.", color = Color(0xFFBFEFE3))
    }
    UCard {
        Label("NEXT RECOMMENDED", Teal)
        if (next == null) Text("You're all clear for today.", modifier = Modifier.padding(top = 6.dp))
        else {
            Text(next.task.display, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
            Text("${fmtMin(next.minutes)} · ${next.reason}", color = TextLo)
            Button({ onStart(next) }, Modifier.padding(top = 10.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) { Text("Start next") }
        }
    }
    OutlinedButton(onHome, Modifier.fillMaxWidth()) { Text("Back to Home") }
}
