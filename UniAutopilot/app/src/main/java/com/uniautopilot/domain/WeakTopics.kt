package com.uniautopilot.domain

import com.uniautopilot.data.Topic

object WeakTopics {
    private fun staleDays(t: Topic, now: Long): Int =
        if (t.lastStudiedAt <= 0) 0 else ((now - t.lastStudiedAt) / Dates.DAY).toInt()

    fun isWeak(t: Topic, now: Long, manual: Boolean = false): Boolean =
        !t.mastered && (manual || t.confidence < 50 || t.mistakes >= 3 ||
            (t.lastStudiedAt > 0 && staleDays(t, now) >= 21 && t.confidence < 70))

    fun severity(t: Topic, now: Long): Int =
        (100 - t.confidence) + t.mistakes * 5 + t.skipCount * 3 + minOf(30, staleDays(t, now))

    /** Weak topics sorted from most to least urgent. */
    fun detect(topics: List<Topic>, manualIds: Set<Long>, now: Long): List<Topic> =
        topics.filter { isWeak(it, now, it.id in manualIds) }.sortedByDescending { severity(it, now) }
}

data class RevisionSuggestion(val title: String, val action: String, val minutes: Int)

object RevisionPlanner {
    private data class Tpl(val action: String, val minutes: Int)
    private val templates = listOf(
        Tpl("Revise %s and complete five practice questions", 35),
        Tpl("Review your lecture notes on %s and explain it from memory", 30),
        Tpl("Attempt one past-paper question on %s without notes", 40),
        Tpl("Create eight flashcards on %s and quiz yourself", 25),
        Tpl("Redo the questions you got wrong on %s and write a one-page summary", 35),
    )

    /** Returns null when there is not enough time (< 15 min) for a meaningful session. */
    fun generate(topic: Topic, moduleName: String, availableMinutes: Int, seed: Int = 0): RevisionSuggestion? {
        if (availableMinutes < 15) return null
        val order = if (topic.mistakes > 0 && seed % 2 == 0) listOf(4, 0, 1, 3, 2)
        else List(4) { (seed + topic.id.toInt() + it).mod(4) }
        val pick = order.map { templates[it] }.firstOrNull { it.minutes <= availableMinutes }
        val title = "${if (moduleName.isBlank()) "" else "$moduleName: "}revise ${topic.name}"
        return if (pick != null) RevisionSuggestion(title, pick.action.format(topic.name), pick.minutes)
        else RevisionSuggestion(title, "Write a five-bullet summary of ${topic.name} from memory", 15)
    }
}
