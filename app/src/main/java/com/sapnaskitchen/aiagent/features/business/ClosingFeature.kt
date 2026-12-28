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
import androidx.compose.foundation.lazy.items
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.BusinessSnapshot
import com.sapnaskitchen.aiagent.data.business.ClosingSnapshot
import com.sapnaskitchen.aiagent.domain.business.DateRange
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

data class ClosedDay(val date: LocalDate, val closedAt: Long, val notes: String, val saved: ClosingSnapshot?, val now: ClosingSnapshot) {
    /** True when late entries or edits changed the figures after the day was closed. */
    val changed: Boolean get() = saved != null && saved != now
}

data class ClosingState(
    val date: LocalDate,
    val live: ClosingSnapshot,
    val closedAt: Long?,
    val savedNotes: String,
    val saved: ClosingSnapshot?,
    val history: List<ClosedDay>,
    val outstandingAllPaise: Long,
)

fun BusinessSnapshot.closingFor(date: LocalDate): ClosingSnapshot {
    val range = DateRange.day(date, Biz.zone)
    val s = engine.summary(range)
    return ClosingSnapshot(
        ordersReceived = s.ordersReceived,
        confirmed = s.confirmedOrders,
        delivered = s.deliveredOrders,
        cancelled = s.cancelledOrders,
        totalSalesPaise = s.productRevenuePaise,
        deliveryCollectedPaise = s.deliveryCollectedPaise,
        paymentsCollectedPaise = s.paymentsCollectedPaise - s.refundsPaise,
        pendingPaymentsPaise = s.pendingPaymentsPaise,
        productCostPaise = s.productCostPaise,
        otherExpensesPaise = s.operatingExpensesPaise,
        grossProfitPaise = s.grossProfitPaise,
        netProfitPaise = s.netProfitPaise,
        newCustomers = s.newCustomers,
        repeatCustomers = s.repeatCustomers,
    )
}

@HiltViewModel
class ClosingViewModel @Inject constructor(private val repo: BusinessRepository) : ViewModel() {
    val date = MutableStateFlow(LocalDate.now(Biz.zone))
    private val msg = Channel<String>(Channel.BUFFERED)
    val messages = msg.receiveAsFlow()

    val state = combine(repo.live, repo.closings, date) { snap, closings, d ->
        snap ?: return@combine null
        val byDay = closings.associateBy { it.dayStart }
        val current = byDay[d.startMillis()]
        ClosingState(
            date = d,
            live = snap.closingFor(d),
            closedAt = current?.closedAt,
            savedNotes = current?.notes.orEmpty(),
            saved = current?.let(repo::decodeClosing),
            history = closings.sortedByDescending { it.dayStart }.take(60).map { c ->
                val day = c.dayStart.toLocalDate()
                ClosedDay(day, c.closedAt, c.notes, repo.decodeClosing(c), snap.closingFor(day))
            },
            outstandingAllPaise = snap.engine.outstandingPaise(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun close(notes: String) = viewModelScope.launch {
        val s = state.value ?: return@launch
        repo.closeDay(s.date.startMillis(), s.live, notes)
        msg.send(if (s.closedAt == null) "Day closed for ${fmtDayDate(s.date)}" else "Closing updated for ${fmtDayDate(s.date)}")
    }
}

@Composable
fun DailyClosingScreen(onBack: () -> Unit, vm: ClosingViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    var pickDate by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val s = st
    BizScaffold(title = "Daily closing", subtitle = s?.let { fmtDay(it.date) }, onBack = onBack, messages = vm.messages) { pad ->
        if (s == null) return@BizScaffold
        var notes by rememberText(s.date to s.closedAt, s.savedNotes)
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(Biz.pad, 4.dp, Biz.pad, 32.dp),
            verticalArrangement = Arrangement.spacedBy(Biz.gap)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DateButton(fmtDay(s.date), { pickDate = true }, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    if (s.closedAt != null) Pill("Closed ${fmtWhen(s.closedAt)}", Tone.Success) else Pill("Open", Tone.Warning)
                }
            }
            if (s.saved != null && s.saved != s.live) item {
                Notice("Figures changed after this day was closed (late entries or edits). The report below shows the recalculated values; " +
                    "tap \"Update closing\" to save them.", Tone.Info)
            }
            item { ClosingReport(s.live, s.saved) }
            item { Text("Outstanding across all days: ${rupees(s.outstandingAllPaise)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item {
                Field(notes, { notes = it }, "Closing notes (optional)", singleLine = false, minLines = 2)
                Spacer(Modifier.height(6.dp))
                ActionButton(if (s.closedAt == null) "Close day" else "Update closing", { confirm = true }, Modifier.fillMaxWidth())
            }
            if (s.history.isNotEmpty()) {
                item { SectionLabel("Previous closings") }
                items(s.history, key = { it.date.toEpochDay() }) { h ->
                    Panel(onClick = { vm.date.value = h.date }, contentPadding = 10.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(fmtDay(h.date), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            if (h.changed) Pill("Changed since closing", Tone.Warning)
                        }
                        Text("${h.now.ordersReceived} orders · sales ${rupees(h.now.totalSalesPaise)} · net ${rupees(h.now.netProfitPaise)}" +
                            (if (h.notes.isNotBlank()) " · ${h.notes}" else ""), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    }
                }
            }
        }
        if (confirm) Confirm(
            title = if (s.closedAt == null) "Close ${fmtDayDate(s.date)}?" else "Update closing?",
            text = "Saves today's figures as the closing record. You can still add late orders or expenses; they will be flagged as changes.",
            confirm = "Save", onConfirm = { confirm = false; vm.close(notes) }, onDismiss = { confirm = false },
        )
    }
    if (pickDate) DatePickDialog(st?.date ?: LocalDate.now(Biz.zone), { pickDate = false }, { vm.date.value = it; pickDate = false })
}

@Composable
private fun ClosingReport(c: ClosingSnapshot, saved: ClosingSnapshot?) {
    fun diff(now: Long, old: Long?): String? = if (old == null || old == now) null else "was ${rupees(old)}"
    fun diffN(now: Int, old: Int?): String? = if (old == null || old == now) null else "was $old"
    Panel(title = "Day report") {
        StatGrid(
            listOf(
                { m -> Stat("Received", c.ordersReceived.toString(), m, sub = diffN(c.ordersReceived, saved?.ordersReceived)) },
                { m -> Stat("Confirmed", c.confirmed.toString(), m, sub = diffN(c.confirmed, saved?.confirmed)) },
                { m -> Stat("Delivered", c.delivered.toString(), m, sub = diffN(c.delivered, saved?.delivered)) },
                { m -> Stat("Cancelled", c.cancelled.toString(), m, sub = diffN(c.cancelled, saved?.cancelled)) },
                { m -> Stat("New cust.", c.newCustomers.toString(), m) },
                { m -> Stat("Repeat cust.", c.repeatCustomers.toString(), m) },
            ),
        )
        HDivider()
        KV("Total sales (products)", rupees(c.totalSalesPaise), strong = true, hint = diff(c.totalSalesPaise, saved?.totalSalesPaise))
        KV("Delivery charges", rupees(c.deliveryCollectedPaise))
        KV("Payments collected (net)", rupees(c.paymentsCollectedPaise), hint = diff(c.paymentsCollectedPaise, saved?.paymentsCollectedPaise))
        KV("Pending payments (today's orders)", rupees(c.pendingPaymentsPaise), hint = diff(c.pendingPaymentsPaise, saved?.pendingPaymentsPaise))
        KV("Product cost", "−" + rupees(c.productCostPaise))
        KV("Gross profit", rupees(c.grossProfitPaise), strong = true, valueColor = profitColor(c.grossProfitPaise),
            hint = diff(c.grossProfitPaise, saved?.grossProfitPaise))
        KV("Other expenses", "−" + rupees(c.otherExpensesPaise), hint = diff(c.otherExpensesPaise, saved?.otherExpensesPaise))
        KV("Net profit", rupees(c.netProfitPaise), strong = true, valueColor = profitColor(c.netProfitPaise), hint = diff(c.netProfitPaise, saved?.netProfitPaise))
    }
}
