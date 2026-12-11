package com.sapnaskitchen.aiagent.features.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.format.formatRelative
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.FilterChipRow
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkSearchField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.tone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

enum class OrderFilter(val label: String, val matches: (Order) -> Boolean) {
    ACTIVE("Active", { it.status.isActive }),
    PENDING("Needs approval", { it.status == OrderStatus.PENDING_OWNER_CONFIRMATION || it.status == OrderStatus.AWAITING_CONFIRMATION }),
    REVIEW("Manual review", { it.needsAttention }),
    KITCHEN("In kitchen", { it.status in OrderStatus.kitchenQueue }),
    DELIVERY("Delivery", { it.status in OrderStatus.deliveryQueue }),
    PRIORITY("Priority requests", { it.priorityRequested && it.status.isActive }),
    DONE("Delivered", { it.status == OrderStatus.DELIVERED }),
    CANCELLED("Cancelled", { it.status == OrderStatus.CANCELLED }),
    ALL("All", { true }),
}

data class OrdersUiState(
    val loading: Boolean = true,
    val query: String = "",
    val filter: OrderFilter = OrderFilter.ACTIVE,
    val orders: List<Order> = emptyList(),
    val totalCount: Int = 0,
)

@HiltViewModel
class OrdersViewModel @Inject constructor(repository: OrderRepository) : ViewModel() {
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(OrderFilter.ACTIVE)

    val state = combine(repository.observeOrders(), query, filter) { all, q, f ->
        val needle = q.trim().lowercase()
        val filtered = all.filter { f.matches(it) }.filter {
            needle.isEmpty() || it.orderNumber.lowercase().contains(needle) ||
                it.customerName.lowercase().contains(needle) || it.customerPhone.contains(needle) ||
                it.items.any { item -> item.name.lowercase().contains(needle) }
        }
        OrdersUiState(false, q, f, filtered, all.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OrdersUiState())

    fun onQuery(q: String) { query.value = q }
    fun onFilter(f: OrderFilter) { filter.value = f }
}

@Composable
fun OrdersScreen(onOpenOrder: (Long) -> Unit, onNewOrder: () -> Unit, vm: OrdersViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    SkScreen(
        title = "Orders",
        subtitle = if (state.loading) null else "${state.totalCount} total",
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onNewOrder, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New order") })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = Spacing.screen)) {
            SkSearchField(state.query, vm::onQuery, "Search name, phone, order no. or item")
            FilterChipRow(OrderFilter.entries, state.filter, { it.label }, vm::onFilter)
            when {
                state.loading -> LoadingState()
                state.totalCount == 0 -> EmptyState(
                    Icons.Default.ReceiptLong, "No orders yet",
                    "Orders you add manually appear here. WhatsApp orders will appear here once WhatsApp is connected in a later phase.",
                    actionLabel = "Add manual order", onAction = onNewOrder,
                )
                state.orders.isEmpty() -> EmptyState(Icons.Default.SearchOff, "Nothing matches", "Try a different search or filter.")
                else -> LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    contentPadding = PaddingValues(top = Spacing.sm, bottom = 96.dp),
                ) {
                    items(state.orders, key = { it.id }) { order -> OrderCard(order) { onOpenOrder(order.id) } }
                }
            }
        }
    }
}


@Composable
fun OrderCard(order: Order, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    SkCard(onClick = onClick, contentPadding = PaddingValues(Spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(order.customerName, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${order.orderNumber} · ${formatRelative(order.createdAt)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusPill(order.status.label, order.status.tone())
        }
        if (order.needsManualReview && order.status.isActive) {
            Spacer(Modifier.height(Spacing.xs))
            StatusPill(if (order.receivedWhileClosed) "Received while closed · review" else "Manual review", com.sapnaskitchen.aiagent.coreui.components.StatusTone.Warning)
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            order.items.joinToString { "${it.quantity}× ${it.name}" },
            style = MaterialTheme.typography.bodyMedium, maxLines = 2,
        )
        Spacer(Modifier.height(Spacing.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatRupees(order.totalPaise), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(order.source.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) {
            Spacer(Modifier.height(Spacing.md))
            trailing()
        }
    }
}
