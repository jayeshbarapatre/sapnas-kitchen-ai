package com.sapnaskitchen.aiagent.features.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.sapnaskitchen.aiagent.app.navigation.Route
import com.sapnaskitchen.aiagent.core.format.formatDateTime
import com.sapnaskitchen.aiagent.core.format.formatMinutes
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.format.parseRupeesToPaise
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.KeyValueRow
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkBottomSheet
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.tone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.usecase.RecordManualPorterBookingUseCase
import com.sapnaskitchen.aiagent.domain.usecase.SetManualReviewUseCase
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.domain.usecase.UpdateOrderStatusUseCase
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data object Missing : LoadState<Nothing>
    data class Ready<T>(val value: T) : LoadState<T>
}

/** Shared order actions, reused by Order details, Kitchen and Porter screens. */
class OrderActions @Inject constructor(
    private val updateStatus: UpdateOrderStatusUseCase,
    private val recordBooking: RecordManualPorterBookingUseCase,
) {
    suspend fun advance(order: Order): String {
        val next = order.status.next() ?: return "This order is already complete."
        return when (val r = updateStatus(order.id, next)) {
            ActionResult.Success -> "${order.orderNumber}: ${next.label}"
            is ActionResult.Blocked -> r.message
        }
    }

    suspend fun cancel(order: Order): String = when (val r = updateStatus(order.id, OrderStatus.CANCELLED)) {
        ActionResult.Success -> "${order.orderNumber} cancelled"
        is ActionResult.Blocked -> r.message
    }

    suspend fun recordBooking(orderId: Long, reference: String, driver: String, driverPhone: String, fare: String): ActionResult {
        val farePaise = if (fare.isBlank()) null else parseRupeesToPaise(fare) ?: return ActionResult.Blocked("Fare is not a valid amount.")
        return recordBooking(orderId, reference, driver, driverPhone, farePaise)
    }
}

/** Label for the primary "advance" button of each status. */
fun OrderStatus.advanceLabel(): String? = when (this) {
    OrderStatus.PENDING_APPROVAL -> "Approve order"
    OrderStatus.CONFIRMED -> "Start preparing"
    OrderStatus.PREPARING -> "Mark ready"
    OrderStatus.READY -> "Mark picked up"
    OrderStatus.OUT_FOR_DELIVERY -> "Mark delivered"
    OrderStatus.DELIVERED, OrderStatus.CANCELLED -> null
}

@HiltViewModel
class OrderDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    repository: OrderRepository,
    private val actions: OrderActions,
    private val conversations: ConversationRepository,
    private val setManualReview: SetManualReviewUseCase,
) : ViewModel() {
    private val orderId = savedStateHandle.toRoute<Route.OrderDetail>().orderId

    val state = repository.observeOrder(orderId)
        .map { if (it == null) LoadState.Missing else LoadState.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _openConversation = Channel<Long>(Channel.BUFFERED)
    val openConversation = _openConversation.receiveAsFlow()

    private fun current() = (state.value as? LoadState.Ready)?.value

    fun advance() = viewModelScope.launch { current()?.let { _messages.send(actions.advance(it)) } }
    fun cancel() = viewModelScope.launch { current()?.let { _messages.send(actions.cancel(it)) } }

    fun recordBooking(reference: String, driver: String, phone: String, fare: String, onDone: () -> Unit) = viewModelScope.launch {
        when (val r = actions.recordBooking(orderId, reference, driver, phone, fare)) {
            ActionResult.Success -> { _messages.send("Booking details saved"); onDone() }
            is ActionResult.Blocked -> _messages.send(r.message)
        }
    }

    fun setReview(flag: Boolean) = viewModelScope.launch {
        setManualReview(orderId, flag)
        _messages.send(if (flag) "Flagged for manual review" else "Review cleared")
    }

    fun openConversation() = viewModelScope.launch {
        val o = current() ?: return@launch
        _openConversation.send(conversations.findOrCreate(o.customerPhone, o.customerName))
    }
}

@Composable
fun OrderDetailScreen(onBack: () -> Unit, onOpenConversation: (Long) -> Unit, vm: OrderDetailViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    var bookingSheet by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.openConversation.collect(onOpenConversation) }

    val order = (state as? LoadState.Ready)?.value
    SkScreen(title = order?.orderNumber ?: "Order", subtitle = order?.status?.label, onBack = onBack, messages = vm.messages) { padding ->
        when (state) {
            LoadState.Loading -> LoadingState(Modifier.padding(padding))
            LoadState.Missing -> EmptyState(Icons.Default.SearchOff, "Order not found", "It may have been removed by a backup restore.", Modifier.padding(padding))
            is LoadState.Ready -> {
                val o = (state as LoadState.Ready<Order>).value
                Column(
                    Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(Spacing.screen),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    SkCard {
                        Row {
                            Column(Modifier.weight(1f)) {
                                Text(o.customerName, style = MaterialTheme.typography.titleLarge)
                                Text(PhoneValidator.display(o.customerPhone), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            StatusPill(o.status.label, o.status.tone())
                        }
                        Spacer(Modifier.height(Spacing.sm))
                        Text(o.deliveryAddress, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(Spacing.md))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            SecondaryButton("Call", { ExternalApps.dial(context, o.customerPhone) }, Modifier.weight(1f), icon = Icons.Default.Call)
                            SecondaryButton("Map", { ExternalApps.openMaps(context, o.deliveryAddress) }, Modifier.weight(1f), icon = Icons.Default.Map)
                            SecondaryButton("Chat", vm::openConversation, Modifier.weight(1f), icon = Icons.Default.Chat)
                        }
                    }
                    if (o.receivedWhileClosed && o.status == OrderStatus.PENDING_APPROVAL) {
                        InfoBanner("Received while the kitchen was closed. It is kept pending — confirm only if you can fulfil it.", StatusTone.Warning)
                    }
                    if (o.status.isActive) {
                        SkCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(Spacing.sm)) {
                            ToggleRow("Needs manual review", o.needsManualReview, vm::setReview,
                                subtitle = "Keep this order on your attention list")
                        }
                    }
                    o.status.advanceLabel()?.let { label ->
                        PrimaryButton(label, vm::advance, Modifier.fillMaxWidth(), icon = Icons.Default.Check)
                    }
                    SectionHeader("Items")
                    SkCard {
                        o.items.forEach { KeyValueRow("${it.quantity}× ${it.name}", formatRupees(it.lineTotalPaise)) }
                        HorizontalDivider(Modifier.padding(vertical = Spacing.sm))
                        KeyValueRow("Subtotal", formatRupees(o.subtotalPaise))
                        KeyValueRow("Delivery fee", formatRupees(o.deliveryFeePaise))
                        KeyValueRow("Total", formatRupees(o.totalPaise), emphasize = true)
                    }
                    if (o.notes.isNotBlank()) {
                        SectionHeader("Notes")
                        SkCard { Text(o.notes) }
                    }
                    SectionHeader("Delivery")
                    SkCard {
                        val d = o.delivery
                        Row {
                            Text("Porter", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            StatusPill(d?.status?.label ?: "Not booked", d?.status?.tone() ?: StatusTone.Neutral)
                        }
                        Spacer(Modifier.height(Spacing.sm))
                        KeyValueRow("Estimated delivery (approx.)", formatMinutes(o.estimatedDeliveryMinutes))
                        if (d != null) {
                            KeyValueRow("Method", d.mode.label)
                            d.porterReference?.let { KeyValueRow("Porter reference", it) }
                            d.driverName?.let { KeyValueRow("Rider", it) }
                            d.driverPhone?.let { KeyValueRow("Rider phone", PhoneValidator.display(it)) }
                            d.farePaise?.let { KeyValueRow("Fare", formatRupees(it)) }
                        }
                        if (o.status in OrderStatus.deliveryQueue) {
                            Spacer(Modifier.height(Spacing.md))
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                SecondaryButton("Open Porter", { ExternalApps.openPorter(context) }, Modifier.weight(1f), icon = Icons.Default.OpenInNew)
                                SecondaryButton(if (d == null) "Record booking" else "Edit booking", { bookingSheet = true }, Modifier.weight(1f), icon = Icons.Default.EditNote)
                            }
                        } else if (o.status.isActive) {
                            Text(
                                "Book a rider once the order is ready.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    SectionHeader("Timeline")
                    SkCard {
                        KeyValueRow("Created", formatDateTime(o.createdAt))
                        KeyValueRow("Last update", formatDateTime(o.updatedAt))
                        KeyValueRow("Source", o.source.label)
                    }
                    if (o.status.isActive) {
                        SecondaryButton("Cancel order", { confirmCancel = true }, Modifier.fillMaxWidth(), destructive = true)
                    }
                    Spacer(Modifier.height(Spacing.xxl))
                }
                if (confirmCancel) {
                    ConfirmDialog("Cancel ${o.orderNumber}?", "The customer is not notified automatically. Let them know yourself.",
                        "Cancel order", vm::cancel, { confirmCancel = false }, destructive = true, dismissLabel = "Keep order")
                }
                if (bookingSheet) {
                    BookingSheet(o, onDismiss = { bookingSheet = false }) { ref, driver, phone, fare ->
                        vm.recordBooking(ref, driver, phone, fare) { bookingSheet = false }
                    }
                }
            }
        }
    }
}

@Composable
fun BookingSheet(order: Order, onDismiss: () -> Unit, onSave: (String, String, String, String) -> Unit) {
    val d = order.delivery
    var ref by rememberSaveable { mutableStateOf(d?.porterReference.orEmpty()) }
    var driver by rememberSaveable { mutableStateOf(d?.driverName.orEmpty()) }
    var phone by rememberSaveable { mutableStateOf(d?.driverPhone?.let(PhoneValidator::display).orEmpty()) }
    var fare by rememberSaveable { mutableStateOf(d?.farePaise?.let { com.sapnaskitchen.aiagent.core.format.paiseToInput(it) }.orEmpty()) }
    SkBottomSheet(onDismiss = onDismiss, title = "Record Porter booking") {
        InfoBanner("Book the rider in the Porter app first, then save the details here. Nothing is sent to Porter from this app.", StatusTone.Info, icon = Icons.Default.LocalShipping)
        Spacer(Modifier.height(Spacing.md))
        SkTextField(ref, { ref = it }, "Porter order / CRN reference")
        SkTextField(driver, { driver = it }, "Rider name")
        SkTextField(phone, { phone = it }, "Rider phone", keyboardType = KeyboardType.Phone)
        SkTextField(fare, { fare = it }, "Fare", keyboardType = KeyboardType.Decimal, prefix = "₹")
        Spacer(Modifier.height(Spacing.md))
        PrimaryButton("Save booking", { onSave(ref, driver, phone, fare) }, Modifier.fillMaxWidth())
    }
}
