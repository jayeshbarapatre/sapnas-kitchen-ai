package com.sapnaskitchen.aiagent.features.business

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.data.business.AdminSyncManager
import com.sapnaskitchen.aiagent.data.business.AdvanceReminderLogic
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.BusinessSnapshot
import com.sapnaskitchen.aiagent.data.business.OrderView
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import com.sapnaskitchen.aiagent.domain.business.DateRange
import com.sapnaskitchen.aiagent.domain.business.FinanceEngine
import com.sapnaskitchen.aiagent.domain.business.FinanceSummary
import com.sapnaskitchen.aiagent.domain.business.ProductPerformance
import com.sapnaskitchen.aiagent.domain.business.TrendPoint
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

enum class HomeAnalyticsFilter(val label: String) {
    TODAY("Today"),
    YESTERDAY("Yesterday"),
    LAST_7("Last 7 Days"),
    LAST_30("Last 30 Days"),
    THIS_WEEK("This Week"),
    LAST_WEEK("Last Week"),
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
    THIS_YEAR("This Year"),
    CUSTOM("Custom"),
}

enum class DashboardChartMode(val label: String) {
    REV_VS_EXP("Rev vs Exp"),
    PROFIT("Profit"),
    REVENUE("Revenue"),
    EXPENSES("Expenses"),
    TOP_ITEMS("Best Sellers"),
}

enum class UpcomingFilter(val label: String) {
    TODAY("Today"),
    TOMORROW("Tomorrow"),
    NEXT_7("Next 7 Days"),
    ALL("All Upcoming"),
}

data class HomeState(
    val today: LocalDate,
    val analyticsFilter: HomeAnalyticsFilter,
    val analyticsRangeLabel: String,
    val summary: FinanceSummary,
    val trend: List<TrendPoint>,
    val topProducts: List<ProductPerformance>,
    val upcomingFilter: UpcomingFilter,
    val upcomingOrders: List<OrderView>,
    val active: List<OrderView>,
    val outstandingPaise: Long,
    val outstandingOrders: Int,
    val pendingRevenuePaise: Long,
    val totalCustomerCount: Int,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repo: BusinessRepository,
    private val syncManager: AdminSyncManager,
) : ViewModel() {
    val analyticsFilter = MutableStateFlow(HomeAnalyticsFilter.THIS_MONTH)
    val upcomingFilter = MutableStateFlow(UpcomingFilter.ALL)
    val customRange = MutableStateFlow<Pair<LocalDate, LocalDate>?>(null)
    val unreadNotifs = syncManager.notifications
        .combine(MutableStateFlow(Unit)) { list, _ -> list.count { !it.isRead } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val state = combine(repo.live, analyticsFilter, customRange, upcomingFilter) { snap, filter, custom, upFilter ->
        snap?.let { build(it, filter, custom, upFilter) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun build(
        s: BusinessSnapshot,
        filter: HomeAnalyticsFilter,
        custom: Pair<LocalDate, LocalDate>?,
        upFilter: UpcomingFilter,
    ): HomeState {
        val zone = Biz.zone
        val today = LocalDate.now(zone)
        val e = s.engine
        val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val (from, to) = when (filter) {
            HomeAnalyticsFilter.TODAY -> today to today
            HomeAnalyticsFilter.YESTERDAY -> today.minusDays(1) to today.minusDays(1)
            HomeAnalyticsFilter.LAST_7 -> today.minusDays(6) to today
            HomeAnalyticsFilter.LAST_30 -> today.minusDays(29) to today
            HomeAnalyticsFilter.THIS_WEEK -> thisMonday to today
            HomeAnalyticsFilter.LAST_WEEK -> thisMonday.minusWeeks(1) to thisMonday.minusDays(1)
            HomeAnalyticsFilter.THIS_MONTH -> today.withDayOfMonth(1) to today
            HomeAnalyticsFilter.LAST_MONTH -> today.minusMonths(1).withDayOfMonth(1) to today.withDayOfMonth(1).minusDays(1)
            HomeAnalyticsFilter.THIS_YEAR -> today.withDayOfYear(1) to today
            HomeAnalyticsFilter.CUSTOM -> custom ?: (today.minusDays(29) to today)
        }
        val range = DateRange.days(from, to, zone)
        val days = ChronoUnit.DAYS.between(from, to) + 1
        val bucket = when {
            days <= 31 -> FinanceEngine.Bucket.DAY
            days <= 120 -> FinanceEngine.Bucket.WEEK
            else -> FinanceEngine.Bucket.MONTH
        }
        val rangeLabel = if (from == to) fmtDayDate(from) else "${fmtDayDate(from)} – ${fmtDayDate(to)}"
        val activeOrders = s.orders.filter { it.status != BizStatus.DELIVERED && it.status != BizStatus.CANCELLED }
            .sortedBy { it.orderAt }
        val pendingRev = activeOrders.sumOf { it.productRevenuePaise }
        val upcoming = activeOrders.filter { it.requestedDeliveryAt != null }.filter { o ->
            val dDate = java.time.Instant.ofEpochMilli(o.requestedDeliveryAt!!).atZone(AdvanceReminderLogic.KOLKATA).toLocalDate()
            when (upFilter) {
                UpcomingFilter.TODAY -> dDate == today
                UpcomingFilter.TOMORROW -> dDate == today.plusDays(1)
                UpcomingFilter.NEXT_7 -> !dDate.isBefore(today) && !dDate.isAfter(today.plusDays(7))
                UpcomingFilter.ALL -> !dDate.isBefore(today)
            }
        }.sortedBy { it.requestedDeliveryAt }

        return HomeState(
            today = today,
            analyticsFilter = filter,
            analyticsRangeLabel = rangeLabel,
            summary = e.summary(range),
            trend = e.trend(range, bucket),
            topProducts = e.products(range).take(5),
            upcomingFilter = upFilter,
            upcomingOrders = upcoming,
            active = activeOrders,
            outstandingPaise = e.outstandingPaise(),
            outstandingOrders = e.outstandingOrders().size,
            pendingRevenuePaise = pendingRev,
            totalCustomerCount = s.customers.size,
        )
    }

    fun advance(order: OrderView) {
        val next = when (order.status) {
            BizStatus.RECEIVED -> BizStatus.CONFIRMED
            BizStatus.CONFIRMED -> BizStatus.PREPARING
            BizStatus.PREPARING -> BizStatus.READY
            BizStatus.READY -> BizStatus.DELIVERED
            else -> return
        }
        viewModelScope.launch {
            repo.setStatus(order.id, next)
            syncManager.syncNow()
        }
    }
}

data class HomeActions(
    val newOrder: () -> Unit,
    val menu: () -> Unit,
    val addExpense: () -> Unit,
    val expenses: () -> Unit,
    val closeDay: () -> Unit,
    val openOrder: (Long) -> Unit,
    val orders: () -> Unit,
    val customers: () -> Unit,
    val pendingPayments: () -> Unit,
    val reports: () -> Unit,
    val backup: () -> Unit,
    val products: () -> Unit,
    val settings: () -> Unit,
    val notifications: () -> Unit = {},
)

@Composable
fun HomeScreen(actions: HomeActions, vm: HomeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val unreadNotifs by vm.unreadNotifs.collectAsStateWithLifecycle()
    var pickRange by remember { mutableStateOf(false) }
    var chartMode by remember { mutableStateOf(DashboardChartMode.REV_VS_EXP) }

    BizScaffold(
        title = "Sapna's Kitchen",
        subtitle = state?.let { "${fmtDay(it.today)} · Business Dashboard" } ?: "Loading…",
        actions = {
            IconButton(onClick = actions.notifications) {
                BadgedBox(badge = { if (unreadNotifs > 0) Badge { Text("$unreadNotifs") } }) {
                    Icon(Icons.Filled.Notifications, "Notifications")
                }
            }
            IconButton(onClick = actions.settings) { Icon(Icons.Filled.Settings, "Settings") }
        },
    ) { pad ->
        val s = state ?: return@BizScaffold
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(horizontal = Biz.pad, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(Biz.gap),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(Biz.gap)) {
                    QuickAction("New order", Icons.Filled.Add, actions.newOrder, Modifier.weight(1f))
                    QuickAction("Menu", Icons.Filled.Inventory2, actions.menu, Modifier.weight(1f))
                    QuickAction("Expense", Icons.Filled.Payments, actions.addExpense, Modifier.weight(1f))
                    QuickAction("Reports", Icons.Filled.BarChart, actions.reports, Modifier.weight(1f))
                }
            }

            item {
                val sum = s.summary
                val totalOrders = (sum.ordersReceived - sum.cancelledOrders).coerceAtLeast(0)
                val periodCustomers = sum.newCustomers + sum.repeatCustomers
                Panel(
                    title = "Business overview",
                    trailing = {
                        Text(s.analyticsRangeLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                ) {
                    ChipRow {
                        HomeAnalyticsFilter.entries.forEach { f ->
                            Chip(f.label, s.analyticsFilter == f, {
                                if (f == HomeAnalyticsFilter.CUSTOM) pickRange = true
                                else vm.analyticsFilter.value = f
                            })
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    StatGrid(
                        listOf(
                            { m ->
                                Stat(
                                    "Total revenue",
                                    rupees(sum.productRevenuePaise),
                                    m,
                                    big = true,
                                    sub = "${sum.deliveredOrders} completed",
                                    onClick = actions.reports,
                                )
                            },
                            { m ->
                                Stat(
                                    "Total expenses",
                                    rupees(sum.totalExpensesPaise),
                                    m,
                                    big = true,
                                    sub = "${rupeesShort(sum.operatingExpensesPaise)} operating",
                                    onClick = actions.expenses,
                                )
                            },
                            { m ->
                                Stat(
                                    "Net profit",
                                    rupees(sum.netProfitPaise),
                                    m,
                                    big = true,
                                    valueColor = profitColor(sum.netProfitPaise),
                                    sub = pct(sum.netMarginPct) + " margin",
                                )
                            },
                            { m ->
                                Stat(
                                    "Total orders",
                                    "$totalOrders",
                                    m,
                                    sub = "${sum.unconfirmedOrders} pending · ${sum.cancelledOrders} cancelled",
                                    onClick = actions.orders,
                                )
                            },
                            { m ->
                                Stat(
                                    "Total customers",
                                    "$periodCustomers",
                                    m,
                                    sub = "${sum.newCustomers} new · ${s.totalCustomerCount} saved",
                                    onClick = actions.customers,
                                )
                            },
                            { m ->
                                Stat(
                                    "Avg order value",
                                    rupees(sum.averageOrderValuePaise),
                                    m,
                                    sub = if (s.outstandingPaise > 0) "Due ${rupeesShort(s.outstandingPaise)}" else "All paid",
                                    onClick = actions.pendingPayments,
                                )
                            },
                        ),
                    )
                    if (s.pendingRevenuePaise > 0 || s.outstandingPaise > 0) {
                        HDivider()
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (s.pendingRevenuePaise > 0) {
                                Text(
                                    "Pending/confirmed pipeline: ${rupees(s.pendingRevenuePaise)}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (s.outstandingPaise > 0) {
                                Text(
                                    "Due: ${rupees(s.outstandingPaise)} (${s.outstandingOrders})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = SkBrand.status.danger,
                                )
                            }
                        }
                    }
                }
            }

            item {
                Panel(
                    title = "Analytics & trends",
                    trailing = {
                        TextButton(onClick = actions.reports, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text("Full reports", fontSize = 12.sp)
                        }
                    },
                ) {
                    ChipRow {
                        DashboardChartMode.entries.forEach { m ->
                            Chip(m.label, chartMode == m, { chartMode = m })
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    when (chartMode) {
                        DashboardChartMode.REV_VS_EXP -> {
                            if (s.trend.all { it.revenuePaise == 0L && it.expensesPaise == 0L }) {
                                EmptyNote("No revenue or expenses in this period.")
                            } else {
                                Bars(
                                    values = s.trend.map { it.revenuePaise },
                                    labels = s.trend.map { it.label },
                                    secondary = s.trend.map { it.expensesPaise },
                                    primaryLabel = "Revenue",
                                    secondaryLabel = "Expenses",
                                    height = 110.dp,
                                )
                            }
                        }
                        DashboardChartMode.PROFIT -> {
                            if (s.trend.all { it.netProfitPaise == 0L }) EmptyNote("No profit data in this period.")
                            else Bars(s.trend.map { it.netProfitPaise }, s.trend.map { it.label }, height = 110.dp)
                        }
                        DashboardChartMode.REVENUE -> {
                            if (s.trend.all { it.revenuePaise == 0L }) EmptyNote("No revenue in this period.")
                            else Bars(s.trend.map { it.revenuePaise }, s.trend.map { it.label }, height = 110.dp)
                        }
                        DashboardChartMode.EXPENSES -> {
                            if (s.trend.all { it.expensesPaise == 0L }) EmptyNote("No expenses in this period.")
                            else Bars(s.trend.map { it.expensesPaise }, s.trend.map { it.label }, height = 110.dp)
                        }
                        DashboardChartMode.TOP_ITEMS -> {
                            if (s.topProducts.isEmpty()) EmptyNote("No item sales in this period.")
                            else {
                                val max = s.topProducts.maxOf { it.revenuePaise }.coerceAtLeast(1)
                                s.topProducts.forEach { p ->
                                    RankRow(p.name, rupees(p.revenuePaise), p.revenuePaise.toFloat() / max, sub = "${p.quantity} sold")
                                }
                            }
                        }
                    }
                }
            }

            item {
                SectionLabel("Live orders (${s.active.size})", trailing = {
                    TextButton(onClick = actions.orders, contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text("All orders", fontSize = 12.sp)
                    }
                })
            }
            if (s.active.isEmpty()) {
                item { Panel { EmptyNote("No live orders right now. Tap New order to add one.") } }
            }
            items(s.active.size, key = { s.active[it].id }) { i ->
                val o = s.active[i]
                OrderRow(
                    o,
                    onClick = { actions.openOrder(o.id) },
                    trailingAction = nextLabel(o.status)?.let { label -> label to { vm.advance(o) } },
                )
            }

            item {
                Panel(
                    title = "Upcoming Advance Orders",
                    trailing = {
                        Pill("${s.upcomingOrders.size}", if (s.upcomingOrders.isNotEmpty()) Tone.Info else Tone.Neutral)
                    },
                ) {
                    ChipRow {
                        UpcomingFilter.entries.forEach { uf ->
                            Chip(uf.label, s.upcomingFilter == uf, { vm.upcomingFilter.value = uf })
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    if (s.upcomingOrders.isEmpty()) {
                        EmptyNote("No scheduled deliveries in this filter.")
                    } else {
                        s.upcomingOrders.forEachIndexed { idx, o ->
                            if (idx > 0) HDivider()
                            UpcomingOrderRow(o, onClick = { actions.openOrder(o.id) })
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }

    if (pickRange) {
        DateRangePickDialog(
            onDismiss = { pickRange = false },
            onPick = { a, b ->
                vm.customRange.value = a to b
                vm.analyticsFilter.value = HomeAnalyticsFilter.CUSTOM
            },
        )
    }
}

private fun nextLabel(s: BizStatus): String? = when (s) {
    BizStatus.RECEIVED -> "Accept"
    BizStatus.CONFIRMED -> "Preparing"
    BizStatus.PREPARING -> "Ready"
    BizStatus.READY -> "Complete"
    else -> null
}

@Composable
private fun UpcomingOrderRow(o: OrderView, onClick: () -> Unit) {
    val delAt = o.requestedDeliveryAt ?: return
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(o.customerName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    Text(o.phone, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val upLoc = listOf(o.area, o.address).filter { it.isNotBlank() }.joinToString(", ")
                if (upLoc.isNotBlank()) {
                    val ctx = LocalContext.current
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("📍 $upLoc", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = { ExternalApps.copyAddress(ctx, upLoc) }, modifier = Modifier.width(32.dp).height(32.dp)) {
                            Icon(Icons.Filled.ContentCopy, "Copy address", modifier = Modifier.width(16.dp).height(16.dp))
                        }
                    }
                }
                Text(
                    o.items.joinToString(", ") {
                        val qtyUnit = if (it.quantity > 1) "${it.quantity} × ${it.unit}" else it.unit
                        "${it.name} ($qtyUnit)"
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                Pill("${fmtDayDate(delAt.toLocalDate())} · ${fmtTime(delAt)}", Tone.Info)
                TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                    Text("View", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun OrderRow(
    o: OrderView,
    onClick: () -> Unit,
    showDate: Boolean = true,
    trailingAction: Pair<String, () -> Unit>? = null,
) {
    Panel(onClick = onClick, contentPadding = 10.dp) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(
                        o.customerName.ifBlank { o.orderNumber },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    Pill(
                        if (o.status == BizStatus.DELIVERED) "Completed" else o.status.label,
                        when (o.status) {
                            BizStatus.DELIVERED -> Tone.Success
                            BizStatus.CANCELLED -> Tone.Danger
                            BizStatus.RECEIVED -> Tone.Warning
                            else -> Tone.Info
                        },
                    )
                }
                val ctx = LocalContext.current
                val addrOnly = listOf(o.area, o.address).filter { it.isNotBlank() }.joinToString(", ")
                val custDetails = listOfNotNull(
                    o.phone.takeIf { it.isNotBlank() },
                    addrOnly.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (custDetails.isNotBlank()) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(
                            custDetails,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (addrOnly.isNotBlank()) {
                            IconButton(onClick = { ExternalApps.copyAddress(ctx, addrOnly) }, modifier = Modifier.width(32.dp).height(32.dp)) {
                                Icon(Icons.Filled.ContentCopy, "Copy address", modifier = Modifier.width(16.dp).height(16.dp))
                            }
                        }
                    }
                }
                Text(
                    listOfNotNull(
                        o.orderNumber,
                        if (showDate) fmtDate(o.orderAt) else null,
                        o.itemSummary.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    fontSize = 12.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (o.notes.isNotBlank()) {
                    Text("📝 ${o.notes}", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                val ctx = LocalContext.current
                Text(rupees(o.totalPaise), style = Biz.num, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                if (o.balancePaise > 0 && o.status != BizStatus.CANCELLED) {
                    Text("Due ${rupeesShort(o.balancePaise)}", fontSize = 10.sp, color = SkBrand.status.danger)
                }
                if (o.status == BizStatus.READY) {
                    TextButton(
                        onClick = { ExternalApps.openPorterWithDetails(ctx, o.customerName, o.phone, o.area, o.address) },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    ) {
                        Text("🚚 Porter", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                trailingAction?.let { (label, act) ->
                    TextButton(onClick = act, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
