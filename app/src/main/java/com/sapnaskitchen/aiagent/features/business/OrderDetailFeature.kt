package com.sapnaskitchen.aiagent.features.business

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.data.business.AdminSyncManager
import com.sapnaskitchen.aiagent.data.business.AdvanceReminderLogic
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.BusinessValidationException
import com.sapnaskitchen.aiagent.data.business.ExpenseView
import com.sapnaskitchen.aiagent.data.business.OrderView
import com.sapnaskitchen.aiagent.data.business.PaymentView
import com.sapnaskitchen.aiagent.data.business.PorterBookingState
import com.sapnaskitchen.aiagent.data.business.SettingKeys
import com.sapnaskitchen.aiagent.domain.business.BizPaymentMethod
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import com.sapnaskitchen.aiagent.domain.business.Money
import com.sapnaskitchen.aiagent.domain.model.OrderEvent
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OrderDetailState(
    val order: OrderView?,
    val payments: List<PaymentView>,
    val expenses: List<ExpenseView>,
    val events: List<OrderEvent>,
    val customerId: Long?,
    val customerOrders: Int,
    val porterState: PorterBookingState = PorterBookingState.NOT_BOOKED,
    val porterPickupAddress: String = "Sapna's Kitchen",
)

@HiltViewModel
class OrderDetailViewModel @Inject constructor(
    private val repo: BusinessRepository,
    private val syncManager: AdminSyncManager,
    orders: OrderRepository,
    handle: SavedStateHandle,
) : ViewModel() {
    val orderId: Long = handle.get<Long>("orderId") ?: 0L
    private val msg = Channel<String>(Channel.BUFFERED)
    val messages = msg.receiveAsFlow()
    var deleted = mutableStateOf(false)

    private val _porterState = kotlinx.coroutines.flow.MutableStateFlow(PorterBookingState.NOT_BOOKED)
    private val _pickupAddress = kotlinx.coroutines.flow.MutableStateFlow("Sapna's Kitchen")

    init {
        viewModelScope.launch {
            _pickupAddress.value = repo.getSetting(SettingKeys.PORTER_PICKUP_ADDRESS)?.ifBlank { null } ?: "Sapna's Kitchen"
        }
    }

    val state = combine(
        repo.live, repo.observePayments(orderId), orders.observeEvents(orderId), _porterState, _pickupAddress,
    ) { snap, pays, events, pState, pickup ->
        val o = snap?.orders?.firstOrNull { it.id == orderId }
        if (o != null) {
            val saved = repo.getSetting(SettingKeys.porterStatusKey(o.orderNumber))
            val resolved = saved?.let { k -> PorterBookingState.entries.firstOrNull { it.name == k } } ?: pState
            if (resolved != _porterState.value) _porterState.value = resolved
        }
        OrderDetailState(
            order = o, payments = pays, expenses = snap?.expenses?.filter { it.orderId == orderId }.orEmpty(),
            events = events.sortedByDescending { it.at }, customerId = o?.customerId,
            customerOrders = snap?.customers?.firstOrNull { it.phone == o?.phone }?.totalOrders ?: 0,
            porterState = _porterState.value,
            porterPickupAddress = pickup,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setPorterState(orderNumber: String, newState: PorterBookingState) = run("Porter: ${newState.label}") {
        _porterState.value = newState
        repo.putSetting(SettingKeys.porterStatusKey(orderNumber), newState.name)
    }

    fun savePickupAddress(addr: String) = run("Pickup address saved") {
        val clean = addr.trim().ifBlank { "Sapna's Kitchen" }
        _pickupAddress.value = clean
        repo.putSetting(SettingKeys.PORTER_PICKUP_ADDRESS, clean)
    }

    fun startPorterBooking(ctx: Context, o: OrderView) {
        val cur = _porterState.value
        val alreadyBooked = cur in setOf(
            PorterBookingState.BOOKING_CONFIRMED,
            PorterBookingState.DRIVER_ASSIGNED,
            PorterBookingState.PICKED_UP,
            PorterBookingState.DELIVERED,
        )
        if (!alreadyBooked) {
            viewModelScope.launch {
                _porterState.value = PorterBookingState.BOOKING_STARTED
                repo.putSetting(SettingKeys.porterStatusKey(o.orderNumber), PorterBookingState.BOOKING_STARTED.name)
            }
        } else {
            viewModelScope.launch { msg.send("Porter already ${cur.label} — opening Porter") }
        }
        ExternalApps.openPorterWithDetails(ctx, o.customerName, o.phone, o.area, o.address)
    }

    private fun run(success: String? = null, block: suspend () -> Unit) = viewModelScope.launch {
        try { block(); success?.let { msg.send(it) } }
        catch (e: BusinessValidationException) { msg.send(e.errors.joinToString(" ")) }
        catch (e: Exception) { msg.send("Failed: ${e.message}") }
    }

    fun setStatus(s: BizStatus, reason: String? = null) = run(
        if (s == BizStatus.CONFIRMED) "Order accepted & customer notified" else "Status: ${s.label}",
    ) {
        repo.setStatus(orderId, s, reason)
        viewModelScope.launch { syncManager.syncNow() }
    }
    fun pay(amount: Long, method: BizPaymentMethod, note: String, refund: Boolean) =
        run(if (refund) "Refund recorded" else "Payment recorded") { repo.addPayment(orderId, amount, method, System.currentTimeMillis(), note, refund) }
    fun markPaid(method: BizPaymentMethod) = run("Marked fully paid") { repo.markFullyPaid(orderId, method) }
    fun deletePayment(id: Long) = run("Payment entry removed") { repo.deletePayment(id) }
    fun delete() = run { repo.deleteOrder(orderId); deleted.value = true }
}

@Composable
fun BizOrderDetailScreen(
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onCustomer: (Long) -> Unit,
    onAddExpense: (Long) -> Unit,
    onOpenExpense: (Long) -> Unit,
    vm: OrderDetailViewModel = hiltViewModel(),
) {
    val st by vm.state.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var cancelDialog by remember { mutableStateOf(false) }
    var payDialog by remember { mutableStateOf<Boolean?>(null) } // false = payment, true = refund
    val deleted by vm.deleted
    androidx.compose.runtime.LaunchedEffect(deleted) { if (deleted) onBack() }
    val o = st?.order
    BizScaffold(
        title = o?.orderNumber ?: "Order",
        subtitle = o?.let { "${fmtWhen(it.orderAt)} · ${it.source.label}" },
        onBack = onBack,
        messages = vm.messages,
        actions = {
            if (o != null) {
                IconButton(onClick = { onEdit(o.id) }) { Icon(Icons.Filled.Edit, "Edit order") }
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Delete order") }, { menu = false; confirmDelete = true }, leadingIcon = { Icon(Icons.Filled.Delete, null) })
                }
            }
        },
    ) { pad ->
        if (o == null) { if (st != null) EmptyNote("This order no longer exists.", Modifier.padding(pad)); return@BizScaffold }
        val s = st!!
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = Biz.pad),
            verticalArrangement = Arrangement.spacedBy(Biz.gap),
        ) {
            // ---------------------------------------------------------------- status
            Panel(title = "Status", trailing = { Pill(o.status.label, o.status.tone()) }) {
                if (o.status == BizStatus.RECEIVED) {
                    ActionButton("Accept Order & Notify Customer", { vm.setStatus(BizStatus.CONFIRMED) }, Modifier.fillMaxWidth(), icon = Icons.Filled.DoneAll)
                    Spacer(Modifier.height(8.dp))
                }
                if (o.status == BizStatus.READY) {
                    val pBtnLabel = when (s.porterState) {
                        PorterBookingState.BOOKING_FAILED -> "Retry Porter Booking"
                        PorterBookingState.BOOKING_CONFIRMED, PorterBookingState.DRIVER_ASSIGNED,
                        PorterBookingState.PICKED_UP, PorterBookingState.DELIVERED -> "Open Porter (${s.porterState.label})"
                        else -> "Book Porter Delivery"
                    }
                    ActionButton(
                        pBtnLabel,
                        { vm.startPorterBooking(ctx, o) },
                        Modifier.fillMaxWidth(),
                        icon = Icons.Filled.LocalShipping,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                ChipRow {
                    BizStatus.entries.forEach { b ->
                        Chip(b.label, o.status == b, {
                            if (b == BizStatus.CANCELLED) cancelDialog = true else if (b != o.status) vm.setStatus(b)
                        })
                    }
                }
                if (o.status == BizStatus.CANCELLED) {
                    Spacer(Modifier.height(6.dp))
                    Notice("Cancelled" + (o.cancelReason?.let { ": $it" } ?: "") + ". Not counted in sales or profit." +
                        if (o.paidPaise > 0) " ${rupees(o.paidPaise)} received — record a refund if returned." else "", Tone.Neutral)
                }
            }
            // ---------------------------------------------------------------- customer
            Panel(title = "Customer", trailing = { if (s.customerOrders >= 2) Pill("Repeat · ${s.customerOrders} orders", Tone.Success) else Pill("New", Tone.Info) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(o.customerName, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(o.phone, style = Biz.num, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${o.phone}"))) }) { Icon(Icons.Filled.Call, "Call") }
                    s.customerId?.let { id -> IconButton(onClick = { onCustomer(id) }) { Icon(Icons.Filled.Person, "Customer profile") } }
                }
                if (o.area.isNotBlank() || o.address.isNotBlank()) {
                    val fullAddr = listOf(o.address, o.area).filter { it.isNotBlank() }.joinToString(" · ")
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(fullAddr, fontSize = 14.5.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { ExternalApps.copyAddress(ctx, fullAddr) }) {
                            Icon(Icons.Filled.ContentCopy, "Copy address", Modifier.size(19.dp))
                        }
                    }
                }
                HDivider()
                KV("Booked on", "${fmtDayDate(o.orderAt.toLocalDate())} · ${fmtTime(o.orderAt)}")
                o.requestedDeliveryAt?.let { delAt ->
                    KV("Delivery scheduled", "${fmtDayDate(delAt.toLocalDate())} · ${fmtTime(delAt)}", strong = true)
                    val trigger = AdvanceReminderLogic.triggerAtMillis(delAt, o.reminderMinutesBefore)
                    val remText = when {
                        o.reminderSentAt != null -> "Sent (${fmtTime(o.reminderSentAt)})"
                        trigger == null -> "Off"
                        else -> "${AdvanceReminderLogic.reminderLabel(o.reminderMinutesBefore)} (${fmtDayDate(trigger.toLocalDate())} · ${fmtTime(trigger)})"
                    }
                    KV("Reminder", remText)
                }
            }
            // ---------------------------------------------------------------- porter delivery
            if (o.status != BizStatus.CANCELLED) {
                val pTone = when (s.porterState) {
                    PorterBookingState.DELIVERED -> Tone.Success
                    PorterBookingState.BOOKING_FAILED -> Tone.Danger
                    PorterBookingState.BOOKING_STARTED -> Tone.Warning
                    PorterBookingState.NOT_BOOKED -> Tone.Neutral
                    else -> Tone.Info
                }
                val dropAddr = listOf(o.address, o.area).filter { it.isNotBlank() }.joinToString(", ")
                Panel(title = "Porter delivery", trailing = { Pill(s.porterState.label, pTone) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ActionButton("Copy Pickup", { ExternalApps.copyAddress(ctx, s.porterPickupAddress) }, Modifier.weight(1f), icon = Icons.Filled.ContentCopy, primary = false)
                        if (dropAddr.isNotBlank()) {
                            ActionButton("Copy Drop", { ExternalApps.copyAddress(ctx, dropAddr) }, Modifier.weight(1f), icon = Icons.Filled.ContentCopy, primary = false)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    ChipRow {
                        PorterBookingState.entries.forEach { stItem ->
                            Chip(stItem.label, s.porterState == stItem, { vm.setPorterState(o.orderNumber, stItem) })
                        }
                    }
                }
            }
            // ---------------------------------------------------------------- items & bill
            Panel(title = "Items") {
                DataTable(
                    listOf("Item", "Qty", "Price", "Amount"),
                    o.items.map { listOf(it.name, it.quantity.toString(), rupees(it.unitPricePaise), rupees(it.unitPricePaise * it.quantity)) },
                    weights = listOf(1.8f, 0.6f, 1f, 1.1f),
                )
                HDivider()
                KV("Item subtotal", rupees(o.subtotalPaise))
                if (o.discountPaise > 0) KV("Discount", "−" + rupees(o.discountPaise))
                KV("Delivery charge", rupees(o.deliveryFeePaise))
                KV("Total payable", rupees(o.totalPaise), strong = true)
                KV("Received", rupees(o.paidPaise), valueColor = SkBrand.status.success)
                KV("Balance", rupees(o.balancePaise), strong = true, valueColor = if (o.balancePaise > 0) SkBrand.status.danger else SkBrand.status.success)
            }
            // ---------------------------------------------------------------- payments
            Panel(title = "Payments", trailing = { Pill(o.paymentStatus.label, o.paymentStatus.tone()) }) {
                if (s.payments.isEmpty()) Text("No payments recorded.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                s.payments.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text((if (p.isRefund) "Refund" else "Received") + " · " + (p.method?.label ?: "—"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(fmtWhen(p.at) + if (p.note.isNotBlank()) " · ${p.note}" else "", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text((if (p.isRefund) "−" else "+") + rupees(p.amountPaise), style = Biz.num, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            color = if (p.isRefund) SkBrand.status.danger else SkBrand.status.success)
                        IconButton(onClick = { vm.deletePayment(p.id) }, Modifier.size(36.dp)) { Icon(Icons.Filled.Close, "Remove entry", Modifier.size(16.dp)) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (o.balancePaise > 0 && o.status != BizStatus.CANCELLED) {
                        ActionButton("Paid ${rupeesShort(o.balancePaise)}", { vm.markPaid(o.paymentMethod ?: BizPaymentMethod.UPI) }, Modifier.weight(1f), icon = Icons.Filled.DoneAll)
                    }
                    ActionButton("Payment", { payDialog = false }, Modifier.weight(1f), icon = Icons.Filled.Payments, primary = false)
                    if (o.paidPaise > 0) ActionButton("Refund", { payDialog = true }, Modifier.weight(1f), icon = Icons.Filled.Undo, primary = false)
                }
            }
            // ---------------------------------------------------------------- profit
            val linked = s.expenses.sumOf { it.amountPaise }
            Panel(title = "Profit (this order)") {
                if (o.status == BizStatus.CANCELLED) Text("Cancelled orders earn no revenue.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                KV("Product revenue", rupees(o.productRevenuePaise), hint = "Items after discount, excl. delivery")
                KV("Product cost", rupees(o.productCostPaise), hint = if (o.hasMissingCost) "Some items have no cost recorded" else "Cost saved with the order")
                KV("Gross profit", rupees(o.grossProfitPaise), strong = true, valueColor = profitColor(o.grossProfitPaise),
                    hint = pct(Money.percent(o.grossProfitPaise, o.productRevenuePaise)) + " margin")
                if (linked > 0) KV("After linked expenses", rupees(o.grossProfitPaise - linked), valueColor = profitColor(o.grossProfitPaise - linked),
                    hint = "${rupees(linked)} expenses linked to this order")
                DataTable(
                    listOf("Item", "Unit cost", "Cost"),
                    o.items.map { listOf(it.name, it.unitCostPaise?.let(::rupees) ?: "not set", it.unitCostPaise?.let { c -> rupees(c * it.quantity) } ?: "—") },
                    weights = listOf(1.8f, 1f, 1f),
                )
            }
            // ---------------------------------------------------------------- linked expenses
            Panel(title = "Linked expenses", trailing = {
                TextButton(onClick = { onAddExpense(o.id) }) { Text("+ Add", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            }) {
                if (s.expenses.isEmpty()) Text("e.g. delivery subsidy or extra packaging for this order.", fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                s.expenses.forEach { e ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.description, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(e.category.label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(rupees(e.amountPaise), style = Biz.num, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        TextButton(onClick = { onOpenExpense(e.id) }) { Text("Edit", fontSize = 12.sp) }
                    }
                }
            }
            if (o.notes.isNotBlank()) Panel(title = "Notes") { Text(o.notes, fontSize = 13.sp) }
            // ---------------------------------------------------------------- history
            Panel(title = "History") {
                s.events.take(12).forEach { e ->
                    Row(Modifier.padding(vertical = 2.dp)) {
                        Text(fmtWhen(e.at), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.9f))
                        Text(e.note.ifBlank { BizStatus.of(e.toStatus).label }, fontSize = 12.sp, modifier = Modifier.weight(2f))
                    }
                }
                Text("Created ${fmtDateTime(o.createdAt)} · updated ${fmtDateTime(o.updatedAt)}", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(24.dp))
        }
        if (confirmDelete) Confirm("Delete order?", "${o.orderNumber} and its payments will be removed permanently. " +
            "Use Cancel instead if the order simply did not happen.", "Delete", vm::delete, { confirmDelete = false }, danger = true)
        if (cancelDialog) {
            var reason by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { cancelDialog = false },
                title = { Text("Cancel order?", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text("It will be excluded from sales and profit.", fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        Field(reason, { reason = it }, "Reason (optional)")
                    }
                },
                confirmButton = { TextButton(onClick = { vm.setStatus(BizStatus.CANCELLED, reason); cancelDialog = false }) {
                    Text("Cancel order", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) } },
                dismissButton = { TextButton(onClick = { cancelDialog = false }) { Text("Keep") } },
            )
        }
        payDialog?.let { refund ->
            PaymentDialog(refund, if (refund) o.paidPaise else o.balancePaise, o.paymentMethod ?: BizPaymentMethod.UPI,
                onDismiss = { payDialog = null }, onSave = { amt, m, note -> vm.pay(amt, m, note, refund); payDialog = null })
        }
    }
}

@Composable
fun PaymentDialog(refund: Boolean, suggested: Long, method: BizPaymentMethod, onDismiss: () -> Unit, onSave: (Long, BizPaymentMethod, String) -> Unit) {
    var amount by remember { mutableStateOf(paiseInput(suggested.coerceAtLeast(0))) }
    var m by remember { mutableStateOf(method) }
    var note by remember { mutableStateOf("") }
    val parsed = parsePaise(amount, blankIsZero = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (refund) "Record refund" else "Record payment", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MoneyField(amount, { amount = it }, "Amount", error = if (parsed == null || parsed <= 0) "Enter an amount" else null)
                Segmented(BizPaymentMethod.entries, m, { it.label }, { m = it })
                Field(note, { note = it }, "Note / UPI reference (optional)")
            }
        },
        confirmButton = { TextButton(enabled = parsed != null && parsed > 0, onClick = { onSave(parsed!!, m, note) }) { Text("Save", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
