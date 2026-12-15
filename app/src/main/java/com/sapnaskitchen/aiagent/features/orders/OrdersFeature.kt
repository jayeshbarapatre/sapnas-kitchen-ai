package com.sapnaskitchen.aiagent.features.orders

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.format.formatRelative
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.coreui.components.Avatar
import com.sapnaskitchen.aiagent.coreui.components.Divider
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.FilterChipRow
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkSearchField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.stage
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.MonoNumberStyle
import com.sapnaskitchen.aiagent.coreui.theme.Radius
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class OrderFilter(val label: String, val matches: (Order) -> Boolean) {
    ACTIVE("Active", { it.status.isActive }),
    NEEDS_ACTION("Needs Action", {
        it.status == OrderStatus.PENDING_OWNER_CONFIRMATION ||
            it.status == OrderStatus.AWAITING_CONFIRMATION ||
            it.needsAttention
    }),
    KITCHEN("Kitchen", { it.status in OrderStatus.kitchenQueue }),
    DELIVERY("Delivery", { it.status in OrderStatus.deliveryQueue }),
    DONE("Done", { it.status == OrderStatus.DELIVERED || it.status == OrderStatus.CANCELLED }),
    ALL("All", { true }),
}

data class OrdersUiState(
    val loading: Boolean = true,
    val query: String = "",
    val filter: OrderFilter = OrderFilter.ACTIVE,
    val orders: List<Order> = emptyList(),
    val totalCount: Int = 0,
    val counts: Map<OrderFilter, Int> = emptyMap(),
)

@HiltViewModel
class OrdersViewModel @Inject constructor(
    repository: OrderRepository,
    private val actions: OrderActions,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(OrderFilter.ACTIVE)
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    val state = combine(repository.observeOrders(), query, filter) { all, q, f ->
        val needle = q.trim().lowercase()
        val filtered = all.filter { f.matches(it) }.filter {
            needle.isEmpty() || it.orderNumber.lowercase().contains(needle) ||
                it.customerName.lowercase().contains(needle) || it.customerPhone.contains(needle) ||
                it.items.any { item -> item.name.lowercase().contains(needle) }
        }
        val counts = OrderFilter.entries.associateWith { ef -> all.count { ef.matches(it) } }
        OrdersUiState(false, q, f, filtered, all.size, counts)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OrdersUiState())

    fun onQuery(q: String) { query.value = q }
    fun onFilter(f: OrderFilter) { filter.value = f }
    fun advance(order: Order) = viewModelScope.launch { _messages.send(actions.advance(order)) }
}

@Composable
fun OrdersScreen(onOpenOrder: (Long) -> Unit, onNewOrder: () -> Unit, vm: OrdersViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    SkScreen(
        title = "Orders",
        subtitle = if (state.loading) null else "${state.totalCount} total · ${state.orders.size} shown",
        messages = vm.messages,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewOrder, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New order") },
                shape = RoundedCornerShape(Radius.control), containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = Spacing.screen)) {
            SkSearchField(state.query, vm::onQuery, "Search name, phone, order no. or item")
            Spacer(Modifier.height(Spacing.sm))
            FilterChipRow(
                OrderFilter.entries,
                state.filter,
                { f ->
                    val c = state.counts[f] ?: 0
                    if (c > 0 && f != OrderFilter.ALL) "${f.label} ($c)" else f.label
                },
                vm::onFilter,
            )
            when {
                state.loading -> LoadingState()
                state.totalCount == 0 -> EmptyState(
                    SkIcons.Receipt, "No orders yet",
                    "Orders you add manually, and orders confirmed from WhatsApp chats, appear here.",
                    actionLabel = "Add manual order", onAction = onNewOrder,
                )
                state.orders.isEmpty() -> EmptyState(Icons.Default.SearchOff, "Nothing matches", "Try a different search or filter.")
                else -> LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    contentPadding = PaddingValues(top = Spacing.md, bottom = 112.dp),
                ) {
                    items(state.orders, key = { it.id }) { order ->
                        val step = order.primaryStep()
                        OrderCard(
                            order = order,
                            trailing = step?.let { s ->
                                {
                                    val canQuickAdvance = s.action == PrimaryAction.TRANSITION ||
                                        s.action == PrimaryAction.CUSTOMER_CONFIRMED ||
                                        s.action == PrimaryAction.ADVANCE_TO_DELIVERY
                                    PrimaryButton(
                                        text = s.label,
                                        onClick = {
                                            if (canQuickAdvance) vm.advance(order) else onOpenOrder(order.id)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        icon = Icons.Default.Check,
                                    )
                                }
                            },
                            modifier = Modifier.animateItem(),
                        ) { onOpenOrder(order.id) }
                    }
                }
            }
        }
    }
}

/** Premium order card: number, customer, phone, items, total, address, time, stage, and an AI indicator for WhatsApp/AI orders. */
@Composable
fun OrderCard(order: Order, trailing: (@Composable () -> Unit)? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val stage = order.status.stage()
    SkCard(modifier = modifier, onClick = onClick, contentPadding = PaddingValues(Spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(order.customerName, 44.dp)
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(order.customerName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(Spacing.xs))
                    StatusPill(stage.label, stage.tone)
                }
                Text("#${order.orderNumber} · ${formatRelative(order.createdAt)}",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(Spacing.md))
        Text(order.items.joinToString(" · ") { "${it.quantity}× ${it.name}" }, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        if (order.deliveryAddress.isNotBlank()) {
            Spacer(Modifier.height(Spacing.xs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(SkIcons.Pin, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(order.deliveryAddress, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (order.needsManualReview && order.status.isActive) {
            Spacer(Modifier.height(Spacing.sm))
            StatusPill(if (order.receivedWhileClosed) "Received while closed · review" else "Manual review", StatusTone.Warning)
        }
        Spacer(Modifier.height(Spacing.md))
        Divider()
        Spacer(Modifier.height(Spacing.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatRupees(order.totalPaise), style = MaterialTheme.typography.titleLarge.merge(MonoNumberStyle), modifier = Modifier.weight(1f))
            if (order.source != OrderSource.MANUAL) {
                Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(SkIcons.Sparkle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (order.source == OrderSource.WHATSAPP) "AI · WhatsApp" else order.source.label,
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Text(order.customerPhone.ifBlank { "Manual" }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.height(Spacing.md))
            trailing()
        }
    }
}
