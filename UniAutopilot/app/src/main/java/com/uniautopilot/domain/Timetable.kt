package com.uniautopilot.domain

import com.uniautopilot.data.TimetableEvent
import kotlin.math.max
import kotlin.math.min

data class Window(val start: Int, val end: Int)

object TimetableUtils {
    fun overlaps(a: TimetableEvent, b: TimetableEvent): Boolean =
        a.day == b.day && a.startMin < b.endMin && b.startMin < a.endMin

    fun conflicts(events: List<TimetableEvent>): List<Pair<TimetableEvent, TimetableEvent>> {
        val out = mutableListOf<Pair<TimetableEvent, TimetableEvent>>()
        for (i in events.indices) for (j in i + 1 until events.size) if (overlaps(events[i], events[j])) out += events[i] to events[j]
        return out
    }

    /** Gaps between fixed classes on [day] within [fromMin, toMin]. */
    fun freeWindows(events: List<TimetableEvent>, day: Int, fromMin: Int, toMin: Int): List<Window> {
        val out = mutableListOf<Window>()
        var c = fromMin
        if (c >= toMin) return out
        for (e in events.filter { it.day == day }.sortedBy { it.startMin }) {
            if (e.startMin > c) {
                val end = min(e.startMin, toMin)
                if (end > c) out += Window(c, end)
            }
            c = max(c, e.endMin)
            if (c >= toMin) return out
        }
        if (c < toMin) out += Window(c, toMin)
        return out
    }

    fun isDuplicate(a: TimetableEvent, b: TimetableEvent): Boolean =
        a.day == b.day && a.startMin == b.startMin && a.endMin == b.endMin &&
            (a.moduleCode.equals(b.moduleCode, true) || a.title.equals(b.title, true))
}
