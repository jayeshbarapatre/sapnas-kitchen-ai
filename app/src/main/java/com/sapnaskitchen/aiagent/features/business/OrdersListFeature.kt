package com.sapnaskitchen.aiagent.features.business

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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.OrderView
import com.sapnaskitchen.aiagent.domain.business.BizPaymentStatus
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import javax.inject.Inject

enum class StatusFilter(val label: String) { ALL("All"), ACTIVE("Active"), RECEIVED("Received"), CONFIRMED("Confirmed"),
    PREPARING("Preparing"), READY("Ready"), DELIVERED("Delivered"), CANCELLED("Cancelled") }

enum class PayFilter(val label: String) { ANY("Any payment"), DUE("Balance due"), PAID("Paid"), REFUNDED("Refunded") }

enum class Period(val label: String) { ALL("All dates"), TODAY("Today"), YESTERDAY("Yesterday"), WEEK("This week"), MONTH("This month"),
    LAST_MONTH("Last month"), CUSTOM("Custom") }

data class OrderFilters(
    val query: String = "",
    val status: StatusFilter = StatusFilter.ALL,
    val pay: PayFilter = PayFilter.ANY,
    val period: Period = Period.ALL,
    val custom: Pair<LocalDate, LocalDate>? = null,
)

data class DayGroup(val day: LocalDate, val orders: List<OrderView>) {
    val totalPaise: Long get() = orders.filter { it.status != BizStatus.CANCELLED }.sumOf { it.totalPaise }
}

data class OrdersState(val groups: List<DayGroup>, val counts: Map<StatusFilter, Int>, val shown: Int, val shownTotal: Long, val dueTotal: Long)

@HiltViewModel
class OrdersListViewModel @Inject constructor(repo: BusinessRepository, handle: SavedStateHandle) : ViewModel() {
    val filters = MutableStateFlow(
        OrderFilters(pay = if (handle.get<Boolean>("dueOnly") == true) PayFilter.DUE else PayFilter.ANY),
    )

    val state = combine(repo.live, filters) { snap, f ->
        snap ?: return@combine null
        val today = LocalDate.now(Biz.zone)
        val (from, to) = when (f.period) {
            Period.ALL -> null to null
            Period.TODAY -> today to today
            Period.YESTERDAY -> today.minusDays(1) to today.minusDays(1)
            Period.WEEK -> today.with(java.time.DayOfWeek.MONDAY) to today
            Period.MONTH -> today.withDayOfMonth(1) to today
            Period.LAST_MONTH -> today.minusMonths(1).withDayOfMonth(1) to today.withDayOfMonth(1).minusDays(1)
            Period.CUSTOM -> f.custom?.first to f.custom?.second
        }
        val q = f.query.trim().lowercase()
        val digits = q.filter { it.isDigit() }
        val base = snap.orders.filter { o ->
            val d = o.orderAt.toLocalDate()
            (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to)) &&
                (q.isEmpty() || o.customerName.lowercase().contains(q) || o.orderNumber.lowercase().contains(q) ||
                    (digits.length >= 3 && o.phone.contains(digits)) || o.area.lowercase().contains(q) || o.itemSummary.lowercase().contains(q)) &&
                when (f.pay) {
                    PayFilter.ANY -> true
                    PayFilter.DUE -> o.balancePaise > 0 && o.status.isCommitted ||
                        (o.status == BizStatus.CANCELLED && o.paidPaise > 0)
                    PayFilter.PAID -> o.paymentStatus == BizPaymentStatus.PAID
                    PayFilter.REFUNDED -> o.paymentStatus == BizPaymentStatus.REFUNDED
                }
        }
        fun matches(o: OrderView, s: StatusFilter) = when (s) {
            StatusFilter.ALL -> true
            StatusFilter.ACTIVE -> o.status != BizStatus.DELIVERED && o.status != BizStatus.CANCELLED
            else -> o.status.name == s.name
        }
        val counts = StatusFilter.entries.associateWith { s -> base.count { matches(it, s) } }
        val shown = base.filter { matches(it, f.status) }.sortedByDescending { it.orderAt }
        OrdersState(
            groups = shown.groupBy { it.orderAt.toLocalDate() }.map { (d, l) -> DayGroup(d, l) },
            counts = counts, shown = shown.size, shownTotal = shown.filter { it.status != BizStatus.CANCELLED }.sumOf { it.totalPaise },
            dueTotal = shown.filter { it.status.isCommitted }.sumOf { it.balancePaise },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun update(f: (OrderFilters) -> OrderFilters) { filters.value = f(filters.value) }
}

@Composable
fun BizOrdersScreen(
    onOpen: (Long) -> Unit,
    onNew: () -> Unit,
    onImport: () -> Unit,
    onBack: (() -> Unit)? = null,
    vm: OrdersListViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val f by vm.filters.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(false) }
    var pickRange by remember { mutableStateOf(false) }
    BizScaffold(
        title = if (f.pay == PayFilter.DUE) "Payments due" else "Orders",
        onBack = onBack,
        subtitle = state?.let { "${it.shown} orders · ${rupees(it.shownTotal)}" + if (it.dueTotal > 0) " · due ${rupees(it.dueTotal)}" else "" },
        actions = {
            IconButton(onClick = onImport) { Icon(Icons.Filled.ContentPaste, "Import WhatsApp text") }
            IconButton(onClick = { searching = !searching; if (!searching) vm.update { it.copy(query = "") } }) {
                Icon(if (searching) Icons.Filled.Close else Icons.Filled.Search, "Search")
            }
        },
        floating = {
            ExtendedFloatingActionButton(onClick = onNew, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("New order") },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Column(Modifier.padding(horizontal = Biz.pad), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (searching) Field(f.query, { q -> vm.update { it.copy(query = q) } }, "Name, mobile, order ID, area or product")
                ChipRow {
                    StatusFilter.entries.forEach { s ->
                        Chip(s.label, f.status == s, { vm.update { it.copy(status = s) } }, count = state?.counts?.get(s))
                    }
                }
                ChipRow {
                    Period.entries.forEach { p ->
                        Chip(if (p == Period.CUSTOM && f.custom != null) "${fmtDayDate(f.custom!!.first)} – ${fmtDayDate(f.custom!!.second)}" else p.label,
                            f.period == p, { if (p == Period.CUSTOM) pickRange = true else vm.update { it.copy(period = p) } })
                    }
                }
                ChipRow {
                    PayFilter.entries.forEach { p -> Chip(p.label, f.pay == p, { vm.update { it.copy(pay = p) } }) }
                }
            }
            val s = state ?: return@Column
            LazyColumn(
                contentPadding = PaddingValues(start = Biz.pad, end = Biz.pad, top = 6.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (s.groups.isEmpty()) item { EmptyNote("No orders match these filters.") }
                s.groups.forEach { g ->
                    item(key = "h" + g.day) {
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(fmtDay(g.day), Modifier.weight(1f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${g.orders.size} · ${rupees(g.totalPaise)}", style = Biz.num, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(g.orders, key = { it.id }) { o -> OrderRow(o, onClick = { onOpen(o.id) }, showDate = false) }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
    if (pickRange) DateRangePickDialog(onDismiss = { pickRange = false }, onPick = { a, b -> vm.update { it.copy(period = Period.CUSTOM, custom = a to b) } })
}
