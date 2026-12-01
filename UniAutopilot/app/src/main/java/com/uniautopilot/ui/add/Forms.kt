package com.uniautopilot.ui.add

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.uniautopilot.data.*
import com.uniautopilot.domain.DeadlineParser
import com.uniautopilot.domain.EmailParser
import com.uniautopilot.domain.ParsedEmail
import com.uniautopilot.ui.*
import com.uniautopilot.ui.theme.*
import java.time.format.DateTimeFormatter

private fun now() = System.currentTimeMillis()

@Composable
private fun DeadlineField(text: String, onChange: (String) -> Unit) {
    val parsed = if (text.isBlank()) null else DeadlineParser.parse(text, now())
    Field("Deadline (e.g. friday 5pm, tomorrow, 12 dec, 2026-12-04 17:00)", text, onChange, error = text.isNotBlank() && parsed == null,
        supporting = when { text.isBlank() -> null; parsed == null -> "Couldn't understand this date"; else -> "→ ${fmtDate(parsed)}" })
    ChipPicker(listOf("today 17:00", "tomorrow 17:00", "in 3 days", "in 1 week").map { it to it }, "", onChange)
}

private fun modOptions(mods: List<UniModule>): List<Pair<Long?, String>> = listOf<Pair<Long?, String>>(null to "None") + mods.map { it.id to it.code }

@Composable
fun TaskForm(mods: List<UniModule>, tasks: List<Task>, preset: String, onSave: (Task, List<String>) -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf("") }; var action by remember { mutableStateOf("") }
    var moduleId by remember { mutableStateOf<Long?>(null) }; var desc by remember { mutableStateOf("") }
    var dl by remember { mutableStateOf("") }; var minutes by remember { mutableStateOf("30") }
    var priority by remember { mutableFloatStateOf(3f) }; var progress by remember { mutableFloatStateOf(0f) }
    var subs by remember { mutableStateOf("") }; var dep by remember { mutableStateOf<Long?>(null) }
    var notes by remember { mutableStateOf("") }; var type by remember { mutableStateOf(preset) }
    val deadline = if (dl.isBlank()) null else DeadlineParser.parse(dl, now())
    SheetScaffold(when (preset) { "personal" -> "Add personal task"; "goal" -> "Add study goal"; else -> "Add task" }, onDismiss) {
        Field("Task title", title, { title = it })
        Field("Specific action (e.g. Complete Boolean algebra questions 1–5)", action, { action = it }, singleLine = false)
        Text("Module"); ChipPicker(modOptions(mods), moduleId) { moduleId = it }
        Text("Type"); ChipPicker(listOf("coursework", "revision", "reading", "email", "personal", "goal").map { it to it.replaceFirstChar { c -> c.uppercase() } }, type) { type = it }
        DeadlineField(dl) { dl = it }
        Field("Estimated duration (minutes)", minutes, { minutes = it.filter(Char::isDigit).take(3) }, number = true)
        Text("Priority ${priority.toInt()}/5"); Slider(priority, { priority = it }, valueRange = 1f..5f, steps = 3)
        Text("Progress ${progress.toInt()}%"); Slider(progress, { progress = (it / 5).toInt() * 5f }, valueRange = 0f..100f, steps = 19)
        Field("Description", desc, { desc = it }, singleLine = false, minLines = 2)
        Field("Subtasks (one per line)", subs, { subs = it }, singleLine = false, minLines = 2)
        Text("Depends on"); ChipPicker(listOf<Pair<Long?, String>>(null to "Nothing") + tasks.filter { !it.done }.take(12).map { it.id to it.display.take(22) }, dep) { dep = it }
        Field("Notes (optional)", notes, { notes = it }, singleLine = false)
        Button({
            onSave(Task(title = title.ifBlank { action }, action = action, moduleId = moduleId, description = desc, notes = notes, deadline = deadline,
                estimatedMinutes = minutes.toIntOrNull()?.coerceAtLeast(5) ?: 30, priority = priority.toInt(), progress = progress.toInt(),
                dependsOnTaskId = dep, type = type), subs.lines())
        }, Modifier.fillMaxWidth(), enabled = (title.isNotBlank() || action.isNotBlank()) && (dl.isBlank() || deadline != null),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) { Text("Save task") }
    }
}

@Composable
fun ModuleForm(onSave: (UniModule) -> Unit, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf("") }; var name by remember { mutableStateOf("") }
    var imp by remember { mutableFloatStateOf(3f) }; var target by remember { mutableFloatStateOf(70f) }
    SheetScaffold("Add module", onDismiss) {
        Field("Module code (e.g. COM1031)", code, { code = it.uppercase() }); Field("Module name", name, { name = it })
        Text("Importance ${imp.toInt()}/5"); Slider(imp, { imp = it }, valueRange = 1f..5f, steps = 3)
        Text("Target grade ${target.toInt()}%"); Slider(target, { target = (it / 5).toInt() * 5f }, valueRange = 40f..100f, steps = 11)
        Button({ onSave(UniModule(code = code.trim(), name = name.trim(), importance = imp.toInt(), targetGrade = target.toInt())) }, Modifier.fillMaxWidth(),
            enabled = code.isNotBlank() && name.isNotBlank()) { Text("Save module") }
    }
}

@Composable
fun TopicForm(mods: List<UniModule>, onSave: (Topic) -> Unit, onDismiss: () -> Unit) {
    var moduleId by remember { mutableStateOf(mods.firstOrNull()?.id) }; var name by remember { mutableStateOf("") }; var conf by remember { mutableFloatStateOf(50f) }
    SheetScaffold("Add topic", onDismiss) {
        Text("Module"); ChipPicker(mods.map { it.id as Long? to it.code }, moduleId) { moduleId = it }
        Field("Topic name", name, { name = it })
        Text("Confidence ${conf.toInt()}%"); Slider(conf, { conf = it }, valueRange = 0f..100f)
        Button({ onSave(Topic(moduleId = moduleId!!, name = name.trim(), confidence = conf.toInt())) }, Modifier.fillMaxWidth(), enabled = moduleId != null && name.isNotBlank()) { Text("Save topic") }
    }
}

@Composable
fun AssessmentForm(mods: List<UniModule>, exam: Boolean, onSave: (Assessment) -> Unit, onDismiss: () -> Unit) {
    var moduleId by remember { mutableStateOf(mods.firstOrNull()?.id) }; var title by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(if (exam) "exam" else "coursework") }; var dl by remember { mutableStateOf("") }; var weight by remember { mutableFloatStateOf(20f) }
    val due = if (dl.isBlank()) null else DeadlineParser.parse(dl, now())
    SheetScaffold(if (exam) "Add exam" else "Add assessment", onDismiss) {
        Text("Module"); ChipPicker(mods.map { it.id as Long? to it.code }, moduleId) { moduleId = it }
        Field("Title", title, { title = it })
        ChipPicker(listOf("coursework" to "Coursework", "exam" to "Exam"), type) { type = it }
        DeadlineField(dl) { dl = it }
        Text("Weight ${weight.toInt()}%"); Slider(weight, { weight = (it / 5).toInt() * 5f }, valueRange = 0f..100f, steps = 19)
        Button({ onSave(Assessment(moduleId = moduleId!!, title = title.trim(), type = type, dueAt = due!!, weightPct = weight.toInt())) }, Modifier.fillMaxWidth(),
            enabled = moduleId != null && title.isNotBlank() && due != null) { Text("Save") }
    }
}

@Composable
fun AnnouncementForm(mods: List<UniModule>, onSave: (ImportedAnnouncement) -> Unit, onDismiss: () -> Unit) {
    var moduleId by remember { mutableStateOf<Long?>(null) }; var title by remember { mutableStateOf("") }; var body by remember { mutableStateOf("") }
    SheetScaffold("Add announcement", onDismiss) {
        Text("Module"); ChipPicker(modOptions(mods), moduleId) { moduleId = it }
        Field("Title", title, { title = it }); Field("Details", body, { body = it }, singleLine = false, minLines = 3)
        Button({ onSave(ImportedAnnouncement(moduleId = moduleId, title = title.trim(), body = body)) }, Modifier.fillMaxWidth(), enabled = title.isNotBlank()) { Text("Save announcement") }
    }
}

@Composable
fun PasteSheet(title: String, hint: String, onParse: (String) -> Unit, onDismiss: () -> Unit, initial: String = "", extra: @Composable ColumnScope.() -> Unit = {}) {
    var text by remember { mutableStateOf(initial) }
    SheetScaffold(title, onDismiss) {
        extra()
        Field(hint, text, { text = it }, singleLine = false, minLines = 6)
        Text("Parsed on this device with simple rules. You review everything before anything is saved.", style = MaterialTheme.typography.bodySmall, color = TextLo)
        Button({ onParse(text) }, Modifier.fillMaxWidth(), enabled = text.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) { Text("Extract and review") }
    }
}

@Composable
fun EmailConfirmSheet(p: ParsedEmail, body: String, mods: List<UniModule>, source: String, forcedModule: Long?, onSave: (String, String, Long?, Long?, String, Boolean, Int, Boolean) -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(p.title) }; var action by remember { mutableStateOf(p.action) }
    var moduleId by remember { mutableStateOf(forcedModule ?: mods.find { it.code.equals(p.moduleCode, true) }?.id) }
    var dl by remember { mutableStateOf(p.deadline?.let { DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(com.uniautopilot.domain.Dates.zdt(it)) } ?: "") }
    var type by remember { mutableStateOf(p.type) }; var reply by remember { mutableStateOf(p.replyRequired) }
    var minutes by remember { mutableStateOf(if (p.replyRequired && p.deadline == null) "10" else "45") }; var create by remember { mutableStateOf(p.type != "announcement") }
    val deadline = if (dl.isBlank()) null else DeadlineParser.parse(dl, now())
    SheetScaffold("Review before saving", onDismiss) {
        Text("Requires confirmation: Yes", color = Gold, style = MaterialTheme.typography.labelLarge)
        Field("Title", title, { title = it }); Field("Task", action, { action = it }, singleLine = false)
        Text("Module${if (p.moduleCode != null) " (detected ${p.moduleCode})" else ""}"); ChipPicker(modOptions(mods), moduleId) { moduleId = it }
        DeadlineField(dl) { dl = it }
        Text("Type"); ChipPicker(listOf("coursework", "exam", "email", "announcement").map { it to it.replaceFirstChar { c -> c.uppercase() } }, type) { type = it }
        if (p.sender.isNotBlank()) Text("Sender: ${p.sender}", color = TextLo)
        p.links.forEach { Text("Link: $it", color = TealLightC, style = MaterialTheme.typography.bodySmall) }
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(reply, { reply = it }); Spacer(Modifier.width(8.dp)); Text("Reply required") }
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(create, { create = it }); Spacer(Modifier.width(8.dp)); Text("Create a task from this") }
        if (create) Field("Estimated minutes", minutes, { minutes = it.filter(Char::isDigit).take(3) }, number = true)
        Button({ onSave(title, action, moduleId, deadline, type, reply, minutes.toIntOrNull() ?: 30, create) }, Modifier.fillMaxWidth(), enabled = title.isNotBlank() && (dl.isBlank() || deadline != null),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) { Text("Confirm and save") }
    }
}

private val TealLightC = androidx.compose.ui.graphics.Color(0xFF5EEAD4)
