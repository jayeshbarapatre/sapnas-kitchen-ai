package com.sapnaskitchen.aiagent.core.result

/**
 * Outcome of an owner action guarded by business rules.
 * [Blocked] carries human-readable reasons that the UI shows verbatim.
 */
sealed interface ActionResult {
    data object Success : ActionResult
    data class Blocked(val reasons: List<String>) : ActionResult {
        constructor(reason: String) : this(listOf(reason))
        val message: String get() = reasons.joinToString("\n")
    }
}
