package com.fearmikey.garage.data.schedule

/**
 * The built-in monthly "Tire Pressure Check" (discussion #188). Vectura Garage Server has the same
 * rules in MaintenanceSchedule.kt; keep both identical.
 */
object TirePressureCheck {
    /** Stored in English like every built-in task name; shown through `taskNameRes`. */
    const val TASK_NAME = "Tire Pressure Check"

    fun isTask(taskName: String?): Boolean =
        taskName != null && CustomTaskNames.key(taskName) == CustomTaskNames.key(TASK_NAME)

    /**
     * Whether a custom rule already covers tire pressure under another name, such as the presets'
     * "Tire Pressure & Tread Inspection" and "Tire Rotation & Pressure Check". The built-in rule is
     * then hidden, so the vehicle doesn't get two cards for one job.
     */
    fun isCoveredBy(customTaskName: String): Boolean {
        val name = customTaskName.lowercase()
        return !isTask(customTaskName) && name.contains("pressure") && (name.contains("tire") || name.contains("tyre"))
    }

    /** A description that is only about pressure, e.g. "Checked tire pressure", not "New tires, set pressure". */
    fun isPressureOnly(description: String): Boolean {
        val text = description.lowercase()
        return text.contains("pressure") && REPLACEMENT_WORDS.none { text.contains(it) }
    }

    private val REPLACEMENT_WORDS = listOf("replac", "new", "install", "mount", "fitted", "swap", "chang")
}
