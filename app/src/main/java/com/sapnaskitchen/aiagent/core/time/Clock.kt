package com.sapnaskitchen.aiagent.core.time

import javax.inject.Inject
import javax.inject.Singleton

/** Abstraction over wall-clock time so business logic stays testable. */
fun interface Clock {
    fun now(): Long
}

@Singleton
class SystemClock @Inject constructor() : Clock {
    override fun now(): Long = System.currentTimeMillis()
}
