package com.sapnaskitchen.aiagent.features.business

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.data.business.AdvanceReminderLogic
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.BusinessValidationException
import com.sapnaskitchen.aiagent.data.business.CustomerView
import com.sapnaskitchen.aiagent.data.business.DraftLine
import com.sapnaskitchen.aiagent.data.business.OrderDraft
import com.sapnaskitchen.aiagent.data.business.ProductView
import com.sapnaskitchen.aiagent.domain.business.BizPaymentMethod
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import com.sapnaskitchen.aiagent.domain.business.WhatsAppOrderParser
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

/** Hands a pre-filled draft (e.g. from WhatsApp import) and shared text between screens, in memory only. */
@Singleton
class DraftHolder @Inject constructor() {
    var draft: OrderDraft? = null
    var importNotes: List<String> = emptyList()
    val sharedText = MutableStateFlow<String?>(null)
}

enum class PayChoice(val label: String) { PAID("Paid"), PARTIAL("Partially paid"), PENDING("Pending") }

data class EditorState(
    val loaded: Boolean = false,
    val draft: OrderDraft = OrderDraft(),
    val pay: PayChoice = PayChoice.PENDING,
    val partialText: String = "",
    val discountText: String = "",
    val deliveryText: String = "",
    val paidSoFar: Long = 0,
    val errors: List<String> = emptyList(),
    val saving: Boolean = false,
    val matchedCustomer: CustomerView? = null,
    val importNotes: List<String> = emptyList(),
) {
    val isEdit: Boolean get() = draft.orderId != null
}

@HiltViewModel
class OrderEditorViewModel @Inject constructor(
    private val repo: BusinessRepository,
    private val holder: DraftHolder,
    handle: SavedStateHandle,
) : ViewModel() {
    private val orderId: Long = handle.get<Long>("orderId") ?: 0L
    val state = MutableStateFlow(EditorState())
    val saved = Channel<Long>(Channel.BUFFERED)
    val products = repo.products.map { list -> list.filter { !it.isArchived } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val customers = repo.live.filterNotNull().map { it.customers }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            val snap = repo.live.filterNotNull().first()
            val existing = snap.orders.firstOrNull { it.id == orderId }
            val imported = holder.draft.also { holder.draft = null }
            val notes = holder.importNotes.also { holder.importNotes = emptyList() }
            val d = when {
                existing != null -> OrderDraft(
                    orderId = existing.id, customerName = existing.customerName, phone = existing.phone.removePrefix("+91"), area = existing.area,
                    address = existing.address, orderAt = existing.orderAt,
                    lines = existing.items.map { DraftLine(it.menuItemId, it.name, it.unitPricePaise, it.quantity, it.unitCostPaise, it.unit) },
                    discountPaise = existing.discountPaise, deliveryFeePaise = existing.deliveryFeePaise,
                    paymentMethod = existing.paymentMethod ?: BizPaymentMethod.UPI, status = existing.status, notes = existing.notes,
                    source = existing.source,
                    requestedDeliveryAt = existing.requestedDeliveryAt,
                    reminderMinutesBefore = existing.reminderMinutesBefore,
                )
                imported != null -> imported
                else -> OrderDraft(orderAt = System.currentTimeMillis())
            }
            state.value = EditorState(
                loaded = true, draft = d, discountText = paiseInput(d.discountPaise), deliveryText = paiseInput(d.deliveryFeePaise),
                paidSoFar = existing?.paidPaise ?: 0, importNotes = notes,
                matchedCustomer = BusinessRepository.normalizePhone(d.phone)?.let { p -> snap.customers.firstOrNull { it.phone == p } },
            )
        }
    }

    private fun edit(f: (OrderDraft) -> OrderDraft) { state.value = state.value.copy(draft = f(state.value.draft), errors = emptyList()) }

    fun setPhone(v: String) {
        val clean = v.filter { it.isDigit() || it == '+' || it == ' ' }.take(16)
        edit { it.copy(phone = clean) }
        val match = BusinessRepository.normalizePhone(clean)?.let { p -> customers.value.firstOrNull { it.phone == p } }
        state.value = state.value.copy(matchedCustomer = match)
        if (match != null) useCustomer(match, overwrite = false)
    }

    fun useCustomer(c: CustomerView, overwrite: Boolean = true) {
        edit { d ->
            d.copy(
                phone = c.phone.removePrefix("+91"),
                customerName = if (overwrite || d.customerName.isBlank()) c.name else d.customerName,
                area = if (overwrite || d.area.isBlank()) c.area else d.area,
                address = if (overwrite || d.address.isBlank()) c.address else d.address,
            )
        }
        state.value = state.value.copy(matchedCustomer = c)
    }

    fun setName(v: String) = edit { it.copy(customerName = v) }
    fun setArea(v: String) = edit { it.copy(area = v) }
    fun setAddress(v: String) = edit { it.copy(address = v) }
    fun setNotes(v: String) = edit { it.copy(notes = v) }
    fun setStatus(s: BizStatus) = edit { it.copy(status = s) }
    fun setMethod(m: BizPaymentMethod) = edit { it.copy(paymentMethod = m) }
    fun setPay(p: PayChoice) { state.value = state.value.copy(pay = p) }
    fun setPartial(v: String) { state.value = state.value.copy(partialText = v) }
    fun setOrderAt(t: Long) = edit { it.copy(orderAt = t) }
    fun setDeliveryAt(t: Long?) = edit { it.copy(requestedDeliveryAt = t) }
    fun setReminderMinutes(m: Int) = edit { it.copy(reminderMinutesBefore = m.coerceAtLeast(0)) }

    fun setDiscount(v: String) { state.value = state.value.copy(discountText = v); edit { it.copy(discountPaise = parsePaise(v) ?: 0) } }
    fun setDelivery(v: String) { state.value = state.value.copy(deliveryText = v); edit { it.copy(deliveryFeePaise = parsePaise(v) ?: 0) } }

    fun quantity(p: ProductView, delta: Int) = edit { d ->
        val i = d.lines.indexOfFirst { it.productId == p.id }
        val lines = d.lines.toMutableList()
        if (i < 0) { if (delta > 0) lines += DraftLine(p.id, p.name, p.sellingPricePaise, delta, unit = p.unit) }
        else {
            val q = lines[i].quantity + delta
            if (q <= 0) lines.removeAt(i) else lines[i] = lines[i].copy(quantity = q.coerceAtMost(99))
        }
        d.copy(lines = lines)
    }

    fun setLineQuantity(index: Int, q: Int) = edit { d -> d.copy(lines = d.lines.toMutableList().also { it[index] = it[index].copy(quantity = q) }) }
    fun setLinePrice(index: Int, text: String) = edit { d ->
        d.copy(lines = d.lines.toMutableList().also { it[index] = it[index].copy(unitPricePaise = parsePaise(text) ?: 0) })
    }
    fun removeLine(index: Int) = edit { d -> d.copy(lines = d.lines.toMutableList().also { it.removeAt(index) }) }

    fun save() {
        val s = state.value
        if (s.saving) return
        val total = s.draft.totalPaise
        val received = if (s.isEdit) 0 else when (s.pay) {
            PayChoice.PAID -> total
            PayChoice.PARTIAL -> parsePaise(s.partialText) ?: -1
            PayChoice.PENDING -> 0
        }
        val extra = buildList {
            if (!s.isEdit && s.pay == PayChoice.PARTIAL && (received <= 0 || received >= total)) add("Enter the part amount received (less than the total)")
            if (parsePaise(s.discountText) == null) add("Discount is not a valid amount")
            if (parsePaise(s.deliveryText) == null) add("Delivery charge is not a valid amount")
        }
        val errors = repo.validate(s.draft.copy(amountReceivedPaise = received.coerceAtLeast(0))) + extra
        if (errors.isNotEmpty()) { state.value = s.copy(errors = errors); return }
        state.value = s.copy(saving = true)
        viewModelScope.launch {
            try {
                val id = repo.saveOrder(s.draft.copy(amountReceivedPaise = received))
                saved.send(id)
            } catch (e: BusinessValidationException) {
                state.value = state.value.copy(saving = false, errors = e.errors)
            } catch (e: Exception) {
                state.value = state.value.copy(saving = false, errors = listOf("Could not save: ${e.message}"))
            }
        }
    }
}

@Composable
fun OrderEditorScreen(onBack: () -> Unit, onSaved: (Long) -> Unit, vm: OrderEditorViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val products by vm.products.collectAsStateWithLifecycle()
    val customers by vm.customers.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.saved.receiveAsFlow().collect { onSaved(it) } }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var pickDeliveryDate by remember { mutableStateOf(false) }
    var pickDeliveryTime by remember { mutableStateOf(false) }
    var customReminderDialog by remember { mutableStateOf(false) }
    var pastReminderDialog by remember { mutableStateOf(false) }
    val d = s.draft
    val reminderPast = AdvanceReminderLogic.isReminderInPast(d.requestedDeliveryAt, d.reminderMinutesBefore, System.currentTimeMillis())
    val attemptSave: () -> Unit = {
        if (reminderPast) pastReminderDialog = true
        else vm.save()
    }
    BizScaffold(
        title = if (s.isEdit) "Edit order" else "New order",
        onBack = onBack,
        bottomBar = {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding().imePadding()
                .padding(horizontal = Biz.pad, vertical = 8.dp)) {
                if (s.errors.isNotEmpty()) {
                    Notice(s.errors.joinToString("\n• ", prefix = "• "), Tone.Danger)
                    Spacer(Modifier.height(6.dp))
                }
                ActionButton(
                    if (s.saving) "Saving…" else "Save order · ${rupees(d.totalPaise)}", attemptSave, Modifier.fillMaxWidth(),
                    icon = Icons.Filled.Check, enabled = s.loaded && !s.saving,
                )
            }
        },
    ) { pad ->
        if (!s.loaded) return@BizScaffold
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = Biz.pad),
            verticalArrangement = Arrangement.spacedBy(Biz.gap),
        ) {
            s.importNotes.takeIf { it.isNotEmpty() }?.let { Notice(it.joinToString("\n"), Tone.Info) }
            // ------------------------------------------------------------------ customer
            val ctx = LocalContext.current
            val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
                val uri = res.data?.data ?: return@rememberLauncherForActivityResult
                ExternalApps.readPickedPhoneContact(ctx, uri)?.let { picked ->
                    if (picked.phone10.isNotBlank()) vm.setPhone(picked.phone10)
                    if (picked.name.isNotBlank()) vm.setName(picked.name)
                }
            }
            Panel(title = "Customer", trailing = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    s.matchedCustomer?.let { c ->
                        Pill(if (c.totalOrders > 0) "Existing · ${c.totalOrders} orders" else "Existing customer", Tone.Success)
                    }
                    TextButton(onClick = {
                        contactPicker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                    }) {
                        Icon(Icons.Filled.Contacts, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Contacts", fontSize = 12.5.sp)
                    }
                }
            }) {
                Row(horizontalArrangement = Arrangement.spacedBy(Biz.gap)) {
                    Field(d.phone, vm::setPhone, "Mobile", Modifier.weight(1f), KeyboardType.Phone, prefix = "+91 ")
                    Field(d.customerName, vm::setName, "Name", Modifier.weight(1.2f))
                }
                // Suggestions while typing a name or a partial number, so existing profiles & phone contacts are reused.
                val q = d.customerName.trim().lowercase()
                val digits = d.phone.filter { it.isDigit() }
                val suggestions = if (s.matchedCustomer != null) emptyList() else customers.filter { c ->
                    (q.length >= 2 && c.name.lowercase().contains(q)) || (digits.length in 3..9 && c.phone.contains(digits))
                }.take(4)
                if (suggestions.isNotEmpty()) {
                    ChipRow(Modifier.padding(top = 4.dp)) {
                        suggestions.forEach { c -> Chip("${c.name} · ${c.phone.takeLast(5)}", false, { vm.useCustomer(c) }) }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Field(d.area, vm::setArea, "Area", placeholder = "e.g. Maninagar")
                val areaHints = (customers.map { it.area } + WhatsAppOrderParser.DEFAULT_AREAS.take(12)).filter { it.isNotBlank() }
                    .distinctBy { it.lowercase() }.filter { d.area.isBlank() || (it.lowercase().startsWith(d.area.lowercase()) && !it.equals(d.area, true)) }.take(8)
                if (areaHints.isNotEmpty()) ChipRow(Modifier.padding(top = 4.dp)) { areaHints.forEach { a -> Chip(a, false, { vm.setArea(a) }) } }
                Spacer(Modifier.height(4.dp))
                Field(d.address, vm::setAddress, "Full delivery address", singleLine = false, minLines = 2)
            }
            // ------------------------------------------------------------------ products
            Panel(title = "Products") {
                if (products.isEmpty()) EmptyNote("No products yet. Add them in More → Products.")
                var dishQuery by remember { mutableStateOf("") }
                Field(dishQuery, { dishQuery = it }, "Search dish by name or price...")
                Spacer(Modifier.height(4.dp))
                val qTrim = dishQuery.trim().lowercase()
                val shownProducts = products.filter { p ->
                    qTrim.isBlank() || p.name.lowercase().contains(qTrim) ||
                        p.category.lowercase().contains(qTrim) || (p.sellingPricePaise / 100).toString().contains(qTrim)
                }
                shownProducts.forEach { p ->
                    val qty = d.lines.firstOrNull { it.productId == p.id }?.quantity ?: 0
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rupees(p.sellingPricePaise) + if (!p.isAvailable) " · unavailable" else "", fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (qty == 0) ActionButton("Add", { vm.quantity(p, 1) }, primary = false)
                        else Stepper(qty, { n -> vm.quantity(p, n - qty) }, min = 0)
                    }
                }
                // Lines not in the current catalogue (archived products or edited old orders) stay editable here.
                d.lines.forEachIndexed { i, line ->
                    if (products.none { it.id == line.productId }) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(line.name, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Stepper(line.quantity, { n -> vm.setLineQuantity(i, n) })
                            IconButton(onClick = { vm.removeLine(i) }) { Icon(Icons.Filled.Delete, "Remove") }
                        }
                    }
                }
                if (d.lines.isNotEmpty()) {
                    HDivider()
                    d.lines.forEachIndexed { i, line ->
                        var priceText by remember(line.productId, d.orderId) { mutableStateOf(paiseInput(line.unitPricePaise)) }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("${line.quantity}× ${line.name}", Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            androidx.compose.material3.OutlinedTextField(
                                priceText, { v -> priceText = v.filter { c -> c.isDigit() || c == '.' }; vm.setLinePrice(i, priceText) },
                                Modifier.width(96.dp).height(48.dp), singleLine = true, prefix = { Text("₹", fontSize = 13.sp) },
                                textStyle = Biz.num.copy(fontSize = 13.sp), shape = Biz.small,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            )
                            Text(rupees(line.linePaise), style = Biz.num, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        }
                    }
                    Text("Unit price is pre-filled from the catalogue; change it here for a special price.", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // ------------------------------------------------------------------ charges & totals
            Panel(title = "Bill") {
                KV("Item subtotal", rupees(d.subtotalPaise))
                HDivider()
                KV("Total payable", rupees(d.totalPaise), strong = true)
            }
            // ------------------------------------------------------------------ payment
            Panel(title = "Payment") {
                Segmented(BizPaymentMethod.entries, d.paymentMethod, { it.label }, vm::setMethod)
                Spacer(Modifier.height(6.dp))
                if (s.isEdit) {
                    KV("Received so far", rupees(s.paidSoFar))
                    KV("Balance after this edit", rupees((d.totalPaise - s.paidSoFar).coerceAtLeast(0)), strong = true,
                        valueColor = if (d.totalPaise > s.paidSoFar) SkBrand.status.danger else SkBrand.status.success)
                    Text("Record payments and refunds on the order screen.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Segmented(PayChoice.entries, s.pay, { it.label }, vm::setPay)
                    if (s.pay == PayChoice.PARTIAL) {
                        Spacer(Modifier.height(6.dp))
                        MoneyField(s.partialText, vm::setPartial, "Amount received now")
                        parsePaise(s.partialText)?.takeIf { it in 1 until d.totalPaise }?.let {
                            KV("Balance due", rupees(d.totalPaise - it), strong = true, valueColor = SkBrand.status.danger)
                        }
                    }
                }
            }
            // ------------------------------------------------------------------ status & booking date
            Panel(title = "Status & booking date") {
                ChipRow { BizStatus.entries.forEach { st -> Chip(st.label, d.status == st, { vm.setStatus(st) }) } }
                Spacer(Modifier.height(6.dp))
                val at = d.orderAt.toLocalDateTime()
                Row(horizontalArrangement = Arrangement.spacedBy(Biz.gap)) {
                    DateButton(fmtDayDate(at.toLocalDate()), { pickDate = true }, Modifier.weight(1f))
                    ActionButton(fmtTime(d.orderAt), { pickTime = true }, Modifier.weight(1f), icon = Icons.Filled.Schedule, primary = false)
                }
                if (at.toLocalDate().isBefore(java.time.LocalDate.now(Biz.zone))) {
                    Text("Late entry: reports for ${fmtDayDate(at.toLocalDate())} will include this order.", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
            // ------------------------------------------------------------------ advance delivery & reminder
            Panel(title = "Delivery schedule & reminder") {
                val today = java.time.LocalDate.now(Biz.zone)
                val delAt = d.requestedDeliveryAt
                ChipRow {
                    Chip("Immediate / None", delAt == null, { vm.setDeliveryAt(null) })
                    Chip("Today", delAt?.toLocalDate() == today, {
                        val t = delAt?.toLocalDateTime()?.toLocalTime() ?: java.time.LocalTime.of(11, 0)
                        vm.setDeliveryAt(LocalDateTime.of(today, t).millis())
                    })
                    Chip("Tomorrow", delAt?.toLocalDate() == today.plusDays(1), {
                        val t = delAt?.toLocalDateTime()?.toLocalTime() ?: java.time.LocalTime.of(11, 0)
                        vm.setDeliveryAt(LocalDateTime.of(today.plusDays(1), t).millis())
                    })
                    Chip("+3 days", delAt?.toLocalDate() == today.plusDays(3), {
                        val t = delAt?.toLocalDateTime()?.toLocalTime() ?: java.time.LocalTime.of(11, 0)
                        vm.setDeliveryAt(LocalDateTime.of(today.plusDays(3), t).millis())
                    })
                    Chip("Pick Future Date", delAt != null && delAt.toLocalDate() !in listOf(today, today.plusDays(1), today.plusDays(3)), {
                        pickDeliveryDate = true
                    })
                }
                if (delAt != null) {
                    Spacer(Modifier.height(6.dp))
                    val ddt = delAt.toLocalDateTime()
                    Row(horizontalArrangement = Arrangement.spacedBy(Biz.gap)) {
                        DateButton(fmtDayDate(ddt.toLocalDate()), { pickDeliveryDate = true }, Modifier.weight(1f))
                        ActionButton(fmtTime(delAt), { pickDeliveryTime = true }, Modifier.weight(1f), icon = Icons.Filled.Schedule, primary = false)
                    }
                    Spacer(Modifier.height(6.dp))
                    SectionLabel("Reminder before delivery")
                    ChipRow {
                        AdvanceReminderLogic.PRESET_MINUTES.forEach { mins ->
                            Chip(AdvanceReminderLogic.reminderLabel(mins).replace(" before", ""), d.reminderMinutesBefore == mins,
                                { vm.setReminderMinutes(mins) })
                        }
                        val isCustom = d.reminderMinutesBefore > 0 && d.reminderMinutesBefore !in AdvanceReminderLogic.PRESET_MINUTES
                        Chip(if (isCustom) AdvanceReminderLogic.reminderLabel(d.reminderMinutesBefore).replace(" before", "") else "Custom",
                            isCustom, { customReminderDialog = true })
                        Chip("Off", d.reminderMinutesBefore <= 0, { vm.setReminderMinutes(0) })
                    }
                    val trigger = AdvanceReminderLogic.triggerAtMillis(delAt, d.reminderMinutesBefore)
                    if (trigger != null) {
                        Spacer(Modifier.height(4.dp))
                        val tdt = trigger.toLocalDateTime()
                        Text(
                            "Notification scheduled: ${fmtDayDate(tdt.toLocalDate())} at ${fmtTime(trigger)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (reminderPast) SkBrand.status.danger else MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (reminderPast) {
                        Spacer(Modifier.height(4.dp))
                        Notice("Reminder time has already passed. Choose a shorter reminder or turn it off.", Tone.Warning)
                    }
                } else {
                    Spacer(Modifier.height(6.dp))
                    DateButton("Select Future Delivery Date & Time (3h reminder)", { pickDeliveryDate = true }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text("Booking date & time is set to now automatically. Pick any future delivery date (e.g. 31 Dec 2026) to get an automatic 3-hour advance reminder.", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Panel(title = "Notes") { Field(d.notes, vm::setNotes, "Order notes (spice level, timing…)", singleLine = false, minLines = 2) }
            Spacer(Modifier.height(12.dp))
        }
        val at = d.orderAt.toLocalDateTime()
        if (pickDate) DatePickDialog(at.toLocalDate(), { pickDate = false }, { day -> vm.setOrderAt(LocalDateTime.of(day, at.toLocalTime()).millis()) })
        if (pickTime) TimePickDialog(at.toLocalTime(), { pickTime = false }, { t -> vm.setOrderAt(LocalDateTime.of(at.toLocalDate(), t).millis()) })
        val curDel = d.requestedDeliveryAt?.toLocalDateTime()
            ?: LocalDateTime.of(java.time.LocalDate.now(Biz.zone).plusDays(1), java.time.LocalTime.of(11, 0))
        if (pickDeliveryDate) DatePickDialog(curDel.toLocalDate(), { pickDeliveryDate = false }, { day ->
            vm.setDeliveryAt(LocalDateTime.of(day, curDel.toLocalTime()).millis())
        })
        if (pickDeliveryTime) TimePickDialog(curDel.toLocalTime(), { pickDeliveryTime = false }, { t ->
            vm.setDeliveryAt(LocalDateTime.of(curDel.toLocalDate(), t).millis())
        })
        if (customReminderDialog) {
            var hrsText by remember { mutableStateOf((d.reminderMinutesBefore / 60).coerceAtLeast(1).toString()) }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { customReminderDialog = false },
                title = { Text("Custom reminder") },
                text = {
                    Field(hrsText, { hrsText = it.filter(Char::isDigit) }, "Hours before delivery",
                        keyboard = KeyboardType.Number, placeholder = "e.g. 5")
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        enabled = (hrsText.toIntOrNull() ?: 0) > 0,
                        onClick = {
                            vm.setReminderMinutes((hrsText.toIntOrNull() ?: 3) * 60)
                            customReminderDialog = false
                        },
                    ) { Text("Set") }
                },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { customReminderDialog = false }) { Text("Cancel") } },
            )
        }
        if (pastReminderDialog) {
            Confirm(
                title = "Reminder time has passed",
                text = "The scheduled reminder time is already in the past, so no automatic notification will be sent. Save this order without a reminder?",
                confirm = "Save without reminder",
                onConfirm = {
                    pastReminderDialog = false
                    vm.setReminderMinutes(0)
                    vm.save()
                },
                onDismiss = { pastReminderDialog = false },
            )
        }
    }
}
