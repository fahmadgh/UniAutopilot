package com.uniautopilot.domain

import com.uniautopilot.data.Assessment
import com.uniautopilot.data.Task
import com.uniautopilot.data.Topic
import com.uniautopilot.data.UniModule

data class ModuleProgress(
    val module: UniModule,
    val taskProgress: Float,
    val done: Int,
    val total: Int,
    val avgConfidence: Int,
    val gradeSoFar: Double?,
    val minutes14d: Int,
)

object Progress {
    /** Weighted mean of scored assessments, or null when nothing has been marked yet. */
    fun weightedGrade(assessments: List<Assessment>): Double? {
        val scored = assessments.filter { it.score >= 0 }
        val w = scored.sumOf { it.weightPct }
        if (w == 0) return null
        return scored.sumOf { it.score.toDouble() * it.weightPct } / w
    }

    fun taskProgress(tasks: List<Task>): Float =
        if (tasks.isEmpty()) 0f else tasks.map { (if (it.done) 100 else it.progress) / 100f }.average().toFloat()

    fun forModule(m: UniModule, tasks: List<Task>, topics: List<Topic>, assessments: List<Assessment>, ctx: PlanContext): ModuleProgress {
        val mt = tasks.filter { it.moduleId == m.id }
        val tp = topics.filter { it.moduleId == m.id }
        return ModuleProgress(
            m, taskProgress(mt), mt.count { it.done }, mt.size,
            if (tp.isEmpty()) 0 else tp.map { it.confidence }.average().toInt(),
            weightedGrade(assessments.filter { it.moduleId == m.id }),
            ctx.minutesStudied(m.id, 14),
        )
    }
}
