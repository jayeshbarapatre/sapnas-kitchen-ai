package com.sapnaskitchen.aiagent.features.business

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.BusinessSnapshot
import com.sapnaskitchen.aiagent.data.business.OrderView
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import com.sapnaskitchen.aiagent.domain.business.DateRange
import com.sapnaskitchen.aiagent.domain.business.FinanceEngine
import com.sapnaskitchen.aiagent.domain.business.FinanceSummary
import com.sapnaskitchen.aiagent.domain.business.TargetProgress
import com.sapnaskitchen.aiagent.domain.business.TrendPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject

enum class HomeAnalyticsFilter(val label: String) {
    TODAY("Today"),
    TOMORROW("Tomorrow"),
    WEEK("This week"),
    ONE_MONTH("1 month"),
    MONTH("This month"),
    YEAR("This year"),
    CUSTOM("Custom"),
    ALL("All time"),
}

data class HomeState(
    val today: LocalDate,
    val analyticsFilter: HomeAnalyticsFilter,
    val analyticsRangeLabel: String,
    val analyticsSummary: FinanceSummary,
    val allTimeOrders: Int,
    val allTimeRevenuePaise: Long,
    val todaySummary: FinanceSummary,
    val month: FinanceSummary,
    val lastMonth: FinanceSummary?,
    val target: TargetProgress,
    val trend: List<TrendPoint>,
    val active: List<OrderView>,
    val outstandingPaise: Long,
    val outstandingOrders: Int,
    val refundsDue: Int,
    val itemsWithoutCost: Int,
    val daysSinceBackup: Long?,
    val todayClosed: Boolean,
)

@HiltViewModel
class HomeViewModel @Inject constructor(private val repo: BusinessRepository) : ViewModel() {
    val analyticsFilter = MutableStateFlow(HomeAnalyticsFilter.TODAY)
    val customRange = MutableStateFlow<Pair<LocalDate, LocalDate>?>(null)

    val state = combine(repo.live, repo.backupLog, repo.closings, analyticsFilter, customRange) { snap, log, closings, filter, custom ->
        snap?.let {
            build(
                it,
                log.firstOrNull { e -> e.kind == "BACKUP" }?.at,
                closings.map { c -> c.dayStart }.toSet(),
                filter,
                custom,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun build(
        s: BusinessSnapshot,
        lastBackup: Long?,
        closedDays: Set<Long>,
        filter: HomeAnalyticsFilter,
        custom: Pair<LocalDate, LocalDate>?,
    ): HomeState {
        val zone = Biz.zone
        val today = LocalDate.now(zone)
        val e = s.engine
        val month = DateRange.month(today, zone)
        val hasHistory = s.orders.any { it.orderAt < month.start }
        val prev = DateRange.month(today.minusMonths(1), zone)

        val minOrderDate = s.orders.minOfOrNull { Instant.ofEpochMilli(it.orderAt).atZone(zone).toLocalDate() }
        val maxOrderDate = s.orders.maxOfOrNull { Instant.ofEpochMilli(it.orderAt).atZone(zone).toLocalDate() }
        val minExpenseDate = s.expenses.minOfOrNull { Instant.ofEpochMilli(it.spentAt).atZone(zone).toLocalDate() }
        val allStart = listOfNotNull(minOrderDate, minExpenseDate, today.minusYears(1)).min()
        val allEnd = listOfNotNull(maxOrderDate, today.plusDays(1)).max()
        val allTimeRange = DateRange.days(allStart, allEnd, zone)
        val allTimeSummary = e.summary(allTimeRange)

        val (from, to) = when (filter) {
            HomeAnalyticsFilter.TODAY -> today to today
            HomeAnalyticsFilter.TOMORROW -> today.plusDays(1) to today.plusDays(1)
            HomeAnalyticsFilter.WEEK -> today.with(java.time.DayOfWeek.MONDAY) to today
            HomeAnalyticsFilter.ONE_MONTH -> today.minusDays(29) to today
            HomeAnalyticsFilter.MONTH -> today.withDayOfMonth(1) to today
            HomeAnalyticsFilter.YEAR -> today.withDayOfYear(1) to today
            HomeAnalyticsFilter.CUSTOM -> custom ?: (today.minusDays(29) to today)
            HomeAnalyticsFilter.ALL -> allStart to allEnd
        }
        val analyticsSummary = if (filter == HomeAnalyticsFilter.ALL) allTimeSummary else e.summary(DateRange.days(from, to, zone))
        val rangeLabel = when (filter) {
            HomeAnalyticsFilter.ALL -> "All dates"
            HomeAnalyticsFilter.TODAY, HomeAnalyticsFilter.TOMORROW -> fmtDayDate(from)
            else -> "${fmtDayDate(from)} – ${fmtDayDate(to)}"
        }

        return HomeState(
            today = today,
            analyticsFilter = filter,
            analyticsRangeLabel = rangeLabel,
            analyticsSummary = analyticsSummary,
            allTimeOrders = allTimeSummary.ordersReceived - allTimeSummary.cancelledOrders,
            allTimeRevenuePaise = allTimeSummary.productRevenuePaise,
            todaySummary = e.summary(DateRange.day(today, zone)),
            month = e.summary(month),
            lastMonth = if (hasHistory) e.summary(DateRange(prev.start, minOf(prev.end, prev.start + (System.currentTimeMillis() - month.start)))) else null,
            target = e.target(today.withDayOfMonth(1), today),
            trend = e.trend(DateRange.days(today.minusDays(13), today, zone), FinanceEngine.Bucket.DAY),
            active = s.orders.filter { it.status != BizStatus.DELIVERED && it.status != BizStatus.CANCELLED }.sortedBy { it.orderAt },
            outstandingPaise = e.outstandingPaise(),
            outstandingOrders = e.outstandingOrders().size,
            refundsDue = e.refundsDue().size,
            itemsWithoutCost = s.itemsWithoutCost,
            daysSinceBackup = lastBackup?.let { (System.currentTimeMillis() - it) / 86_400_000L },
            todayClosed = today.startMillis() in closedDays,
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
        viewModelScope.launch { repo.setStatus(order.id, next) }
    }
}

data class HomeActions(
    val newOrder: () -> Unit,
    val importWhatsApp: () -> Unit,
    val addExpense: () -> Unit,
    val closeDay: () -> Unit,
    val openOrder: (Long) -> Unit,
    val orders: () -> Unit,
    val pendingPayments: () -> Unit,
    val reports: () -> Unit,
    val backup: () -> Unit,
    val products: () -> Unit,
    val settings: () -> Unit,
)

@Composable
fun HomeScreen(actions: HomeActions, vm: HomeViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var pickRange by remember { mutableStateOf(false) }
    BizScaffold(
        title = "Sapna's Kitchen",
        subtitle = state?.let { fmtDay(it.today) + " · Maninagar" } ?: "Loading…",
        actions = { IconButton(onClick = actions.settings) { Icon(Icons.Filled.Settings, "Business settings") } },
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
                    QuickAction("WhatsApp", Icons.Filled.ContentPaste, actions.importWhatsApp, Modifier.weight(1f))
                    QuickAction("Expense", Icons.Filled.Payments, actions.addExpense, Modifier.weight(1f))
                    QuickAction(if (s.todayClosed) "Closed ✓" else "Close day", Icons.Filled.EventAvailable, actions.closeDay, Modifier.weight(1f))
                }
            }
            item {
                AnalyticsDashboardPanel(
                    s = s,
                    onSelectFilter = { f ->
                        if (f == HomeAnalyticsFilter.CUSTOM) pickRange = true
                        else vm.analyticsFilter.value = f
                    },
                    onOpenOrders = actions.orders,
                    onOpenExpenses = actions.addExpense,
                    onOpenReports = actions.reports,
                )
            }
            item { TodayPanel(s, actions) }
            item { MonthPanel(s, actions) }
            item { TargetPanel(s.target) }
            item {
                Panel(title = "Last 14 days · revenue & gross profit", trailing = {
                    TextButton(onClick = actions.reports, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Reports", fontSize = 12.sp) }
                }) {
                    if (s.trend.all { it.orders == 0 }) EmptyNote("No sales in the last 14 days yet.")
                    else Bars(s.trend.map { it.revenuePaise }, s.trend.map { it.label }, secondary = s.trend.map { it.grossProfitPaise },
                        primaryLabel = "Revenue", secondaryLabel = "Gross profit", height = 110.dp)
                }
            }
            alerts(s, actions)
            item {
                SectionLabel("Active orders (${s.active.size})", trailing = {
                    TextButton(onClick = actions.orders, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("All orders", fontSize = 12.sp) }
                })
            }
            if (s.active.isEmpty()) item { Panel { EmptyNote("No active orders. Tap New order or paste a WhatsApp message.") } }
            items(s.active.size, key = { s.active[it].id }) { i ->
                val o = s.active[i]
                OrderRow(o, onClick = { actions.openOrder(o.id) }, trailingAction = nextLabel(o.status)?.let { label -> label to { vm.advance(o) } })
            }
            item { Spacer(Modifier.height(80.dp)) }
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

@Composable
private fun AnalyticsDashboardPanel(
    s: HomeState,
    onSelectFilter: (HomeAnalyticsFilter) -> Unit,
    onOpenOrders: () -> Unit,
    onOpenExpenses: () -> Unit,
    onOpenReports: () -> Unit,
) {
    val a = s.analyticsSummary
    val activeCount = (a.ordersReceived - a.cancelledOrders).coerceAtLeast(0)
    Panel(
        title = "Analytics dashboard",
        trailing = {
            TextButton(onClick = onOpenReports, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text("Full reports", fontSize = 12.sp)
            }
        },
    ) {
        Text(s.analyticsRangeLabel, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChipRow {
            HomeAnalyticsFilter.entries.forEach { f ->
                Chip(f.label, s.analyticsFilter == f, { onSelectFilter(f) })
            }
        }
        Spacer(Modifier.height(4.dp))
        StatGrid(
            listOf(
                { m ->
                    Stat(
                        "Total orders",
                        "$activeCount",
                        m,
                        big = true,
                        sub = "${a.saleOrders} confirmed · ${a.deliveredOrders} delivered",
                        onClick = onOpenOrders,
                    )
                },
                { m ->
                    Stat(
                        "Revenue",
                        rupees(a.productRevenuePaise),
                        m,
                        big = true,
                        sub = if (a.deliveryCollectedPaise > 0) "+ ${rupees(a.deliveryCollectedPaise)} delivery"
                        else "AOV ${rupees(a.averageOrderValuePaise)}",
                    )
                },
                { m ->
                    Stat(
                        "Expenses",
                        rupees(a.totalExpensesPaise),
                        m,
                        sub = "${rupeesShort(a.operatingExpensesPaise)} operating",
                        onClick = onOpenExpenses,
                    )
                },
                { m ->
                    Stat(
                        "Gross profit",
                        rupees(a.grossProfitPaise),
                        m,
                        valueColor = profitColor(a.grossProfitPaise),
                        sub = pct(a.grossMarginPct) + " margin",
                    )
                },
                { m ->
                    Stat(
                        "Net profit",
                        rupees(a.netProfitPaise),
                        m,
                        valueColor = profitColor(a.netProfitPaise),
                        sub = "after ${rupeesShort(a.operatingExpensesPaise)} exp.",
                    )
                },
                { m ->
                    Stat(
                        "All-time orders",
                        "${s.allTimeOrders}",
                        m,
                        sub = "Rev ${rupeesShort(s.allTimeRevenuePaise)}",
                        onClick = { onSelectFilter(HomeAnalyticsFilter.ALL) },
                    )
                },
            ),
        )
    }
}

private fun nextLabel(s: BizStatus): String? = when (s) {
    BizStatus.RECEIVED -> "Confirm"
    BizStatus.CONFIRMED -> "Preparing"
    BizStatus.PREPARING -> "Ready"
    BizStatus.READY -> "Delivered"
    else -> null
}

@Composable
private fun TodayPanel(s: HomeState, a: HomeActions) {
    val t = s.todaySummary
    Panel(title = "Today", trailing = {
        if (t.unconfirmedOrders > 0) Pill("${t.unconfirmedOrders} unconfirmed", Tone.Info)
    }) {
        StatGrid(
            listOf(
                { m -> Stat("Orders", "${t.ordersReceived - t.cancelledOrders}", m, sub = if (t.cancelledOrders > 0) "${t.cancelledOrders} cancelled" else "${t.deliveredOrders} delivered", onClick = a.orders) },
                { m -> Stat("Revenue", rupees(t.productRevenuePaise), m, sub = if (t.deliveryCollectedPaise > 0) "+ ${rupees(t.deliveryCollectedPaise)} delivery" else "products") },
                { m -> Stat("Collected", rupees(t.paymentsCollectedPaise), m, sub = "payments today") },
                { m -> Stat("Gross profit", rupees(t.grossProfitPaise), m, valueColor = profitColor(t.grossProfitPaise), sub = pct(t.grossMarginPct) + " margin") },
                { m -> Stat("Net profit", rupees(t.netProfitPaise), m, valueColor = profitColor(t.netProfitPaise), sub = "after ${rupeesShort(t.operatingExpensesPaise)} exp.") },
                { m -> Stat("Pending pay", rupees(s.outstandingPaise), m, valueColor = if (s.outstandingPaise > 0) SkBrand.status.danger else androidx.compose.ui.graphics.Color.Unspecified,
                    sub = "${s.outstandingOrders} order${if (s.outstandingOrders == 1) "" else "s"} · all dates", onClick = a.pendingPayments) },
            ),
        )
    }
}

@Composable
private fun MonthPanel(s: HomeState, a: HomeActions) {
    val m = s.month
    val lm = s.lastMonth
    fun delta(now: Long, before: Long?): String? = before?.let {
        val d = now - it
        (if (d >= 0) "▲ " else "▼ ") + rupeesShort(kotlin.math.abs(d)) + " vs last month"
    }
    Panel(title = s.today.month.name.lowercase().replaceFirstChar { it.uppercase() } + " " + s.today.year, onClick = a.reports) {
        StatGrid(
            listOf(
                { x -> Stat("Orders", m.saleOrders.toString(), x, sub = lm?.let { "last month ${it.saleOrders} (same days)" } ?: "${m.cancelledOrders} cancelled") },
                { x -> Stat("Revenue", rupees(m.productRevenuePaise), x, sub = delta(m.productRevenuePaise, lm?.productRevenuePaise) ?: "AOV ${rupees(m.averageOrderValuePaise)}") },
                { x -> Stat("Expenses", rupees(m.totalExpensesPaise), x, sub = "${rupeesShort(m.operatingExpensesPaise)} operating") },
                { x -> Stat("Gross profit", rupees(m.grossProfitPaise), x, valueColor = profitColor(m.grossProfitPaise), sub = pct(m.grossMarginPct)) },
                { x -> Stat("Net profit", rupees(m.netProfitPaise), x, valueColor = profitColor(m.netProfitPaise),
                    sub = delta(m.netProfitPaise, lm?.netProfitPaise) ?: pct(m.netMarginPct)) },
                { x -> Stat("Customers", "${m.newCustomers} new", x, sub = "${m.repeatCustomers} repeat") },
            ),
        )
    }
}

@Composable
fun TargetPanel(t: TargetProgress) {
    Panel(title = "Monthly target", trailing = { Text("${t.achieved} / ${t.target}", style = Biz.num, fontWeight = FontWeight.Bold, fontSize = 14.sp) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Progress(t.achieved / t.target.coerceAtLeast(1).toFloat(), Modifier.weight(1f),
                color = if (t.percent >= 100) SkBrand.status.success else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(pct(t.percent), style = Biz.num, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        StatGrid(
            listOf(
                { m -> Stat("Remaining", t.remaining.toString(), m, sub = "${t.daysRemaining} days left") },
                { m -> Stat("Need / day", if (t.remaining == 0) "Done" else String.format("%.1f", t.requiredPerDay), m, sub = "incl. today") },
                { m -> Stat("Avg / day", String.format("%.1f", t.averagePerDay), m, sub = "${t.daysElapsed} days so far") },
                { m -> Stat("Projected", t.projectedTotal.toString(), m, sub = "at current pace") },
                { m -> Stat("Last month", t.previousMonthAchieved?.toString() ?: "—", m, sub = if (t.previousMonthAchieved == null) "no history" else "orders") },
                { m -> Stat("Days", "${t.daysElapsed}/${t.daysInMonth}", m, sub = "calendar days") },
            ),
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.alerts(s: HomeState, a: HomeActions) {
    val list = buildList<Pair<String, Pair<String, () -> Unit>>> {
        if (s.daysSinceBackup == null) add("No backup yet. Uninstalling the app or resetting the phone deletes all data." to ("Back up" to a.backup))
        else if (s.daysSinceBackup >= 7) add("Last backup was ${s.daysSinceBackup} days ago." to ("Back up" to a.backup))
        if (s.refundsDue > 0) add("${s.refundsDue} cancelled order(s) still hold customer money (refund due)." to ("View" to a.pendingPayments))
        if (s.itemsWithoutCost > 0) add("${s.itemsWithoutCost} older order item(s) have no cost recorded, so their profit is overstated." to ("Fix" to a.products))
    }
    if (list.isNotEmpty()) item {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            list.forEach { (msg, act) ->
                Notice(msg, Tone.Warning, action = {
                    TextButton(onClick = act.second, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(act.first, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                })
            }
        }
    }
}

/** Dense order row reused by the home and order lists. */
@Composable
fun OrderRow(o: OrderView, onClick: () -> Unit, trailingAction: Pair<String, () -> Unit>? = null, showDate: Boolean = true) {
    Panel(onClick = onClick, contentPadding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(o.customerName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    Pill(o.status.label, o.status.tone())
                }
                Text(o.itemSummary.ifBlank { "No items" }, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    listOfNotNull(o.orderNumber.takeLast(10), if (showDate) fmtWhen(o.orderAt) else fmtTime(o.orderAt), o.area.ifBlank { null })
                        .joinToString(" · "),
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(rupees(o.totalPaise), style = Biz.num, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Pill(if (o.balancePaise > 0 && o.paymentStatus.name == "PARTIALLY_PAID") "Due ${rupees(o.balancePaise)}" else o.paymentStatus.label,
                    o.paymentStatus.tone())
                if (trailingAction != null) {
                    TextButton(onClick = trailingAction.second, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ReceiptLong, null, Modifier.padding(end = 2.dp).width(14.dp))
                        Text("→ ${trailingAction.first}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
