package com.uniautopilot.ui.add

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.uniautopilot.ShareBus
import com.uniautopilot.data.*
import com.uniautopilot.domain.OcrLine
import com.uniautopilot.domain.ParsedEntry
import com.uniautopilot.domain.TimetableParser
import com.uniautopilot.ui.focus.FocusManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

/** On-device text recognition (Google ML Kit, bundled Latin model). Nothing leaves the phone. */
@Singleton
class TimetableOcr @Inject constructor() {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun recognize(bitmap: Bitmap): List<String> = suspendCancellableCoroutine { cont ->
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { res ->
                val lines = res.textBlocks.flatMap { it.lines }.mapNotNull { l ->
                    l.boundingBox?.let { OcrLine(l.text, it.left, it.top, it.height()) }
                }
                cont.resume(TimetableParser.groupRows(lines))
            }
            .addOnFailureListener { cont.resumeWithException(it) }
    }
}

object ImageUtils {
    fun load(ctx: Context, uri: Uri, maxDim: Int = 2000): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
        val o = BitmapFactory.Options().apply { inSampleSize = sample }
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
    }

    fun transform(src: Bitmap, rotation: Int, l: Float, t: Float, r: Float, b: Float): Bitmap {
        val rot = if (rotation == 0) src else Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
        val x = (rot.width * l).toInt().coerceIn(0, rot.width - 1)
        val y = (rot.height * t).toInt().coerceIn(0, rot.height - 1)
        val w = (rot.width * (1 - l - r)).toInt().coerceIn(1, rot.width - x)
        val h = (rot.height * (1 - t - b)).toInt().coerceIn(1, rot.height - y)
        return Bitmap.createBitmap(rot, x, y, w, h)
    }
}

data class EditEntry(
    val key: Int, val day: String = "", val start: String = "", val end: String = "", val code: String = "",
    val name: String = "", val room: String = "", val type: String = "", val weeks: String = "",
) {
    val dayIdx: Int? get() = TimetableParser.dayIndex(day)
    val startMin: Int? get() = parseHm(start)
    val endMin: Int? get() = parseHm(end)
    val valid: Boolean get() = dayIdx != null && startMin != null && endMin != null && endMin!! > startMin!!
    fun toParsed() = ParsedEntry(dayIdx, startMin, endMin, code, name, room, type, weeks)

    companion object {
        val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        fun parseHm(s: String): Int? = Regex("""^\s*(\d{1,2})[:.](\d{2})\s*$""").find(s)?.let {
            val h = it.groupValues[1].toInt(); val m = it.groupValues[2].toInt()
            if (h < 24 && m < 60) h * 60 + m else null
        }
        fun from(key: Int, p: ParsedEntry) = EditEntry(key, p.day?.let { days[it - 1] } ?: "", p.startMin?.let { "%02d:%02d".format(it / 60, it % 60) } ?: "",
            p.endMin?.let { "%02d:%02d".format(it / 60, it % 60) } ?: "", p.code, p.name, p.room, p.type, p.weeks)
    }
}

@HiltViewModel
class AddViewModel @Inject constructor(
    val repo: UniRepository, private val focus: FocusManager, private val ocr: TimetableOcr,
) : ViewModel() {
    val snap: StateFlow<DataSnapshot?> = repo.snapshot.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun go(block: suspend () -> Unit, ok: String? = null) = viewModelScope.launch {
        try { block(); ok?.let { messages.emit(it) } } catch (e: Exception) { messages.emit("Couldn't save: ${e.message ?: "unknown error"}") }
    }

    suspend fun recognize(b: Bitmap): List<String> = ocr.recognize(b)

    fun revise(t: Topic, onReady: () -> Unit) {
        viewModelScope.launch {
            val task = repo.startRevision(t.id)
            if (task == null) messages.emit("Not enough time today for a revision session. Increase your available time.")
            else { focus.start(task.id, task.estimatedMinutes); onReady() }
        }
    }
}
