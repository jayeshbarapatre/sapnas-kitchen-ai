package com.sapnaskitchen.aiagent.features.takeover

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.automation.takeover.TakeoverCoordinator
import com.sapnaskitchen.aiagent.core.format.formatTime
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.FilterChipRow
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkSearchField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState
import com.sapnaskitchen.aiagent.domain.model.TakeoverIncident
import com.sapnaskitchen.aiagent.domain.repository.TakeoverRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class InterventionTab(val label: String) {
    PENDING_TAKEOVER("Pending"),
    ASSIGNED("Assigned"),
    ACTIVE_HUMAN("Active"),
    WAITING_CUSTOMER("Waiting"),
    RESOLVED("Resolved"),
    ALL("All"),
}

data class InterventionUiState(
    val query: String = "",
    val tab: InterventionTab = InterventionTab.PENDING_TAKEOVER,
    val incidents: List<TakeoverIncident> = emptyList(),
    val counts: Map<InterventionTab, Int> = emptyMap(),
)

@HiltViewModel
class HumanInterventionViewModel @Inject constructor(
    takeovers: TakeoverRepository,
    private val coordinator: TakeoverCoordinator,
    val clock: Clock,
) : ViewModel() {
    val query = MutableStateFlow("")
    val tab = MutableStateFlow(InterventionTab.PENDING_TAKEOVER)

    val state = combine(takeovers.observeAll(), query, tab) { list, q, t ->
        val filteredByQuery = if (q.isBlank()) list else {
            val lq = q.trim().lowercase()
            list.filter {
                it.customerPhone.lowercase().contains(lq) ||
                    it.customerName.lowercase().contains(lq) ||
                    (it.orderNumber?.lowercase()?.contains(lq) == true) ||
                    it.reason.label.lowercase().contains(lq)
            }
        }
        val counts = mapOf(
            InterventionTab.PENDING_TAKEOVER to list.count {
                it.state in setOf(ConversationWorkflowState.NEEDS_HUMAN, ConversationWorkflowState.AI_UNCERTAIN, ConversationWorkflowState.SYSTEM_ERROR)
            },
            InterventionTab.ASSIGNED to list.count { it.state == ConversationWorkflowState.HUMAN_ASSIGNED },
            InterventionTab.ACTIVE_HUMAN to list.count { it.state == ConversationWorkflowState.HUMAN_HANDLING },
            InterventionTab.WAITING_CUSTOMER to list.count { it.state == ConversationWorkflowState.WAITING_FOR_CUSTOMER },
            InterventionTab.RESOLVED to list.count { it.state == ConversationWorkflowState.RESOLVED },
            InterventionTab.ALL to list.size,
        )
        val tabFiltered = when (t) {
            InterventionTab.PENDING_TAKEOVER -> filteredByQuery.filter {
                it.state in setOf(ConversationWorkflowState.NEEDS_HUMAN, ConversationWorkflowState.AI_UNCERTAIN, ConversationWorkflowState.SYSTEM_ERROR)
            }
            InterventionTab.ASSIGNED -> filteredByQuery.filter { it.state == ConversationWorkflowState.HUMAN_ASSIGNED }
            InterventionTab.ACTIVE_HUMAN -> filteredByQuery.filter { it.state == ConversationWorkflowState.HUMAN_HANDLING }
            InterventionTab.WAITING_CUSTOMER -> filteredByQuery.filter { it.state == ConversationWorkflowState.WAITING_FOR_CUSTOMER }
            InterventionTab.RESOLVED -> filteredByQuery.filter { it.state == ConversationWorkflowState.RESOLVED }
            InterventionTab.ALL -> filteredByQuery
        }
        InterventionUiState(q, t, tabFiltered, counts)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InterventionUiState())

    suspend fun takeOver(conversationId: Long) = coordinator.takeOver(conversationId, "Owner")
    suspend fun assign(conversationId: Long, agentName: String) = coordinator.assignToAgent(conversationId, agentName)
    suspend fun resolve(conversationId: Long) = coordinator.resolve(conversationId, "Owner")
    suspend fun resumeAi(conversationId: Long) = coordinator.resumeAi(conversationId, "Owner")
}

@Composable
fun HumanInterventionScreen(
    onBack: () -> Unit,
    onOpenConversation: (Long) -> Unit,
    onOpenOrder: (Long) -> Unit,
    vm: HumanInterventionViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var assignTarget by remember { mutableStateOf<TakeoverIncident?>(null) }
    var agentName by remember { mutableStateOf("") }

    SkScreen(
        title = "Human Intervention Center",
        subtitle = "AI pause, human takeover & controller lock queue",
        onBack = onBack,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item {
                SkSearchField(
                    query = state.query,
                    onQueryChange = { vm.query.value = it },
                    placeholder = "Search customer phone or Order ID",
                )
            }
            item {
                FilterChipRow(
                    options = InterventionTab.entries,
                    selected = state.tab,
                    label = { t ->
                        val c = state.counts[t] ?: 0
                        if (c > 0 && t != InterventionTab.ALL) "${t.label} ($c)" else t.label
                    },
                    onSelect = { vm.tab.value = it },
                )
            }
            if (state.incidents.isEmpty()) {
                item {
                    EmptyState(
                        icon = SkIcons.Shield,
                        title = "No incidents in ${state.tab.label}",
                        message = "When AI escalates, fails twice, or an API/delivery/payment error occurs, incidents appear here with full context.",
                    )
                }
            } else {
                items(state.incidents, key = { it.id }) { incident ->
                    TakeoverIncidentCard(
                        incident = incident,
                        nowMs = vm.clock.now(),
                        onOpenConversation = { onOpenConversation(incident.conversationId) },
                        onOpenOrder = { incident.orderId?.let(onOpenOrder) },
                        onTakeOver = { scope.launch { vm.takeOver(incident.conversationId) } },
                        onAssignClick = {
                            agentName = incident.assignedAgent.orEmpty()
                            assignTarget = incident
                        },
                        onResolve = { scope.launch { vm.resolve(incident.conversationId) } },
                        onResumeAi = { scope.launch { vm.resumeAi(incident.conversationId) } },
                    )
                }
            }
            item { Spacer(Modifier.height(Spacing.lg)) }
        }
    }

    assignTarget?.let { inc ->
        AlertDialog(
            onDismissRequest = { assignTarget = null },
            title = { Text("Assign to agent") },
            text = {
                OutlinedTextField(
                    value = agentName,
                    onValueChange = { agentName = it },
                    label = { Text("Agent name (e.g. Sapna / Shift Manager)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = agentName.trim()
                        if (name.isNotEmpty()) {
                            scope.launch { vm.assign(inc.conversationId, name) }
                            assignTarget = null
                        }
                    },
                ) { Text("Assign") }
            },
            dismissButton = { TextButton(onClick = { assignTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TakeoverIncidentCard(
    incident: TakeoverIncident,
    nowMs: Long,
    onOpenConversation: () -> Unit,
    onOpenOrder: () -> Unit,
    onTakeOver: () -> Unit,
    onAssignClick: () -> Unit,
    onResolve: () -> Unit,
    onResumeAi: () -> Unit,
) {
    val tone = when (incident.state) {
        ConversationWorkflowState.NEEDS_HUMAN, ConversationWorkflowState.SYSTEM_ERROR -> StatusTone.Danger
        ConversationWorkflowState.AI_UNCERTAIN, ConversationWorkflowState.WAITING_FOR_CUSTOMER -> StatusTone.Warning
        ConversationWorkflowState.HUMAN_ASSIGNED, ConversationWorkflowState.HUMAN_HANDLING -> StatusTone.Info
        ConversationWorkflowState.RESOLVED, ConversationWorkflowState.AI_RESUMED, ConversationWorkflowState.AI_ACTIVE -> StatusTone.Success
        ConversationWorkflowState.AI_PROCESSING -> StatusTone.Neutral
    }
    val elapsedMin = ((nowMs - incident.createdAt) / 60_000L).coerceAtLeast(0)

    SkCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(incident.customerName.ifBlank { incident.customerPhone }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("${incident.customerPhone} · ${elapsedMin}m ago (${formatTime(incident.createdAt)})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusPill(incident.state.label, tone)
        }
        Spacer(Modifier.height(Spacing.xs))
        Text("Reason: ${incident.reason.label}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        if (incident.reasonDetail.isNotBlank()) {
            Text(incident.reasonDetail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (incident.lastCustomerMessage.isNotBlank()) {
            Spacer(Modifier.height(Spacing.xs))
            Text("Last message: \"${incident.lastCustomerMessage}\"", style = MaterialTheme.typography.bodySmall)
        }
        Text("Last completed step: ${incident.lastCompletedStep}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Required action: ${incident.requiredAction}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        incident.assignedAgent?.let {
            Text("Assigned agent: $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
        }
        incident.orderNumber?.let { ord ->
            TextButton(onClick = onOpenOrder, contentPadding = PaddingValues(0.dp)) {
                Text("View Order $ord")
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            PrimaryButton("Open Chat", onClick = onOpenConversation, modifier = Modifier.weight(1f))
            if (incident.state != ConversationWorkflowState.HUMAN_HANDLING && incident.state != ConversationWorkflowState.RESOLVED) {
                SecondaryButton("Take Over", onClick = onTakeOver, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (incident.state != ConversationWorkflowState.RESOLVED) {
                SecondaryButton("Assign Agent", onClick = onAssignClick, modifier = Modifier.weight(1f))
                SecondaryButton("Resolve", onClick = onResolve, modifier = Modifier.weight(1f))
            }
            SecondaryButton("Resume AI", onClick = onResumeAi, modifier = Modifier.weight(1f))
        }
    }
}
