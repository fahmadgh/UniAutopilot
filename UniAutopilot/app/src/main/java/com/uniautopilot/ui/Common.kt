package com.uniautopilot.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.uniautopilot.domain.Dates
import com.uniautopilot.ui.theme.*
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import androidx.compose.animation.core.Animatable
import kotlin.math.ceil

fun fmtMin(m: Int): String = if (m >= 60) (if (m % 60 == 0) "${m / 60}h" else "${m / 60}h ${m % 60}m") else "$m min"

fun dueText(deadline: Long?, now: Long): String {
    if (deadline == null) return "No deadline"
    val diff = deadline - now
    if (diff < 0) { val d = ceil(-diff / Dates.DAY.toDouble()).toInt(); return "Overdue by $d day${if (d == 1) "" else "s"}" }
    val d = ceil(diff / Dates.DAY.toDouble()).toInt()
    return when (d) { 0 -> "Due today"; 1 -> "Due tomorrow"; else -> "Due in $d days" }
}

fun fmtDate(ms: Long): String = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm").format(Dates.zdt(ms))

@Composable
fun UCard(modifier: Modifier = Modifier, brush: Brush? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .then(if (brush != null) Modifier.background(brush) else Modifier.background(MaterialTheme.colorScheme.surfaceVariant))
            .padding(18.dp),
        content = content,
    )
}

@Composable
fun Label(text: String, color: Color = Gold) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = color)
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier.padding(top = 8.dp, bottom = 2.dp))
}

@Composable
fun AnimatedBar(progress: Float, color: Color = Emerald, modifier: Modifier = Modifier, height: Int = 8) {
    val reduced = rememberReducedMotion()
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(if (reduced) 0 else 700), label = "bar")
    Box(modifier.fillMaxWidth().height(height.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) {
        Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(CircleShape).background(color))
    }
}

/** Fade + slide in with a delay per index (staggered entrance). Respects reduced motion. */
@Composable
fun Stagger(index: Int, content: @Composable () -> Unit) {
    val reduced = rememberReducedMotion()
    var shown by rememberSaveable { mutableStateOf(reduced) }
    LaunchedEffect(Unit) { if (!shown) { delay(index * 70L); shown = true } }
    AnimatedVisibility(shown, enter = fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 8 }) { content() }
}

@Composable
fun Skeleton(height: Int, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val t = rememberInfiniteTransition(label = "sk")
    val a by t.animateFloat(0.25f, 0.6f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "a")
    Box(modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(24.dp)).background(Surface2.copy(alpha = if (reduced) 0.5f else a)))
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("✓", style = MaterialTheme.typography.headlineMedium, color = Emerald)
        Spacer(Modifier.height(6.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Pill(text: String, color: Color = Gold, modifier: Modifier = Modifier) {
    Text(text, color = color, style = MaterialTheme.typography.bodySmall,
        modifier = modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp))
}

@Composable
fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier.fillMaxWidth(),
          singleLine: Boolean = true, number: Boolean = false, error: Boolean = false, minLines: Int = 1, supporting: String? = null) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, modifier = modifier, singleLine = singleLine, isError = error,
        minLines = minLines, keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
        supportingText = supporting?.let { { Text(it) } },
    )
}

@Composable
fun <T> ChipPicker(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, label) -> FilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(label) }) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetScaffold(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            content()
        }
    }
}

data class Celebration(val major: Boolean)

/** Gold glow, morphing check mark and (for major wins) subtle confetti. Not interactive. */
@Composable
fun CelebrationOverlay(major: Boolean, onDone: () -> Unit) {
    val reduced = rememberReducedMotion()
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        p.animateTo(1f, tween(if (reduced) 500 else if (major) 1500 else 950, easing = LinearEasing))
        onDone()
    }
    val colors = listOf(Gold, Emerald, Teal, Color.White)
    val particles = remember { List(if (major && !reduced) 40 else 0) { Triple(Random.nextFloat() * 2f * PI.toFloat(), 0.35f + Random.nextFloat() * 0.65f, it % colors.size) } }
    Canvas(Modifier.fillMaxSize()) {
        val t = p.value
        val c = center
        val fade = 1f - ((t - 0.75f) / 0.25f).coerceIn(0f, 1f)
        val glowR = size.minDimension * (0.25f + 0.4f * t)
        drawCircle(Brush.radialGradient(listOf(Gold.copy(alpha = 0.38f * fade), Color.Transparent), center = c, radius = glowR), radius = glowR, center = c)
        val scale = min(1f, t * 5f)
        drawCircle(Emerald.copy(alpha = fade), radius = 46.dp.toPx() * scale, center = c)
        val prog = ((t - 0.12f) / 0.35f).coerceIn(0f, 1f)
        val path = Path().apply {
            moveTo(c.x - 20.dp.toPx(), c.y + 1.dp.toPx()); lineTo(c.x - 6.dp.toPx(), c.y + 15.dp.toPx()); lineTo(c.x + 22.dp.toPx(), c.y - 16.dp.toPx())
        }
        val pm = PathMeasure().apply { setPath(path, false) }
        val seg = Path()
        pm.getSegment(0f, pm.length * prog, seg, true)
        drawPath(seg, Gold.copy(alpha = fade), style = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        particles.forEach { (a, sp, ci) ->
            val dist = size.minDimension * 0.55f * sp * t
            drawCircle(colors[ci].copy(alpha = (1f - t).coerceIn(0f, 1f)), radius = 3.5.dp.toPx(),
                center = Offset(c.x + cos(a) * dist, c.y + sin(a) * dist + 90.dp.toPx() * t * t))
        }
    }
}
