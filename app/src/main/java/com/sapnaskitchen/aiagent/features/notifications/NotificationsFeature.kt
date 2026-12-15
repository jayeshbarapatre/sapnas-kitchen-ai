package com.sapnaskitchen.aiagent.features.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine
import com.sapnaskitchen.aiagent.automation.notifications.WorkflowWatchdogRunner
import com.sapnaskitchen.aiagent.core.format.formatDateTime
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.FilterChipRow
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.NotificationCategory
import com.sapnaskitchen.aiagent.domain.model.NotificationDeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.NotificationPreferences
import com.sapnaskitchen.aiagent.domain.model.NotificationPriority
import com.sapnaskitchen.aiagent.domain.model.NotificationSoundPreset
import com.sapnaskitchen.aiagent.domain.model.OwnerNotification
import com.sapnaskitchen.aiagent.domain.repository.OwnerNotificationRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.integrations.push.FcmPushTransport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class NotificationFilter(val label: String) {
    ALL("All"),
    TAKEOVER("Takeover"),
    ORDER("Orders"),
    PAYMENT("Payments"),
    SYSTEM("System"),
}

@HiltViewModel
class NotificationCenterViewModel @Inject constructor(
    private val repo: OwnerNotificationRepository,
    private val watchdog: WorkflowWatchdogRunner,
) : ViewModel() {
    val filter = MutableStateFlow(NotificationFilter.ALL)

    val state = combine(repo.observeAll(250), repo.observeUnreadCount(), filter) { items, unread, f ->
        val visible = when (f) {
            NotificationFilter.ALL -> items
            NotificationFilter.TAKEOVER -> items.filter { it.category == NotificationCategory.TAKEOVER }
            NotificationFilter.ORDER -> items.filter { it.category == NotificationCategory.ORDER }
            NotificationFilter.PAYMENT -> items.filter { it.category == NotificationCategory.PAYMENT }
            NotificationFilter.SYSTEM -> items.filter { it.category == NotificationCategory.SYSTEM }
        }
        Triple(visible, unread, f)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Triple(emptyList(), 0, NotificationFilter.ALL))

    fun markRead(id: Long) = viewModelScope.launch { repo.markRead(id) }
    fun markAllRead() = viewModelScope.launch { repo.markAllRead() }
    suspend fun checkTimeoutsNow() = watchdog.runOnce()
}

@Composable
fun NotificationCenterScreen(
    onBack: () -> Unit,
    onOpenOrder: (Long) -> Unit,
    onOpenConversation: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    vm: NotificationCenterViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val (items, unread, filter) = state
    val scope = rememberCoroutineScope()
    var watchdogNotice by remember { mutableStateOf<String?>(null) }

    SkScreen(
        title = "Notification Center",
        subtitle = "$unread unread · Real-time order, delivery, payment & AI takeover alerts",
        onBack = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    SecondaryButton("Mark read", onClick = vm::markAllRead, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = Spacing.sm))
                    SecondaryButton(
                        "Delays",
                        onClick = {
                            scope.launch {
                                val r = vm.checkTimeoutsNow()
                                watchdogNotice = "Delayed orders: ${r.delayedOrdersFlagged} · Timeouts: ${r.timedOutWorkflowsFlagged} · FCM retries: ${r.retriedNotifications}"
                            }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = Spacing.sm),
                    )
                    SecondaryButton("Settings", onClick = onOpenSettings, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = Spacing.sm))
                }
                watchdogNotice?.let {
                    Spacer(Modifier.height(Spacing.xs))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            item {
                FilterChipRow(
                    options = NotificationFilter.entries,
                    selected = filter,
                    label = { it.label },
                    onSelect = { vm.filter.value = it },
                )
            }
            if (items.isEmpty()) {
                item {
                    EmptyState(
                        icon = SkIcons.Bell,
                        title = "No notifications yet",
                        message = "All 15 order milestones, payment alerts, and critical AI takeover events appear here with timestamps and delivery diagnostics.",
                    )
                }
            } else {
                items(items, key = { it.id }) { n ->
                    NotificationItemCard(
                        n = n,
                        onOpen = {
                            vm.markRead(n.id)
                            when {
                                n.conversationId != null && n.category == NotificationCategory.TAKEOVER -> onOpenConversation(n.conversationId)
                                n.orderId != null -> onOpenOrder(n.orderId)
                                n.conversationId != null -> onOpenConversation(n.conversationId)
                            }
                        },
                    )
                }
            }
            item { Spacer(Modifier.height(Spacing.lg)) }
        }
    }
}

@Composable
private fun NotificationItemCard(n: OwnerNotification, onOpen: () -> Unit) {
    val tone = when (n.priority) {
        NotificationPriority.CRITICAL -> StatusTone.Danger
        NotificationPriority.HIGH -> StatusTone.Warning
        NotificationPriority.NORMAL -> StatusTone.Info
    }
    SkCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            StatusPill(n.eventType.label, tone)
            Text(if (n.isRead) "Read" else "UNREAD", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                color = if (n.isRead) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(n.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(n.body, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(Spacing.xs))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDateTime(n.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            n.amountPaise?.let { Text(formatRupees(it), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold) }
        }
        Text("Delivery: ${n.deliveryStatus.label}${n.deliveryError?.let { " ($it)" }.orEmpty()}",
            style = MaterialTheme.typography.labelSmall,
            color = if (n.deliveryStatus == NotificationDeliveryStatus.FCM_FAILED || n.deliveryStatus == NotificationDeliveryStatus.LOCAL_FAILED_PERMISSION)
                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        if (n.orderId != null || n.conversationId != null) {
            TextButton(onClick = onOpen, contentPadding = PaddingValues(0.dp)) {
                Text(if (n.category == NotificationCategory.TAKEOVER && n.conversationId != null) "Open Customer Conversation" else "Open Order")
            }
        }
    }
}

@HiltViewModel
class NotificationSettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val fcmTransport: FcmPushTransport,
) : ViewModel() {
    val prefs = settingsRepository.settings.map { it.notifications }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationPreferences())

    fun update(transform: (NotificationPreferences) -> NotificationPreferences) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(notifications = transform(it.notifications)) }
        }
    }

    suspend fun refreshFcm() = fcmTransport.refreshTokenDiagnostics()
}

@Composable
fun NotificationSettingsScreen(
    onBack: () -> Unit,
    vm: NotificationSettingsViewModel = hiltViewModel(),
) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var fcmCheckStatus by remember { mutableStateOf<String?>(null) }

    SkScreen(title = "Notification Settings", subtitle = "Categories, critical takeover policy, quiet hours & FCM", onBack = onBack) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            item { SectionHeader("Critical Alert Policy (High Priority)") }
            item {
                SkCard {
                    ToggleRow("AI Takeover alerts", "Immediate alert when AI stops or human help requested", p.criticalTakeoverEnabled) { v ->
                        vm.update { it.copy(criticalTakeoverEnabled = v) }
                    }
                    ToggleRow("Payment failures", "Immediate alert on failed or mismatched payments", p.criticalPaymentFailureEnabled) { v ->
                        vm.update { it.copy(criticalPaymentFailureEnabled = v) }
                    }
                    ToggleRow("Operational / API errors", "WhatsApp Cloud API, AI, and Porter failures", p.criticalSystemErrorEnabled) { v ->
                        vm.update { it.copy(criticalSystemErrorEnabled = v) }
                    }
                    ToggleRow("Bypass quiet hours for critical alerts", "Recommended: critical incidents never wait for morning", p.criticalBypassesQuietHours) { v ->
                        vm.update { it.copy(criticalBypassesQuietHours = v) }
                    }
                }
            }
            item { SectionHeader("Order & Operational Categories") }
            item {
                SkCard {
                    ToggleRow("Order lifecycle", "New orders, delays, cancellations", p.orderLifecycleEnabled) { v ->
                        vm.update { it.copy(orderLifecycleEnabled = v) }
                    }
                    ToggleRow("Chef WhatsApp updates", "Accepted, preparing, ready, rejected", p.chefUpdatesEnabled) { v ->
                        vm.update { it.copy(chefUpdatesEnabled = v) }
                    }
                    ToggleRow("Porter delivery updates", "Requested, confirmed, failed, picked up, completed", p.deliveryUpdatesEnabled) { v ->
                        vm.update { it.copy(deliveryUpdatesEnabled = v) }
                    }
                    ToggleRow("Payment QR & confirmations", "QR sent and payment verified receipts", p.paymentUpdatesEnabled) { v ->
                        vm.update { it.copy(paymentUpdatesEnabled = v) }
                    }
                }
            }
            item { SectionHeader("Quiet Hours, Sound & Timeouts") }
            item {
                SkCard {
                    ToggleRow("Quiet hours for ordinary alerts", "Suppresses normal alerts (${p.quietStartHour}:00–${p.quietEndHour}:00)", p.quietHoursEnabled) { v ->
                        vm.update { it.copy(quietHoursEnabled = v) }
                    }
                    ToggleRow("Notification sound", "Audible notification chime", p.soundEnabled) { v ->
                        vm.update { it.copy(soundEnabled = v) }
                    }
                    ToggleRow("Vibration", "Haptic alert on arrival", p.vibrationEnabled) { v ->
                        vm.update { it.copy(vibrationEnabled = v) }
                    }
                    FilterChipRow(
                        options = NotificationSoundPreset.entries,
                        selected = p.soundPreset,
                        label = { it.label },
                        onSelect = { preset -> vm.update { it.copy(soundPreset = preset) } },
                    )
                    Spacer(Modifier.height(Spacing.xs))
                    Text("Chef delay timeout: ${p.chefTimeoutMinutes} min", style = MaterialTheme.typography.bodyMedium)
                    FilterChipRow(
                        options = listOf(5, 10, 15, 30),
                        selected = p.chefTimeoutMinutes,
                        label = { "${it}m" },
                        onSelect = { m -> vm.update { it.copy(chefTimeoutMinutes = m) } },
                    )
                }
            }
            item { SectionHeader("Firebase Cloud Messaging (FCM) Diagnostics") }
            item {
                SkCard {
                    ToggleRow("Enable FCM push transport", "Background/closed-app push delivery when Firebase is configured", p.fcmEnabled) { v ->
                        vm.update { it.copy(fcmEnabled = v) }
                    }
                    Text(fcmCheckStatus ?: p.fcmStatusDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(Spacing.xs))
                    PrimaryButton("Check FCM Registration", onClick = {
                        scope.launch {
                            val d = vm.refreshFcm()
                            fcmCheckStatus = d.detail
                        }
                    })
                }
            }
            item { Spacer(Modifier.height(Spacing.lg)) }
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = Spacing.md)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
