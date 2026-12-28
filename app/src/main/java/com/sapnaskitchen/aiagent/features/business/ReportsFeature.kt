package com.sapnaskitchen.aiagent.features.business

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.CsvExporter
import com.sapnaskitchen.aiagent.domain.business.BizPaymentMethod
import com.sapnaskitchen.aiagent.domain.business.CustomerMix
import com.sapnaskitchen.aiagent.domain.business.DateRange
import com.sapnaskitchen.aiagent.domain.business.DayTypeSplit
import com.sapnaskitchen.aiagent.domain.business.FinanceEngine
import com.sapnaskitchen.aiagent.domain.business.FinanceSummary
import com.sapnaskitchen.aiagent.domain.business.ProductPerformance
import com.sapnaskitchen.aiagent.domain.business.TargetProgress
import com.sapnaskitchen.aiagent.domain.business.TrendPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

enum class ReportPeriod(val label: String) {
    TODAY("Today"), YESTERDAY("Yesterday"), WEEK("This week"), LAST_WEEK("Last week"), LAST7("Last 7 days"),
    MONTH("This month"), LAST30("1 month"), LAST_MONTH("Last month"), YEAR("This year"), CUSTOM("Custom"), ALL("All time")
}

data class TopCustomerRow(val name: String, val phone: String, val orders: Int, val spentPaise: Long)

data class ReportState(
    val from: LocalDate,
    val to: LocalDate,
    val bucket: FinanceEngine.Bucket,
    val summary: FinanceSummary,
    val trend: List<TrendPoint>,
    val products: List<ProductPerformance>,
    val topCustomers: List<TopCustomerRow>,
    val mix: CustomerMix,
    val days: DayTypeSplit,
    val cancellationPct: Double,
    val targets: List<Pair<LocalDate, TargetProgress>>,
    val engine: FinanceEngine,
    val range: DateRange,
)

@HiltViewModel
class ReportsViewModel @Inject constructor(repo: BusinessRepository) : ViewModel() {
    val period = MutableStateFlow(ReportPeriod.MONTH)
    val custom = MutableStateFlow<Pair<LocalDate, LocalDate>?>(null)
    val bucketOverride = MutableStateFlow<FinanceEngine.Bucket?>(null)
    private val msg = Channel<String>(Channel.BUFFERED)
    val messages = msg.receiveAsFlow()

    val state = combine(repo.live, period, custom, bucketOverride) { snap, p, c, b ->
        snap ?: return@combine null
        val zone = Biz.zone
        val today = LocalDate.now(zone)
        val minOrderDate = snap.orders.minOfOrNull { java.time.Instant.ofEpochMilli(it.orderAt).atZone(zone).toLocalDate() }
        val maxOrderDate = snap.orders.maxOfOrNull { java.time.Instant.ofEpochMilli(it.orderAt).atZone(zone).toLocalDate() }
        val minExpenseDate = snap.expenses.minOfOrNull { java.time.Instant.ofEpochMilli(it.spentAt).atZone(zone).toLocalDate() }
        val allStart = listOfNotNull(minOrderDate, minExpenseDate, today.minusYears(1)).min()
        val allEnd = listOfNotNull(maxOrderDate, today.plusDays(1)).max()
        val thisMonday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val (from, to) = when (p) {
            ReportPeriod.TODAY -> today to today
            ReportPeriod.YESTERDAY -> today.minusDays(1) to today.minusDays(1)
            ReportPeriod.WEEK -> thisMonday to today
            ReportPeriod.LAST_WEEK -> thisMonday.minusWeeks(1) to thisMonday.minusDays(1)
            ReportPeriod.LAST7 -> today.minusDays(6) to today
            ReportPeriod.MONTH -> today.withDayOfMonth(1) to today
            ReportPeriod.LAST_MONTH -> today.minusMonths(1).withDayOfMonth(1) to today.withDayOfMonth(1).minusDays(1)
            ReportPeriod.LAST30 -> today.minusDays(29) to today
            ReportPeriod.YEAR -> today.withDayOfYear(1) to today
            ReportPeriod.CUSTOM -> c ?: (today.withDayOfMonth(1) to today)
            ReportPeriod.ALL -> allStart to allEnd
        }
        val range = DateRange.days(from, to, zone)
        val days = java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1
        val bucket = b ?: when { days <= 31 -> FinanceEngine.Bucket.DAY; days <= 120 -> FinanceEngine.Bucket.WEEK; else -> FinanceEngine.Bucket.MONTH }
        val e = snap.engine
        val months = generateSequence(from.withDayOfMonth(1)) { it.plusMonths(1) }.takeWhile { !it.isAfter(to) }.toList()
        val topCustomers = snap.orders.filter { it.orderAt in range && it.status.isCommitted }
            .groupBy { it.phone.ifBlank { "id:${it.customerId}" } }
            .map { (_, os) ->
                TopCustomerRow(
                    name = os.first().customerName,
                    phone = os.first().phone,
                    orders = os.size,
                    spentPaise = os.sumOf { it.productRevenuePaise },
                )
            }
            .sortedByDescending { it.spentPaise }
            .take(10)
        ReportState(
            from, to, bucket, e.summary(range), e.trend(range, bucket), e.products(range), topCustomers,
            e.customerMix(range), e.dayTypes(range),
            e.cancellationRatePct(range), months.map { it to e.target(it, today) }, e, range,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun export(context: Context, uri: Uri) = viewModelScope.launch {
        val s = state.value ?: return@launch
        runCatching {
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri, "wt")!!.use {
                    it.write(CsvExporter.BOM)
                    it.write(CsvExporter(Biz.zone).financialReport(s.engine, s.range).toByteArray())
                }
            }
        }.onSuccess { msg.send("Financial report exported") }.onFailure { msg.send("Export failed: ${it.message}") }
    }
}

@Composable
fun BizReportsScreen(onBack: (() -> Unit)? = null, vm: ReportsViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var pickRange by remember { mutableStateOf(false) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let { vm.export(ctx, it) } }
    BizScaffold(
        title = "Reports",
        subtitle = st?.let { "${fmtDayDate(it.from)} – ${fmtDayDate(it.to)}" },
        onBack = onBack,
        messages = vm.messages,
        actions = {
            IconButton(onClick = { st?.let { saver.launch("sapnas-kitchen-report-${it.from}-to-${it.to}.csv") } }) {
                Icon(Icons.Filled.FileDownload, "Export financial report as CSV")
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            ChipRow(Modifier.padding(horizontal = Biz.pad)) {
                ReportPeriod.entries.forEach { p -> Chip(p.label, period == p, { if (p == ReportPeriod.CUSTOM) pickRange = true else vm.period.value = p }) }
            }
            val s = st ?: return@Column
            LazyColumn(contentPadding = PaddingValues(Biz.pad, 6.dp, Biz.pad, 32.dp), verticalArrangement = Arrangement.spacedBy(Biz.gap)) {
                item { ProfitStatement(s.summary) }
                item { CollectionPanel(s.summary) }
                item {
                    Panel(title = "Sales trend") {
                        Segmented(FinanceEngine.Bucket.entries, s.bucket, { b: FinanceEngine.Bucket ->
                            when (b) { FinanceEngine.Bucket.DAY -> "Daily"; FinanceEngine.Bucket.WEEK -> "Weekly"; FinanceEngine.Bucket.MONTH -> "Monthly" }
                        }, { vm.bucketOverride.value = it })
                        Spacer(Modifier.height(6.dp))
                        if (s.trend.all { it.orders == 0 && it.expensesPaise == 0L }) EmptyNote("No sales or expenses in this period.")
                        else {
                            Bars(s.trend.map { it.revenuePaise }, s.trend.map { it.label }, secondary = s.trend.map { it.expensesPaise },
                                primaryLabel = "Revenue", secondaryLabel = "Expenses")
                            Spacer(Modifier.height(8.dp))
                            Text("Net profit", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Bars(s.trend.map { it.netProfitPaise }, s.trend.map { it.label }, height = 80.dp)
                            Spacer(Modifier.height(6.dp))
                            val rows = s.trend.filter { it.orders > 0 || it.expensesPaise > 0 || it.netProfitPaise != 0L }.takeLast(31)
                            DataTable(
                                listOf("Period", "Orders", "Revenue", "Expenses", "Net"),
                                rows.map { listOf(it.label, it.orders.toString(), rupees(it.revenuePaise), rupees(it.expensesPaise), rupees(it.netProfitPaise)) } +
                                    listOf(listOf("Total", s.summary.saleOrders.toString(), rupees(s.summary.productRevenuePaise),
                                        rupees(s.summary.totalExpensesPaise), rupees(s.summary.netProfitPaise))),
                                weights = listOf(1f, 0.7f, 1.15f, 1.1f, 1.1f), emphasizeLast = true,
                            )
                        }
                    }
                }
                item { ProductsPanel(s.products) }
                item { TopCustomersPanel(s.topCustomers) }
                item { CustomersPanel(s.mix, s.summary) }
                item { PatternsPanel(s.days, s.cancellationPct, s.summary) }
                item { TargetsPanel(s.targets) }
                item { Definitions(s.summary) }
            }
        }
    }
    if (pickRange) DateRangePickDialog({ pickRange = false }, { a, b -> vm.custom.value = a to b; vm.period.value = ReportPeriod.CUSTOM })
}

@Composable
private fun ProfitStatement(s: FinanceSummary) {
    Panel(title = "Analytics & Profit & loss") {
        StatGrid(
            listOf(
                { m -> Stat("Total orders", "${s.ordersReceived - s.cancelledOrders}", m, big = true, sub = "${s.saleOrders} sales · ${s.deliveredOrders} delivered") },
                { m -> Stat("Product revenue", rupees(s.productRevenuePaise), m, big = true, sub = "AOV ${rupees(s.averageOrderValuePaise)}") },
                { m -> Stat("Gross profit", rupees(s.grossProfitPaise), m, big = true, valueColor = profitColor(s.grossProfitPaise), sub = pct(s.grossMarginPct) + " margin") },
                { m -> Stat("Net profit", rupees(s.netProfitPaise), m, big = true, valueColor = profitColor(s.netProfitPaise), sub = pct(s.netMarginPct) + " margin") },
            ),
        )
        HDivider()
        KV("Gross sales (items)", rupees(s.grossSalesPaise))
        KV("Discounts", "−" + rupees(s.discountsPaise))
        KV("Product revenue", rupees(s.productRevenuePaise), strong = true)
        KV("Product cost", "−" + rupees(s.productCostPaise),
            hint = if (s.profitMode.name == "ESTIMATED_COSTS") "Saved cost snapshots of sold items" else "Ingredient purchases in period (est. ${rupees(s.estimatedProductCostPaise)})")
        KV("Gross profit", rupees(s.grossProfitPaise), strong = true, valueColor = profitColor(s.grossProfitPaise))
        KV("Operating expenses", "−" + rupees(s.operatingExpensesPaise), hint = "Electricity, delivery subsidy, marketing, misc.")
        KV("Net profit", rupees(s.netProfitPaise), strong = true, valueColor = profitColor(s.netProfitPaise))
        HDivider()
        KV("Delivery charges collected", rupees(s.deliveryCollectedPaise), hint = "Kept separate from product revenue")
        KV("Ingredient purchases (cash out)", rupees(s.ingredientPurchasesPaise), hint = if (s.profitMode.name == "ESTIMATED_COSTS") "Already inside product cost — not subtracted again" else null)
        KV("Total expenses", rupees(s.totalExpensesPaise))
        KV("Orders counted", "${s.saleOrders}", hint = "${s.ordersReceived} received · ${s.cancelledOrders} cancelled · ${s.unconfirmedOrders} unconfirmed")
        KV("Average order value", rupees(s.averageOrderValuePaise))
        KV("Avg gross profit / order", rupees(s.averageGrossProfitPerOrderPaise))
        if (s.itemsWithoutCost > 0) Notice("${s.itemsWithoutCost} sold item(s) have no cost recorded; gross profit is overstated for them.", Tone.Warning)
    }
}

@Composable
private fun CollectionPanel(s: FinanceSummary) {
    Panel(title = "Payment collection") {
        StatGrid(
            listOf(
                { m -> Stat("Collected", rupees(s.paymentsCollectedPaise), m) },
                { m -> Stat("Refunded", rupees(s.refundsPaise), m) },
                { m -> Stat("Outstanding", rupees(s.pendingPaymentsPaise), m, valueColor = if (s.pendingPaymentsPaise > 0) SkBrand.status.danger
                    else androidx.compose.ui.graphics.Color.Unspecified, sub = "${s.pendingPaymentOrders} orders in period") },
            ),
        )
        val total = s.collectedByMethod.values.filter { it > 0 }.sum().coerceAtLeast(1)
        (BizPaymentMethod.entries.map { it as BizPaymentMethod? } + null).forEach { m ->
            val v = s.collectedByMethod[m] ?: 0
            if (v != 0L) RankRow(m?.label ?: "Not recorded", rupees(v), v.toFloat() / total)
        }
    }
}

@Composable
private fun ProductsPanel(list: List<ProductPerformance>) {
    Panel(title = "Product-wise revenue & profit") {
        if (list.isEmpty()) { EmptyNote("No product sales in this period."); return@Panel }
        val max = list.maxOf { it.revenuePaise }.coerceAtLeast(1)
        list.forEach { p -> RankRow(p.name, rupees(p.revenuePaise), p.revenuePaise.toFloat() / max, sub = "${p.quantity} sold") }
        Spacer(Modifier.height(6.dp))
        DataTable(
            listOf("Product", "Qty", "Revenue", "Cost", "Profit", "Margin"),
            list.map { listOf(it.name, it.quantity.toString(), rupees(it.revenuePaise), rupees(it.costPaise), rupees(it.profitPaise), pct(it.marginPct)) },
            weights = listOf(1.5f, 0.5f, 1.1f, 1f, 1f, 0.8f),
        )
    }
}

@Composable
private fun TopCustomersPanel(list: List<TopCustomerRow>) {
    Panel(title = "Top customers") {
        if (list.isEmpty()) { EmptyNote("No customer orders in this period."); return@Panel }
        val max = list.maxOf { it.spentPaise }.coerceAtLeast(1)
        list.forEach { c ->
            RankRow(c.name, rupees(c.spentPaise), c.spentPaise.toFloat() / max, sub = "${c.orders} orders · ${c.phone}")
        }
    }
}

@Composable
private fun CustomersPanel(mix: CustomerMix, s: FinanceSummary) {
    Panel(title = "Customers") {
        SplitBar(listOf(Triple("New", mix.new, MaterialTheme.colorScheme.primary), Triple("Repeat", mix.repeat, SkBrand.status.success)))
        Spacer(Modifier.height(6.dp))
        StatGrid(
            listOf(
                { m -> Stat("Active customers", mix.active.toString(), m) },
                { m -> Stat("Retention", mix.retentionPct?.let(::pct) ?: "—", m, sub = "of ${mix.previousActive} in previous period") },
                { m -> Stat("Orders / customer", if (mix.active == 0) "—" else String.format("%.1f", s.saleOrders.toDouble() / mix.active), m) },
            ),
        )
    }
}

@Composable
private fun PatternsPanel(d: DayTypeSplit, cancelPct: Double, s: FinanceSummary) {
    Panel(title = "Order patterns") {
        StatGrid(
            listOf(
                { m -> Stat("Sunday avg", String.format("%.1f", d.sundayAverage), m, sub = "${d.sundayOrders} orders / ${d.sundays} Sundays") },
                { m -> Stat("Weekday avg", String.format("%.1f", d.weekdayAverage), m, sub = "${d.weekdayOrders} orders / ${d.weekdays} days") },
                { m -> Stat("Cancellation", pct(cancelPct), m, valueColor = if (cancelPct > 10) SkBrand.status.danger else androidx.compose.ui.graphics.Color.Unspecified,
                    sub = "${s.cancelledOrders} of ${s.ordersReceived}") },
            ),
        )
    }
}

@Composable
private fun TargetsPanel(list: List<Pair<LocalDate, TargetProgress>>) {
    Panel(title = "Monthly target performance") {
        DataTable(
            listOf("Month", "Target", "Orders", "Done", "Projected"),
            list.map { (m, t) ->
                listOf(m.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() } + " " + m.year % 100, t.target.toString(), t.achieved.toString(),
                    pct(t.percent), t.projectedTotal.toString())
            },
            weights = listOf(1f, 0.8f, 0.8f, 0.8f, 0.9f),
        )
    }
}

@Composable
private fun Definitions(s: FinanceSummary) {
    Panel(title = "How these figures are calculated") {
        listOf(
            "Product revenue = item sales after discount, excluding delivery charges, for orders counted as sales (cancelled and unconfirmed orders excluded).",
            "Product cost = " + if (s.profitMode.name == "ESTIMATED_COSTS") "the unit cost saved on each order item × quantity. Later cost changes never alter old orders."
            else "ingredient purchase expenses (chicken, packaging, masala, oil, gas) dated in the period.",
            "Gross profit = Product revenue − Product cost.   Gross margin = Gross profit ÷ Product revenue.",
            "Operating expenses = expenses that are not ingredients (electricity, delivery subsidy, marketing, miscellaneous).",
            "Net profit = Gross profit − Operating expenses.   Net margin = Net profit ÷ Product revenue.",
            "Collected = payments received in the period (by payment date). Outstanding = balance still due on this period's orders.",
        ).forEach { Text("• $it", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 15.sp) }
    }
}
