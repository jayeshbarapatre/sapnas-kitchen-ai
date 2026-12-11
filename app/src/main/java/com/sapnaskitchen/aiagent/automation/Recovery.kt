package com.sapnaskitchen.aiagent.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class RecoveryReport(val aiPaused: Boolean, val ordersSentToReview: List<String>)

/**
 * Makes the app safe after a reboot or a crash. It only ever moves things to a SAFER state:
 * it never opens the kitchen, never resumes AI and never repeats or starts a delivery booking.
 */
@Singleton
class StartupRecovery @Inject constructor(
    private val settings: SettingsRepository,
    private val orders: OrderRepository,
    private val lifecycle: OrderLifecycle,
    private val audit: AuditRepository,
    private val notifier: OwnerNotifier,
) {
    suspend fun run(afterReboot: Boolean): RecoveryReport {
        var paused = false
        if (afterReboot && settings.settings.first().aiStatus == AiStatus.ACTIVE) {
            settings.update { it.copy(aiStatus = AiStatus.PAUSED) }
            paused = true
        }
        // A booking that was "in progress" when the app stopped has an unknown outcome. Never retry it: send to review.
        val uncertain = orders.ordersWithStatus(listOf(OrderStatus.BOOKING_IN_PROGRESS))
        val moved = uncertain.mapNotNull { o ->
            lifecycle.transition(o, OrderStatus.NEEDS_MANUAL_REVIEW, actor = "SYSTEM",
                note = "App restarted during booking — outcome unknown. Check Porter before booking again.")
            o.orderNumber
        }
        if (paused || moved.isNotEmpty()) {
            val text = buildList {
                if (paused) add("AI was paused after the phone restarted. Resume it from the dashboard when ready.")
                if (moved.isNotEmpty()) add("Check delivery for ${moved.joinToString()} — booking outcome unknown.")
            }.joinToString(" ")
            audit.log(AuditCategory.SYSTEM, if (afterReboot) "Recovery after reboot" else "Recovery after app restart", text)
            notifier.alert("Sapna's Kitchen restarted", text)
        }
        return RecoveryReport(paused, moved)
    }
}

@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject lateinit var recovery: StartupRecovery

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { recovery.run(afterReboot = true) } finally { pending.finish() }
        }
    }
}
