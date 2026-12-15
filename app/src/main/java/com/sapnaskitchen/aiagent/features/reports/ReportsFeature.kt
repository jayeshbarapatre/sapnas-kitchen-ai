package com.sapnaskitchen.aiagent.features.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.FilterChipRow
import com.sapnaskitchen.aiagent.coreui.components.KeyValueRow
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.MetricTile
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.ReportRange
import com.sapnaskitchen.aiagent.domain.model.ReportSummary
import com.sapnaskitchen.aiagent.domain.usecase.ObserveReportUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ReportsViewModel @Inject constructor(
    observeReport: ObserveReportUseCase,
    paymentRepository: com.sapnaskitchen.aiagent.domain.repository.PaymentRepository,
) : ViewModel() {
    val range = MutableStateFlow(ReportRange.TODAY)
    val summary = range.flatMapLatest { observeReport(it) }
        .map<ReportSummary, ReportSummary?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val paymentHistory = paymentRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

@Composable
fun ReportsScreen(onBack: () -> Unit, vm: ReportsViewModel = hiltViewModel()) {
    val range by vm.range.collectAsStateWithLifecycle()
    val summary by vm.summary.collectAsStateWithLifecycle()
    val payments by vm.paymentHistory.collectAsStateWithLifecycle()
    SkScreen(title = "Analytics", subtitle = "Calculated from orders on this phone", onBack = onBack) { padding ->
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            item { com.sapnaskitchen.aiagent.coreui.components.SegmentedTabs(ReportRange.entries, range, { it.label }, { vm.range.value = it }) }
            val s = summary
            when {
                s == null -> item { LoadingState(Modifier.height(240.dp)) }
                s.range != range -> item { LoadingState(Modifier.height(240.dp)) }
                s.totalOrders == 0 -> item {
                    EmptyState(com.sapnaskitchen.aiagent.coreui.icons.SkIcons.Chart, "No orders in this period", "Reports fill in automatically as orders are created and delivered.")
                }
                else -> {
                    item {
                        com.sapnaskitchen.aiagent.coreui.components.HeroCard {
                            Text("Verified turnover", style = MaterialTheme.typography.labelMedium, color = com.sapnaskitchen.aiagent.coreui.theme.SkBrand.tokens.heroMuted)
                            com.sapnaskitchen.aiagent.coreui.components.AnimatedNumber(s.verifiedTurnoverPaise, { formatRupees(it) }, MaterialTheme.typography.displaySmall,
                                color = com.sapnaskitchen.aiagent.coreui.theme.SkBrand.tokens.heroOn)
                            Text("${s.paidOrders} paid · ${s.unpaidOrders} unpaid · avg verified ${formatRupees(s.averageOrderValuePaise)}", style = MaterialTheme.typography.bodyMedium,
                                color = com.sapnaskitchen.aiagent.coreui.theme.SkBrand.tokens.heroMuted)
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            MetricTile("Verified turnover", formatRupees(s.verifiedTurnoverPaise), Icons.Default.CurrencyRupee, Modifier.weight(1f))
                            MetricTile("Delivered value", formatRupees(s.revenuePaise), Icons.Default.Sell, Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            MetricTile("Orders", s.totalOrders.toString(), Icons.Default.ReceiptLong, Modifier.weight(1f))
                            MetricTile("Paid", s.paidOrders.toString(), Icons.Default.CheckCircle, Modifier.weight(1f))
                            MetricTile("Unpaid", s.unpaidOrders.toString(), Icons.Default.Cancel, Modifier.weight(1f))
                        }
                    }
                    item {
                        SkCard {
                            KeyValueRow("Delivered orders", s.deliveredOrders.toString())
                            KeyValueRow("Cancelled orders", s.cancelledOrders.toString())
                            KeyValueRow("Porter bookings", s.porterBookingsCount.toString())
                        }
                    }
                    item { SectionHeader("Order pipeline") }
                    item {
                        SkCard {
                            KeyValueRow("Still active", s.activeOrders.toString())
                            s.ordersBySource.forEach { (src, n) -> KeyValueRow("From ${src.label}", n.toString()) }
                            Spacer(Modifier.height(Spacing.sm))
                            ShareBar(s.deliveredOrders, s.cancelledOrders, s.activeOrders)
                        }
                    }
                    item { SectionHeader("Best sellers (delivered)") }
                    item {
                        SkCard {
                            if (s.topItems.isEmpty()) Text("No delivered orders yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val maxQ = (s.topItems.maxOfOrNull { it.quantity } ?: 1).coerceAtLeast(1)
                            s.topItems.forEachIndexed { i, it ->
                                com.sapnaskitchen.aiagent.coreui.components.RankBar("${i + 1}. ${it.name} × ${it.quantity}", formatRupees(it.revenuePaise),
                                    it.quantity.toFloat() / maxQ,
                                    com.sapnaskitchen.aiagent.coreui.theme.SkBrand.tokens.chart[i % com.sapnaskitchen.aiagent.coreui.theme.SkBrand.tokens.chart.size])
                            }
                        }
                    }
                    item { SectionHeader("Payment history (${payments.size})") }
                    item {
                        SkCard {
                            if (payments.isEmpty()) {
                                Text("No payment records yet. Verified UPI/gateway receipts appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                payments.take(15).forEach { p ->
                                    KeyValueRow(
                                        "${p.orderNumber} · ${p.status.label}",
                                        "${formatRupees(p.amountPaise)}${p.gatewayTransactionId?.let { " ($it)" }.orEmpty()}",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareBar(delivered: Int, cancelled: Int, active: Int) {
    val total = (delivered + cancelled + active).coerceAtLeast(1)
    Column {
        Row(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)) {
            if (delivered > 0) Box(Modifier.weight(delivered.toFloat() / total).height(10.dp).background(MaterialTheme.colorScheme.secondary))
            if (active > 0) Box(Modifier.weight(active.toFloat() / total).height(10.dp).background(MaterialTheme.colorScheme.tertiary))
            if (cancelled > 0) Box(Modifier.weight(cancelled.toFloat() / total).height(10.dp).background(MaterialTheme.colorScheme.error))
        }
        Spacer(Modifier.height(Spacing.xs))
        Text("Delivered · Active · Cancelled", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.xxs))
    }
}
