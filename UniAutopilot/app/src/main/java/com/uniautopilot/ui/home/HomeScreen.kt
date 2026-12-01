package com.uniautopilot.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uniautopilot.data.PlanBundle
import com.uniautopilot.data.SkipReason
import com.uniautopilot.data.UniModule
import com.uniautopilot.data.WeeklyReport
import com.uniautopilot.domain.Dates
import com.uniautopilot.domain.NeglectItem
import com.uniautopilot.domain.PlanItem
import com.uniautopilot.ui.*
import com.uniautopilot.ui.theme.*
import java.time.format.DateTimeFormatter

private sealed interface HomeDialog {
    data class Skip(val item: PlanItem) : HomeDialog
    data class Duration(val item: PlanItem) : HomeDialog
    data class Time(val less: Boolean) : HomeDialog
    object Report : HomeDialog
}

private class HomeActions(
    val start: (PlanItem) -> Unit, val complete: (PlanItem) -> Unit, val skip: (PlanItem) -> Unit, val snooze: (PlanItem) -> Unit,
    val add15: (PlanItem) -> Unit, val edit: (PlanItem) -> Unit, val rebuild: () -> Unit, val time: (Boolean) -> Unit,
    val neglect: (NeglectItem) -> Unit, val report: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onStartFocus: () -> Unit, vm: HomeViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    var celebrate by remember { mutableStateOf<Celebration?>(null) }
    var dialog by remember { mutableStateOf<HomeDialog?>(null) }
    fun tick() = haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)

    LaunchedEffect(Unit) { vm.celebrations.collect { haptic.performHapticFeedback(HapticFeedbackType.LongPress); celebrate = it } }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val actions = HomeActions(
        start = { tick(); vm.start(it); onStartFocus() }, complete = { vm.complete(it) }, skip = { tick(); dialog = HomeDialog.Skip(it) },
        snooze = { tick(); vm.snooze(it) }, add15 = { tick(); vm.add15(it) }, edit = { dialog = HomeDialog.Duration(it) },
        rebuild = { tick(); vm.rebuild() }, time = { dialog = HomeDialog.Time(it) }, neglect = { tick(); vm.addNeglect(it) },
        report = { dialog = HomeDialog.Report },
    )

    Box(Modifier.fillMaxSize()) {
        val b = ui
        if (b == null) HomeSkeleton() else HomeBody(b, actions)
        celebrate?.let { CelebrationOverlay(it.major) { celebrate = null } }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }

    val b = ui
    when (val d = dialog) {
        is HomeDialog.Skip -> AlertDialog(
            onDismissRequest = { dialog = null }, title = { Text("Why skip this?") },
            text = { Column { d.item.task.display.let { Text(it, color = TextLo, style = MaterialTheme.typography.bodyMedium) }; Spacer(Modifier.height(8.dp))
                SkipReason.all.forEach { r -> TextButton(onClick = { vm.skip(d.item, r); dialog = null }, Modifier.fillMaxWidth()) { Text(r, Modifier.fillMaxWidth()) } } } },
            confirmButton = {}, dismissButton = { TextButton({ dialog = null }) { Text("Cancel") } },
        )
        is HomeDialog.Duration -> {
            var v by remember { mutableFloatStateOf(d.item.task.estimatedMinutes.toFloat().coerceIn(10f, 180f)) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text("Edit duration") },
                text = { Column { Text(fmtMin(v.toInt()), style = MaterialTheme.typography.headlineSmall, color = Gold)
                    Slider(v, { v = (it / 5).toInt() * 5f }, valueRange = 10f..180f, steps = 33) } },
                confirmButton = { TextButton({ vm.setDuration(d.item, v.toInt()); dialog = null }) { Text("Save") } },
                dismissButton = { TextButton({ dialog = null }) { Text("Cancel") } })
        }
        is HomeDialog.Time -> {
            val start = if (d.less) minOf(b?.availableMinutes ?: 60, 60) else (b?.availableMinutes ?: 180)
            var v by remember { mutableFloatStateOf(start.toFloat().coerceIn(15f, 480f)) }
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text(if (d.less) "I have less time today" else "Time available today") },
                text = { Column {
                    Text(fmtMin(v.toInt()), style = MaterialTheme.typography.headlineSmall, color = Gold)
                    Slider(v, { v = (it / 15).toInt() * 15f }, valueRange = 15f..480f, steps = 30)
                    ChipPicker(listOf(30, 60, 90, 120, 180, 240).map { it to fmtMin(it) }, v.toInt()) { v = it.toFloat() }
                } },
                confirmButton = { TextButton({ vm.setAvailable(v.toInt()); dialog = null }) { Text("Rebuild plan") } },
                dismissButton = { TextButton({ dialog = null }) { Text("Cancel") } })
        }
        HomeDialog.Report -> b?.latestReport?.let { r ->
            ReportSheet(r, onDismiss = { dialog = null }, onAck = { vm.acknowledge(r); dialog = null }, onMonday = { vm.mondayPlan(r); dialog = null })
        }
        null -> {}
    }
}

@Composable
private fun HomeSkeleton() {
    Column(Modifier.statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Skeleton(60); Skeleton(260); Skeleton(110); Skeleton(110)
    }
}

@Composable
private fun HomeBody(b: PlanBundle, a: HomeActions) {
    val wide = LocalConfiguration.current.screenWidthDp >= 840
    val pad = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)
    if (wide) {
        Row(Modifier.statusBarsPadding().fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LazyColumn(Modifier.weight(1.15f), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(14.dp)) { missionItems(b, a) }
            LazyColumn(Modifier.weight(1f), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(14.dp)) { sideItems(b, a, 0) }
        }
    } else {
        LazyColumn(Modifier.statusBarsPadding().fillMaxSize(), contentPadding = pad, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            missionItems(b, a); sideItems(b, a, 4)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.missionItems(b: PlanBundle, a: HomeActions) {
    val mods = b.snap.modules.associateBy { it.id }
    val items = b.plan.items
    item("header") { Stagger(0) { Header(b, a) } }
    if (b.snap.reports.isNotEmpty() && b.latestReport?.acknowledged == false)
        item("report") { Stagger(1) { ReportCard(b.latestReport!!, a) } }
    if (items.isEmpty()) {
        item("empty") { EmptyState("You're all clear", "Nothing is scheduled for the time you have. Add a task or rebuild your plan.") }
        item("rebuild") { OutlinedButton(a.rebuild, Modifier.fillMaxWidth()) { Text("Rebuild my plan") } }
    } else {
        item("main") { Stagger(2) { MissionSection("DO THIS NOW", items[0], mods, b, a, main = true) } }
        items.getOrNull(1)?.let { n -> item("next") { Stagger(3) { Box(Modifier.animateItemPlacement()) { MissionSection("NEXT", n, mods, b, a, main = false) } } } }
        items.getOrNull(2)?.let { n -> item("after") { Stagger(4) { Box(Modifier.animateItemPlacement()) { MissionSection("AFTER THAT", n, mods, b, a, main = false) } } } }
        val later = items.drop(3).map { it.task } + b.plan.later
        if (later.isNotEmpty()) item("later") {
            UCard {
                Label("LEAVE FOR LATER", TextLo); Spacer(Modifier.height(6.dp))
                later.take(5).forEach { Text("• ${it.display}", style = MaterialTheme.typography.bodyMedium, color = TextLo, modifier = Modifier.padding(vertical = 2.dp)) }
                if (later.size > 5) Text("+${later.size - 5} more", color = TextLo, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun LazyListScope.sideItems(b: PlanBundle, a: HomeActions, base: Int) {
    item("neglect") { Stagger(base + 1) { NeglectCard(b.neglect, a) } }
    item("timetable") { Stagger(base + 2) { TimetableCard(b) } }
    item("deadlines") { Stagger(base + 3) { DeadlinesCard(b) } }
    item("progress") { Stagger(base + 4) { ProgressCard(b) } }
}

@Composable
private fun Header(b: PlanBundle, a: HomeActions) {
    val h = Dates.zdt(b.now).hour
    val greet = if (h < 12) "Good morning" else if (h < 18) "Good afternoon" else "Good evening"
    val p = b.plan
    Column {
        Text("$greet, ${b.snap.profile.name}", style = MaterialTheme.typography.headlineMedium)
        Text(DateTimeFormatter.ofPattern("EEEE d MMMM").format(Dates.zdt(b.now)), color = TextLo)
        Spacer(Modifier.height(12.dp))
        UCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Schedule, null, tint = Teal)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Today's Mission", style = MaterialTheme.typography.titleMedium)
                    Text("${fmtMin(p.workMinutes)} planned of ${fmtMin(p.availableMinutes)}" + if (p.breakMinutes > 0) " (+${p.breakMinutes} min breaks)" else "",
                        style = MaterialTheme.typography.bodySmall, color = TextLo)
                }
            }
            Spacer(Modifier.height(10.dp))
            AnimatedBar((p.workMinutes + p.breakMinutes).toFloat() / p.availableMinutes.coerceAtLeast(1), Gold)
            p.currentClass?.let { Spacer(Modifier.height(8.dp)); Text("Class in progress: ${it.title} until ${Dates.fmtTime(it.endMin)}", color = Amber, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ a.time(false) }) { Text("Change time") }
                OutlinedButton({ a.time(true) }) { Text("I have less time today") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MissionSection(label: String, item: PlanItem, mods: Map<Long, UniModule>, b: PlanBundle, a: HomeActions, main: Boolean) {
    AnimatedContent(
        targetState = item, contentKey = { it.task.id },
        transitionSpec = { (fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 10 }) togetherWith (fadeOut(tween(150)) + slideOutVertically(tween(200)) { -it / 12 }) },
        label = "plan-$label",
    ) { it ->
        val m = it.task.moduleId?.let { id -> mods[id] }
        if (main) MissionCard(it, m, b, a) else PlanRowCard(label, it, m, b, a)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MissionCard(item: PlanItem, module: UniModule?, b: PlanBundle, a: HomeActions) {
    val t = item.task
    UCard(brush = MissionBrush) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("DO THIS NOW"); Spacer(Modifier.weight(1f))
            Pill("Priority ${t.priority}/5", if (t.priority >= 4) Gold else TealLight)
        }
        Spacer(Modifier.height(10.dp))
        Text(t.display, style = MaterialTheme.typography.headlineSmall)
        Text(module?.let { "${it.code} · ${it.name}" } ?: "Personal", color = Color(0xFFBFEFE3), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Timer, null, Modifier.size(18.dp), tint = Gold); Text(fmtMin(item.minutes) + if (item.partial) " block" else "", fontWeight = FontWeight.SemiBold)
            Icon(Icons.Rounded.Event, null, Modifier.size(18.dp), tint = Gold); Text(dueText(t.deadline, b.now), fontWeight = FontWeight.SemiBold,
                color = if (t.deadline != null && t.deadline < b.now) Danger else Color.Unspecified)
        }
        item.startMin?.let { Text("Suggested slot ${Dates.fmtTime(it)}–${Dates.fmtTime(item.endMin ?: it)}", color = Color(0xFFBFEFE3), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.height(10.dp))
        Text("Reason: ${item.reason}", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { AnimatedBar(t.progress / 100f, Gold) }
            Text("  ${t.progress}%", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ a.start(item) }, Modifier.weight(1f).heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) { Icon(Icons.Rounded.PlayArrow, null); Text("Start") }
            OutlinedButton({ a.complete(item) }, Modifier.weight(1f).heightIn(min = 48.dp)) { Icon(Icons.Rounded.Check, null); Text("Complete") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            AssistChip({ a.skip(item) }, { Text("Skip today") }, leadingIcon = { Icon(Icons.Rounded.SkipNext, null, Modifier.size(18.dp)) })
            AssistChip({ a.snooze(item) }, { Text("Snooze") }, leadingIcon = { Icon(Icons.Rounded.Snooze, null, Modifier.size(18.dp)) })
            AssistChip({ a.add15(item) }, { Text("Add 15 min") }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)) })
            AssistChip({ a.edit(item) }, { Text("Edit duration") }, leadingIcon = { Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp)) })
            AssistChip({ a.rebuild() }, { Text("Rebuild my plan") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)) })
        }
    }
}

private val TealLight = Color(0xFF5EEAD4)

@Composable
private fun PlanRowCard(label: String, item: PlanItem, module: UniModule?, b: PlanBundle, a: HomeActions) {
    UCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label(label, Teal)
                Text(item.task.display, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                Text("${fmtMin(item.minutes)} · ${item.reason.removeSuffix(".")}", color = TextLo, style = MaterialTheme.typography.bodyMedium)
                module?.let { Text("${it.code} · ${dueText(item.task.deadline, b.now)}", color = TextLo, style = MaterialTheme.typography.bodySmall) }
            }
            IconButton({ a.start(item) }) { Icon(Icons.Rounded.PlayCircle, "Start this instead", tint = Gold, modifier = Modifier.size(32.dp)) }
        }
    }
}

@Composable
private fun NeglectCard(items: List<NeglectItem>, a: HomeActions) {
    val reduced = rememberReducedMotion()
    val t = rememberInfiniteTransition(label = "warn")
    val pulse by t.animateFloat(0.55f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "pulse")
    UCard(brush = if (items.any { it.severity >= 80 }) WarnBrush else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Warning, null, tint = if (items.isEmpty()) Emerald else Amber, modifier = Modifier.alpha(if (reduced || items.isEmpty()) 1f else pulse))
            Spacer(Modifier.width(8.dp)); Text("What am I neglecting?", style = MaterialTheme.typography.titleLarge)
        }
        if (items.isEmpty()) EmptyState("Nothing is slipping", "Every module and deadline looks under control.")
        items.take(4).forEach { n ->
            Spacer(Modifier.height(12.dp))
            Text(n.title, style = MaterialTheme.typography.titleMedium)
            Text(n.message, style = MaterialTheme.typography.bodyMedium, color = TextLo)
            if (n.kind != "email") FilledTonalButton({ a.neglect(n) }, Modifier.padding(top = 6.dp)) { Text("Add to today's plan") }
        }
    }
}

@Composable
private fun TimetableCard(b: PlanBundle) {
    val nowMin = Dates.minuteOfDay(b.now)
    UCard {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.CalendarMonth, null, tint = Teal); Spacer(Modifier.width(8.dp)); Text("Today's timetable", style = MaterialTheme.typography.titleLarge) }
        if (b.todayEvents.isEmpty()) Text("No classes today.", color = TextLo, modifier = Modifier.padding(top = 8.dp))
        b.todayEvents.forEach { e ->
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${Dates.fmtTime(e.startMin)}–${Dates.fmtTime(e.endMin)}", fontWeight = FontWeight.SemiBold, modifier = Modifier.width(110.dp))
                Column(Modifier.weight(1f)) {
                    Text("${e.moduleCode} ${e.classType}", style = MaterialTheme.typography.bodyMedium)
                    Text(listOf(e.title, e.room).filter { it.isNotBlank() }.joinToString(" · "), color = TextLo, style = MaterialTheme.typography.bodySmall)
                }
                if (nowMin in e.startMin until e.endMin) Pill("Now", Emerald)
            }
        }
    }
}

@Composable
private fun DeadlinesCard(b: PlanBundle) {
    UCard {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Flag, null, tint = Gold); Spacer(Modifier.width(8.dp)); Text("Upcoming deadlines", style = MaterialTheme.typography.titleLarge) }
        if (b.deadlines.isEmpty()) Text("No deadlines ahead.", color = TextLo, modifier = Modifier.padding(top = 8.dp))
        b.deadlines.forEach { d ->
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    Text(listOf(d.moduleCode, fmtDate(d.dueAt)).filter { it.isNotBlank() }.joinToString(" · "), color = TextLo, style = MaterialTheme.typography.bodySmall)
                }
                Pill(dueText(d.dueAt, b.now), if (d.overdue) Danger else if (d.kind == "exam") Gold else TealLight)
            }
        }
    }
}

@Composable
private fun ProgressCard(b: PlanBundle) {
    UCard {
        Text("Academic progress", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Text("Overall ${(b.overallProgress * 100).toInt()}% complete" + (b.gradeSoFar?.let { " · grade so far ${it.toInt()}%" } ?: ""), color = TextLo, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp)); AnimatedBar(b.overallProgress, Gold)
        b.progress.forEach { p ->
            Spacer(Modifier.height(12.dp))
            Row { Text("${p.module.code} ${p.module.name}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text("${(p.taskProgress * 100).toInt()}%", color = TextLo) }
            AnimatedBar(p.taskProgress, if (p.avgConfidence < 50) Amber else Emerald)
            Text("Confidence ${p.avgConfidence}% · ${p.minutes14d} min in 14 days", style = MaterialTheme.typography.bodySmall, color = TextLo)
        }
    }
}

@Composable
private fun ReportCard(r: WeeklyReport, a: HomeActions) {
    UCard(brush = ReportBrush, modifier = Modifier.clickable { a.report() }) {
        Row(verticalAlignment = Alignment.CenterVertically) { Label("YOUR WEEKLY DAMAGE REPORT"); Spacer(Modifier.weight(1f)); Pill(if (r.onTrack) "On track" else "Behind", if (r.onTrack) Emerald else Danger) }
        Spacer(Modifier.height(8.dp))
        Text("You completed ${r.completed} of ${r.planned} planned actions.", style = MaterialTheme.typography.titleMedium)
        Text(r.summary, style = MaterialTheme.typography.bodyMedium, color = TextLo, maxLines = 3, modifier = Modifier.padding(top = 4.dp))
        TextButton({ a.report() }) { Text("Open full report", color = Gold) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReportSheet(r: WeeklyReport, onDismiss: () -> Unit, onAck: () -> Unit, onMonday: () -> Unit) {
    SheetScaffold("Your weekly damage report", onDismiss) {
        Stagger(0) { Text(r.summary, style = MaterialTheme.typography.bodyLarge) }
        Stagger(1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Completed ${r.completed}/${r.planned}", Emerald); Pill("Missed ${r.missed}", Danger); Pill("Skipped ${r.skipped}", Amber)
                Pill("Overdue ${r.overdue}", Danger); Pill("Missed sessions ${r.missedSessions}", Amber); Pill("Emails waiting ${r.unansweredEmails}", Amber)
                Pill(if (r.onTrack) "On track" else "Not on track", if (r.onTrack) Emerald else Danger)
            }
        }
        listOf("What became urgent" to r.urgentText, "Neglected modules" to r.neglectedText, "Weak topics" to r.weakText, "Study time by module" to r.minutesByModule).forEachIndexed { i, (h, body) ->
            if (body.isNotBlank()) Stagger(2 + i) { Column { Label(h.uppercase(), Teal); Text(body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) } }
        }
        Stagger(7) { Column { Label("MONDAY'S PRIORITIES"); Text(r.mondayPriorities.ifBlank { "Nothing pressing." }, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 4.dp)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onMonday, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) { Text("Build Monday's plan") }
            OutlinedButton(onAck, Modifier.weight(1f)) { Text("Acknowledge") }
        }
    }
}
