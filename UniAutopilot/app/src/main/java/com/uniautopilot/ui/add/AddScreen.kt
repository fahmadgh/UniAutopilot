package com.uniautopilot.ui.add

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uniautopilot.ShareBus
import com.uniautopilot.data.*
import com.uniautopilot.domain.*
import com.uniautopilot.ui.*
import com.uniautopilot.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface AddSheet {
    data class Task(val preset: String) : AddSheet
    object Module : AddSheet
    object Topic : AddSheet
    data class Assessment(val exam: Boolean) : AddSheet
    object Announcement : AddSheet
    object EmailPaste : AddSheet
    object ModulePage : AddSheet
    data class ModuleDetail(val id: Long) : AddSheet
    object Notifications : AddSheet
    data class EmailReview(val parsed: ParsedEmail, val body: String, val source: String, val moduleId: Long?) : AddSheet
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddScreen(onStartFocus: () -> Unit, shareBus: ShareBus, vm: AddViewModel = hiltViewModel()) {
    val snap by vm.snap.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var sheet by remember { mutableStateOf<AddSheet?>(null) }
    var queue by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var qi by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }
    val entries = remember { mutableStateListOf<EditEntry>() }
    var keyCounter by remember { mutableIntStateOf(0) }
    var pasteText by remember { mutableStateOf("") }

    fun startScan(uris: List<Uri>) { if (uris.isNotEmpty()) { queue = uris; qi = 0 } }
    fun advance() { qi++; if (qi >= queue.size) { queue = emptyList(); showConfirm = true } }
    fun addParsed(list: List<ParsedEntry>) { list.forEach { entries += EditEntry.from(keyCounter++, it) } }

    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { startScan(it) }
    val pickIcs = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: "" }
            val parsed = IcsParser.parse(text)
            if (parsed.isEmpty()) snackbar.showSnackbar("No calendar events found in that file.") else { addParsed(parsed); showConfirm = true }
        }
    }
    val shared by shareBus.content.collectAsStateWithLifecycle()
    LaunchedEffect(shared) {
        shared?.let {
            shareBus.content.value = null
            if (it.image != null) startScan(listOf(it.image))
            else if (!it.text.isNullOrBlank()) { pasteText = it.text; sheet = AddSheet.EmailPaste }
        }
    }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    val s = snap
    Box(Modifier.fillMaxSize()) {
        if (s == null) Column(Modifier.statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Skeleton(160); Skeleton(120) }
        else LazyColumn(Modifier.statusBarsPadding().fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Stagger(0) { Text("Add / Import", style = MaterialTheme.typography.headlineMedium) } }
            item { Stagger(1) {
                UCard(brush = MissionBrush) {
                    Label("TIMETABLE SCREENSHOT")
                    Text("Import your timetable", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 6.dp))
                    Text("Pick one or more screenshots, or share one to Uni Autopilot from your gallery. Text is read on your phone and you confirm every entry.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                    Button({ pickImages.launch("image/*") }, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) {
                        Icon(Icons.Rounded.Image, null); Spacer(Modifier.width(8.dp)); Text("Choose screenshot(s)")
                    }
                    TextButton({ pickIcs.launch("*/*") }) { Icon(Icons.Rounded.CalendarMonth, null); Spacer(Modifier.width(6.dp)); Text(".ics calendar file instead") }
                    if (s.events.isNotEmpty()) TextButton({ entries.clear(); addParsed(s.events.map { ParsedEntry(it.day, it.startMin, it.endMin, it.moduleCode, it.title, it.room, it.classType, it.weeks) }); showConfirm = true }) { Text("Review current timetable (${s.events.size})") }
                }
            } }
            item { Stagger(2) {
                UCard {
                    Text("Capture", style = MaterialTheme.typography.titleLarge)
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton({ pasteText = ""; sheet = AddSheet.EmailPaste }, Modifier.weight(1f)) { Icon(Icons.Rounded.Email, null); Spacer(Modifier.width(6.dp)); Text("Paste email") }
                        FilledTonalButton({ sheet = AddSheet.ModulePage }, Modifier.weight(1f)) { Icon(Icons.Rounded.Link, null); Spacer(Modifier.width(6.dp)); Text("Module page") }
                    }
                    Text("No passwords are ever requested. Gmail, Microsoft 365 and university systems can be connected later through official APIs.", style = MaterialTheme.typography.bodySmall, color = TextLo, modifier = Modifier.padding(top = 8.dp))
                }
            } }
            item { Stagger(3) {
                UCard {
                    Text("Quick add", style = MaterialTheme.typography.titleLarge)
                    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip({ sheet = AddSheet.Task("coursework") }, { Text("Task") })
                        AssistChip({ sheet = AddSheet.Task("personal") }, { Text("Personal task") })
                        AssistChip({ sheet = AddSheet.Task("goal") }, { Text("Study goal") })
                        AssistChip({ sheet = AddSheet.Module }, { Text("Module") })
                        AssistChip({ sheet = AddSheet.Topic }, { Text("Topic") })
                        AssistChip({ sheet = AddSheet.Assessment(false) }, { Text("Assessment / assignment") })
                        AssistChip({ sheet = AddSheet.Assessment(true) }, { Text("Exam") })
                        AssistChip({ sheet = AddSheet.Announcement }, { Text("Announcement") })
                    }
                }
            } }
            item { Stagger(4) {
                UCard {
                    Text("Modules and weak topics", style = MaterialTheme.typography.titleLarge)
                    if (s.modules.isEmpty()) EmptyState("No modules yet", "Add a module to start tracking topics.")
                    s.modules.forEach { m ->
                        val weak = WeakTopics.detect(s.topics.filter { it.moduleId == m.id }, s.weak.filter { it.manual }.map { it.topicId }.toSet(), System.currentTimeMillis()).size
                        Row(Modifier.fillMaxWidth().clickable { sheet = AddSheet.ModuleDetail(m.id) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text("${m.code} · ${m.name}", style = MaterialTheme.typography.titleMedium); Text("${s.topics.count { it.moduleId == m.id }} topics", color = TextLo, style = MaterialTheme.typography.bodySmall) }
                            if (weak > 0) Pill("$weak weak", Amber)
                            Icon(Icons.Rounded.ChevronRight, null, tint = TextLo)
                        }
                    }
                }
            } }
            val pending = s.emails.filter { !it.handled }
            if (pending.isNotEmpty()) item { Stagger(5) {
                UCard {
                    Text("Imported emails to handle", style = MaterialTheme.typography.titleLarge)
                    pending.take(4).forEach { e ->
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text(e.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2); Text(e.action, color = TextLo, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
                            TextButton({ vm.go({ vm.repo.markEmailHandled(e) }, "Marked handled") }) { Text("Handled") }
                        }
                    }
                }
            } }
            item { Stagger(6) {
                OutlinedButton({ sheet = AddSheet.Notifications }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Icon(Icons.Rounded.Notifications, null); Spacer(Modifier.width(8.dp)); Text("Notification settings") }
            } }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }

    // ---- screenshot scan flow ----
    if (queue.isNotEmpty() && qi < queue.size) ImagePrepSheet(queue[qi], qi, queue.size, busy, onCancel = { queue = emptyList(); if (entries.isNotEmpty()) showConfirm = true },
        onSkip = { advance() }, onScan = { bmp ->
            scope.launch {
                busy = true
                try {
                    val parsed = TimetableParser.parse(vm.recognize(bmp))
                    addParsed(parsed)
                    if (parsed.isEmpty()) snackbar.showSnackbar("No classes detected in that image. You can add them manually.")
                } catch (e: Exception) { snackbar.showSnackbar("Text recognition failed: ${e.message}") } finally { busy = false }
                advance()
            }
        })
    if (showConfirm) TimetableConfirmSheet(entries, s?.events ?: emptyList(), onDismiss = { showConfirm = false; entries.clear() }, onAdd = { entries += EditEntry(keyCounter++) },
        onSave = { list, replace -> vm.go({ vm.repo.saveTimetable(list, replace) }, "Timetable saved (${list.size} entries)"); showConfirm = false; entries.clear() })

    // ---- other sheets ----
    val mods = s?.modules ?: emptyList()
    when (val sh = sheet) {
        is AddSheet.Task -> TaskForm(mods, s?.tasks ?: emptyList(), sh.preset, { t, subs -> vm.go({ vm.repo.addTask(t, subs) }, "Task added"); sheet = null }) { sheet = null }
        AddSheet.Module -> ModuleForm({ vm.go({ vm.repo.addModule(it) }, "Module added"); sheet = null }) { sheet = null }
        AddSheet.Topic -> TopicForm(mods, { vm.go({ vm.repo.addTopic(it); vm.repo.ensureRevisionTasks() }, "Topic added"); sheet = null }) { sheet = null }
        is AddSheet.Assessment -> AssessmentForm(mods, sh.exam, { vm.go({ vm.repo.addAssessment(it) }, "Saved"); sheet = null }) { sheet = null }
        AddSheet.Announcement -> AnnouncementForm(mods, { vm.go({ vm.repo.addAnnouncement(it) }, "Announcement saved"); sheet = null }) { sheet = null }
        AddSheet.EmailPaste -> PasteSheet("Paste an email", "Paste the university email here", { txt ->
            sheet = AddSheet.EmailReview(EmailParser.parse(txt, System.currentTimeMillis()), txt, "email", null)
        }, { sheet = null }, initial = pasteText)
        AddSheet.ModulePage -> ModulePageSheet(mods, onSave = { m, url, text -> vm.go({ vm.repo.updateModule(m.copy(pageUrl = url, pageText = text)) }, "Module page saved"); sheet = null },
            onExtract = { id, text -> sheet = AddSheet.EmailReview(EmailParser.parse(text, System.currentTimeMillis()), text, "module page", id) }, onDismiss = { sheet = null })
        is AddSheet.EmailReview -> EmailConfirmSheet(sh.parsed, sh.body, mods, sh.source, sh.moduleId, { title, action, mid, dl, type, reply, min, create ->
            vm.go({ vm.repo.saveEmail(sh.parsed, sh.body, title, action, dl, type, reply, mid, min, create, if (sh.source == "email") "email" else "module page") }, "Saved")
            sheet = null
        }) { sheet = null }
        is AddSheet.ModuleDetail -> s?.let { sn -> sn.modules.find { it.id == sh.id }?.let { m -> ModuleDetailSheet(m, sn, vm, onStartFocus = { sheet = null; onStartFocus() }, onDismiss = { sheet = null }) } }
        AddSheet.Notifications -> s?.let { NotificationSheet(it.notif, { n -> vm.go({ vm.repo.saveNotif(n) }) }) { sheet = null } }
        null -> {}
    }
}

@Composable
private fun ModulePageSheet(mods: List<UniModule>, onSave: (UniModule, String, String) -> Unit, onExtract: (Long?, String) -> Unit, onDismiss: () -> Unit) {
    var id by remember { mutableStateOf(mods.firstOrNull()?.id) }
    val m = mods.find { it.id == id }
    var url by remember(id) { mutableStateOf(m?.pageUrl ?: "") }
    var text by remember(id) { mutableStateOf(m?.pageText ?: "") }
    SheetScaffold("Module page", onDismiss) {
        Text("This stores a link and text you paste yourself. Uni Autopilot never logs in to university sites.", style = MaterialTheme.typography.bodySmall, color = TextLo)
        ChipPicker(mods.map { it.id as Long? to it.code }, id) { id = it }
        Field("Module page URL", url, { url = it })
        Field("Paste page text (deadlines, announcements)", text, { text = it }, singleLine = false, minLines = 6)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ m?.let { onSave(it, url.trim(), text) } }, Modifier.weight(1f), enabled = m != null) { Text("Save") }
            FilledTonalButton({ onExtract(id, text) }, Modifier.weight(1f), enabled = text.isNotBlank()) { Text("Extract and review") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImagePrepSheet(uri: Uri, index: Int, total: Int, busy: Boolean, onScan: (Bitmap) -> Unit, onSkip: () -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    var bmp by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(uri) { mutableStateOf(false) }
    LaunchedEffect(uri) { bmp = withContext(Dispatchers.IO) { runCatching { ImageUtils.load(ctx, uri) }.getOrNull() }; if (bmp == null) failed = true }
    var rot by remember(uri) { mutableIntStateOf(0) }
    var l by remember(uri) { mutableFloatStateOf(0f) }; var t by remember(uri) { mutableFloatStateOf(0f) }
    var r by remember(uri) { mutableFloatStateOf(0f) }; var b by remember(uri) { mutableFloatStateOf(0f) }
    val prepared = remember(bmp, rot, l, t, r, b) { bmp?.let { ImageUtils.transform(it, rot, l, t, r, b) } }
    SheetScaffold("Prepare screenshot ${index + 1} of $total", onCancel) {
        if (failed) Text("Couldn't open that image.", color = Danger)
        else if (prepared == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else Image(prepared.asImageBitmap(), "Timetable screenshot", Modifier.fillMaxWidth().heightIn(max = 320.dp), contentScale = ContentScale.Fit)
        OutlinedButton({ rot = (rot + 90) % 360 }) { Icon(Icons.Rounded.RotateRight, null); Spacer(Modifier.width(6.dp)); Text("Rotate") }
        Text("Crop (trim edges)", style = MaterialTheme.typography.titleMedium)
        listOf("Top" to (t to { v: Float -> t = v }), "Bottom" to (b to { v: Float -> b = v }), "Left" to (l to { v: Float -> l = v }), "Right" to (r to { v: Float -> r = v })).forEach { (name, p) ->
            Row(verticalAlignment = Alignment.CenterVertically) { Text(name, Modifier.width(60.dp)); Slider(p.first, p.second, valueRange = 0f..0.4f, modifier = Modifier.weight(1f)) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button({ prepared?.let(onScan) }, Modifier.weight(1f), enabled = prepared != null && !busy, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) { Text("Scan on device") }
            OutlinedButton(onSkip, enabled = !busy) { Text("Skip") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimetableConfirmSheet(entries: MutableList<EditEntry>, existing: List<TimetableEvent>, onDismiss: () -> Unit, onAdd: () -> Unit, onSave: (List<ParsedEntry>, Boolean) -> Unit) {
    var replace by remember { mutableStateOf(existing.isNotEmpty()) }
    fun asEvent(e: EditEntry) = TimetableEvent(moduleCode = e.code, title = e.name, day = e.dayIdx ?: 0, startMin = e.startMin ?: 0, endMin = e.endMin ?: 0)
    fun isDup(i: Int): Boolean {
        val e = entries[i]; if (!e.valid) return false
        val ev = asEvent(e)
        return entries.take(i).any { it.valid && TimetableUtils.isDuplicate(asEvent(it), ev) } || (!replace && existing.any { TimetableUtils.isDuplicate(it, ev) })
    }
    val allValid = entries.all { it.valid }
    SheetScaffold("Confirm timetable", onDismiss) {
        Text("Nothing is saved until you confirm. Highlighted fields need attention.", color = TextLo, style = MaterialTheme.typography.bodyMedium)
        if (entries.isEmpty()) EmptyState("No entries yet", "Add classes manually below.")
        entries.forEachIndexed { i, e ->
            val dup = isDup(i)
            UCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Class ${i + 1}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (dup) Pill("Duplicate", Amber)
                    IconButton({ entries.removeAt(i) }) { Icon(Icons.Rounded.Delete, "Delete entry", tint = Danger) }
                }
                ChipPicker(EditEntry.days.map { it to it }, e.day) { entries[i] = e.copy(day = it) }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Start", e.start, { entries[i] = e.copy(start = it) }, Modifier.weight(1f), error = e.startMin == null)
                    Field("End", e.end, { entries[i] = e.copy(end = it) }, Modifier.weight(1f), error = e.endMin == null || (e.startMin != null && e.endMin!! <= e.startMin!!))
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("Code", e.code, { entries[i] = e.copy(code = it.uppercase()) }, Modifier.weight(1f), error = e.code.isBlank())
                    Field("Room", e.room, { entries[i] = e.copy(room = it) }, Modifier.weight(1f))
                }
                Field("Module name", e.name, { entries[i] = e.copy(name = it) }, Modifier.fillMaxWidth().padding(top = 8.dp), error = e.name.isBlank())
                Text("Type", Modifier.padding(top = 8.dp), color = if (e.type.isBlank()) Danger else TextLo)
                ChipPicker(listOf("Lecture", "Lab", "Seminar", "Tutorial", "Workshop").map { it to it }, e.type) { entries[i] = e.copy(type = it) }
                if (e.weeks.isNotBlank()) Text("Weeks: ${e.weeks}", color = TextLo, style = MaterialTheme.typography.bodySmall)
            }
        }
        OutlinedButton(onAdd, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Add, null); Text("Add a class manually") }
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(replace, { replace = it }); Spacer(Modifier.width(8.dp)); Text("Replace my old timetable") }
        if (!allValid) Text("Fix the highlighted day/time fields or delete those entries to save.", color = Danger, style = MaterialTheme.typography.bodySmall)
        Button({
            val unique = entries.filterIndexed { i, _ -> !isDup(i) }.map { it.toParsed() }
            onSave(unique, replace)
        }, Modifier.fillMaxWidth(), enabled = entries.isNotEmpty() && allValid, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) { Text("Save confirmed timetable") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModuleDetailSheet(m: UniModule, s: DataSnapshot, vm: AddViewModel, onStartFocus: () -> Unit, onDismiss: () -> Unit) {
    val now = System.currentTimeMillis()
    val manual = s.weak.filter { it.manual }.map { it.topicId }.toSet()
    val topics = s.topics.filter { it.moduleId == m.id }
    val weak = WeakTopics.detect(topics, manual, now)
    SheetScaffold("${m.code} · ${m.name}", onDismiss) {
        if (m.pageUrl.isNotBlank()) Text("Module page: ${m.pageUrl}", color = Teal, style = MaterialTheme.typography.bodySmall)
        Text("Weak topics", style = MaterialTheme.typography.titleLarge, color = Amber)
        if (weak.isEmpty()) Text("No weak topics detected. Nice.", color = TextLo)
        weak.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(t.name, style = MaterialTheme.typography.titleMedium); Text("Confidence ${t.confidence}% · ${t.mistakes} mistakes", color = TextLo, style = MaterialTheme.typography.bodySmall) }
                Button({ vm.revise(t, onStartFocus) }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = OnGold)) { Text("Start revision") }
            }
        }
        Text("All topics", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
        topics.forEach { t ->
            var v by remember(t.id, t.confidence) { mutableFloatStateOf(t.confidence.toFloat()) }
            Column {
                Text("${t.name}${if (t.mastered) " ✓ mastered" else ""} · ${v.toInt()}%", style = MaterialTheme.typography.titleMedium)
                Slider(v, { v = it }, valueRange = 0f..100f, onValueChangeFinished = { vm.go({ vm.repo.rateTopic(t, v.toInt()) }) })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val isWeak = t.id in manual
                    FilterChip(isWeak, { vm.go({ vm.repo.setWeak(t, !isWeak) }) }, { Text("Weak") })
                    FilterChip(t.mastered, { vm.go({ vm.repo.setMastered(t) }) }, { Text("Mastered") })
                    AssistChip({ vm.go({ vm.repo.recordMistake(t) }, "Mistake recorded") }, { Text("+ Mistake (${t.mistakes})") })
                    AssistChip({ vm.revise(t, onStartFocus) }, { Text("Revise") })
                }
            }
        }
        val ass = s.assessments.filter { it.moduleId == m.id }
        if (ass.isNotEmpty()) {
            Text("Assessments", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
            ass.forEach { a ->
                var sc by remember(a.id) { mutableStateOf(if (a.score >= 0) a.score.toString() else "") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(a.title, style = MaterialTheme.typography.bodyMedium); Text("${a.weightPct}% · ${fmtDate(a.dueAt)}", color = TextLo, style = MaterialTheme.typography.bodySmall) }
                    Field("Score %", sc, { v -> sc = v.filter(Char::isDigit).take(3); sc.toIntOrNull()?.takeIf { it in 0..100 }?.let { n -> vm.go({ vm.repo.setAssessmentScore(a, n) }) } }, Modifier.width(100.dp), number = true)
                }
            }
        }
        val ann = s.announcements.filter { it.moduleId == m.id }
        if (ann.isNotEmpty()) { Text("Announcements", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp)); ann.forEach { Text("• ${it.title}", color = TextLo) } }
    }
}

@Composable
private fun NotificationSheet(n: NotificationSetting, onChange: (NotificationSetting) -> Unit, onDismiss: () -> Unit) {
    @Composable fun row(label: String, v: Boolean, set: (Boolean) -> Unit) { Row(verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); Switch(v, set) } }
    SheetScaffold("Notifications", onDismiss) {
        Text("Reminders are checked every ~15 minutes, de-duplicated and capped at three per day.", style = MaterialTheme.typography.bodySmall, color = TextLo)
        row("Upcoming classes", n.classes) { onChange(n.copy(classes = it)) }
        row("Deadlines within 24 hours", n.deadlines) { onChange(n.copy(deadlines = it)) }
        row("Study sessions and today's first action", n.study) { onChange(n.copy(study = it)) }
        row("Unanswered imported emails", n.emails) { onChange(n.copy(emails = it)) }
        row("Overdue tasks", n.overdue) { onChange(n.copy(overdue = it)) }
        row("Sunday evening damage report", n.weekly) { onChange(n.copy(weekly = it)) }
        Text("Class reminder lead time: ${n.leadMinutes} min")
        Slider(n.leadMinutes.toFloat(), { onChange(n.copy(leadMinutes = (it / 5).toInt() * 5)) }, valueRange = 5f..60f, steps = 10)
    }
}
