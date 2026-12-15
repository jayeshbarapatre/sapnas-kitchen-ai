package com.sapnaskitchen.aiagent.features.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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
import com.sapnaskitchen.aiagent.core.format.paiseToInput
import com.sapnaskitchen.aiagent.core.format.parseRupeesToPaise
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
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
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.components.tone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.automation.messaging.ChefOrderTicket
import com.sapnaskitchen.aiagent.domain.model.DeliveryPaymentMode
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderEvent
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.AdvanceToDeliveryUseCase
import com.sapnaskitchen.aiagent.domain.usecase.ConfirmDropLocationUseCase
import com.sapnaskitchen.aiagent.domain.usecase.MarkBookingFailedUseCase
import com.sapnaskitchen.aiagent.domain.usecase.RecordCustomerConfirmationUseCase
import com.sapnaskitchen.aiagent.domain.usecase.RecordManualPorterBookingUseCase
import com.sapnaskitchen.aiagent.domain.usecase.SetManualReviewUseCase
import com.sapnaskitchen.aiagent.domain.usecase.SetPriorityRequestUseCase
import com.sapnaskitchen.aiagent.domain.usecase.UpdateOrderStatusUseCase
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data object Missing : LoadState<Nothing>
    data class Ready<T>(val value: T) : LoadState<T>
}

/** What the main button does for each status. */
enum class PrimaryAction { TRANSITION, CUSTOMER_CONFIRMED, ADVANCE_TO_DELIVERY, CHECK_LOCATION, RECORD_BOOKING, RESOLVE_REVIEW }

data class PrimaryStep(val label: String, val action: PrimaryAction, val target: OrderStatus? = null)

fun Order.primaryStep(): PrimaryStep? = when (status) {
    OrderStatus.NEW -> PrimaryStep("Collect details", PrimaryAction.TRANSITION, OrderStatus.COLLECTING_DETAILS)
    OrderStatus.COLLECTING_DETAILS -> PrimaryStep("Details complete — ask customer to confirm", PrimaryAction.TRANSITION, OrderStatus.AWAITING_CONFIRMATION)
    OrderStatus.AWAITING_CONFIRMATION -> PrimaryStep("Customer confirmed", PrimaryAction.CUSTOMER_CONFIRMED)
    OrderStatus.PENDING_OWNER_CONFIRMATION -> if (customerConfirmedAt == null) {
        PrimaryStep("Customer confirmed", PrimaryAction.CUSTOMER_CONFIRMED)
    } else {
        PrimaryStep("Approve order", PrimaryAction.TRANSITION, OrderStatus.CONFIRMED)
    }
    OrderStatus.CONFIRMED -> PrimaryStep("Send to kitchen", PrimaryAction.TRANSITION, OrderStatus.SENT_TO_KITCHEN)
    OrderStatus.SENT_TO_KITCHEN -> PrimaryStep("Start preparing", PrimaryAction.TRANSITION, OrderStatus.PREPARING)
    OrderStatus.PREPARING -> PrimaryStep("Mark ready", PrimaryAction.TRANSITION, OrderStatus.READY)
    OrderStatus.READY -> PrimaryStep("Check drop location & continue", PrimaryAction.ADVANCE_TO_DELIVERY)
    OrderStatus.LOCATION_VALIDATION -> PrimaryStep("Confirm drop location", PrimaryAction.CHECK_LOCATION)
    OrderStatus.AWAITING_BOOKING, OrderStatus.BOOKING_FAILED, OrderStatus.BOOKING_IN_PROGRESS ->
        PrimaryStep(if (deliveries.isEmpty()) "Record rider booking" else "Record new booking", PrimaryAction.RECORD_BOOKING)
    OrderStatus.BOOKED -> PrimaryStep("Mark picked up", PrimaryAction.TRANSITION, OrderStatus.PICKED_UP)
    OrderStatus.PICKED_UP -> PrimaryStep("Mark delivered", PrimaryAction.TRANSITION, OrderStatus.DELIVERED)
    OrderStatus.NEEDS_MANUAL_REVIEW -> PrimaryStep("Resolve review", PrimaryAction.RESOLVE_REVIEW)
    OrderStatus.DELIVERED, OrderStatus.CANCELLED -> null
}

/** Shared order actions, reused by Order details, Kitchen and Porter screens. */
class OrderActions @Inject constructor(
    private val updateStatus: UpdateOrderStatusUseCase,
    private val recordBooking: RecordManualPorterBookingUseCase,
    private val customerConfirmed: RecordCustomerConfirmationUseCase,
    private val advanceToDelivery: AdvanceToDeliveryUseCase,
) {
    private fun ActionResult.text(success: String) = when (this) {
        ActionResult.Success -> success
        is ActionResult.Blocked -> message
    }

    /** Runs the simple forward step (used by Kitchen and Porter queues too). */
    suspend fun advance(order: Order): String {
        val step = order.primaryStep() ?: return "This order is already complete."
        return when (step.action) {
            PrimaryAction.TRANSITION -> {
                val target = step.target!!
                val r = updateStatus(order.id, target)
                if (r == ActionResult.Success && target == OrderStatus.READY) {
                    // Ready → validate location before any booking work.
                    advanceToDelivery(order.id).text("${order.orderNumber}: ready")
                } else r.text("${order.orderNumber}: ${target.label}")
            }
            PrimaryAction.CUSTOMER_CONFIRMED -> customerConfirmed(order.id).text("${order.orderNumber}: customer confirmation recorded")
            PrimaryAction.ADVANCE_TO_DELIVERY -> advanceToDelivery(order.id, "OWNER").text("${order.orderNumber}: location checked")
            else -> "Open the order to continue."
        }
    }

    suspend fun transition(order: Order, target: OrderStatus, note: String = ""): String =
        updateStatus(order.id, target, note).text("${order.orderNumber}: ${target.label}")

    suspend fun cancel(order: Order, reason: String): String =
        if (reason.isBlank()) "Enter a reason for cancelling." else transition(order, OrderStatus.CANCELLED, reason.trim())

    suspend fun recordBooking(
        orderId: Long, reference: String, driver: String, driverPhone: String, fare: String,
        paymentMode: DeliveryPaymentMode = DeliveryPaymentMode.NOT_RECORDED,
        trackingUrl: String = "",
    ): ActionResult {
        val farePaise = if (fare.isBlank()) null else parseRupeesToPaise(fare) ?: return ActionResult.Blocked("Fare is not a valid amount.")
        return recordBooking(orderId, reference, driver, driverPhone, farePaise, paymentMode, trackingUrl)
    }
}

data class OrderDetailUi(val order: Order, val events: List<OrderEvent>)

@HiltViewModel
class OrderDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    repository: OrderRepository,
    private val actions: OrderActions,
    private val conversations: ConversationRepository,
    private val setManualReview: SetManualReviewUseCase,
    private val setPriority: SetPriorityRequestUseCase,
    private val confirmLocation: ConfirmDropLocationUseCase,
    private val markFailed: MarkBookingFailedUseCase,
    private val geocoder: com.sapnaskitchen.aiagent.integrations.maps.GeocodingClient,
    private val messaging: com.sapnaskitchen.aiagent.automation.messaging.MessagingAutomation,
    messagingRepo: com.sapnaskitchen.aiagent.domain.repository.MessagingRepository,
    settingsRepository: SettingsRepository,
    private val paymentWorkflow: com.sapnaskitchen.aiagent.domain.usecase.PaymentWorkflowUseCases,
    paymentRepository: com.sapnaskitchen.aiagent.domain.repository.PaymentRepository,
) : ViewModel() {
    private val orderId = savedStateHandle.toRoute<Route.OrderDetail>().orderId

    val ownerSettings = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OwnerSettings())

    /** Automated WhatsApp messages for this order (payment QR, tracking link) with their real results. */
    val autoMessages = messagingRepo.observeMessagesForOrder(orderId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val paymentRecords = paymentRepository.observeForOrder(orderId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun generatePaymentQr() = viewModelScope.launch {
        report(paymentWorkflow.generatePaymentQrForOrder(orderId, "OWNER"), "Payment QR prepared for customer")
    }

    fun submitScreenshot(note: String) = viewModelScope.launch {
        report(paymentWorkflow.submitScreenshotForReview(orderId, note), "Screenshot logged — verify TX ID before marking Paid")
    }

    fun verifyPaymentTx(txId: String, rupeesInput: String) = viewModelScope.launch {
        val paise = parseRupeesToPaise(rupeesInput) ?: current()?.totalPaise ?: -1L
        report(
            paymentWorkflow.verifyPayment(
                orderId = orderId,
                transactionId = txId,
                amountPaise = paise,
                method = com.sapnaskitchen.aiagent.domain.model.PaymentMethod.MANUAL_RECONCILED,
                verifiedBy = "OWNER",
            ),
            "Payment verified & recorded",
        )
    }

    fun failPayment(reason: String) = viewModelScope.launch {
        report(paymentWorkflow.markPaymentFailed(orderId, reason), "Payment marked failed; alert raised")
    }

    fun resendQr() = viewModelScope.launch {
        _messages.send(com.sapnaskitchen.aiagent.features.messaging.MessagingAutomationViewModel.describe(messaging.resendQrManually(orderId)))
    }

    fun resendTracking() = viewModelScope.launch {
        _messages.send(com.sapnaskitchen.aiagent.features.messaging.MessagingAutomationViewModel.describe(messaging.resendTrackingManually(orderId)))
    }

    fun retryMessage(id: Long) = viewModelScope.launch {
        _messages.send(com.sapnaskitchen.aiagent.features.messaging.MessagingAutomationViewModel.describe(messaging.retry(id)))
    }

    val state = combine(repository.observeOrder(orderId), repository.observeEvents(orderId)) { o, events ->
        if (o == null) LoadState.Missing else LoadState.Ready(OrderDetailUi(o, events))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _openConversation = Channel<Long>(Channel.BUFFERED)
    val openConversation = _openConversation.receiveAsFlow()

    private fun current() = (state.value as? LoadState.Ready)?.value?.order

    private suspend fun report(r: ActionResult, success: String) = _messages.send(
        when (r) { ActionResult.Success -> success; is ActionResult.Blocked -> r.message },
    )

    fun advance() = viewModelScope.launch { current()?.let { _messages.send(actions.advance(it)) } }
    fun transition(target: OrderStatus, note: String = "") = viewModelScope.launch {
        current()?.let { _messages.send(actions.transition(it, target, note)) }
    }
    fun cancel(reason: String) = viewModelScope.launch { current()?.let { _messages.send(actions.cancel(it, reason)) } }

    fun recordBooking(reference: String, driver: String, phone: String, fare: String, payment: DeliveryPaymentMode, tracking: String, onDone: () -> Unit) =
        viewModelScope.launch {
            when (val r = actions.recordBooking(orderId, reference, driver, phone, fare, payment, tracking)) {
                ActionResult.Success -> { _messages.send("Booking details saved"); onDone() }
                is ActionResult.Blocked -> _messages.send(r.message)
            }
        }

    fun bookingFailed(reason: String, onDone: () -> Unit) = viewModelScope.launch {
        val r = markFailed(orderId, reason)
        report(r, "Booking marked as failed. Record a new booking when ready.")
        if (r == ActionResult.Success) onDone()
    }

    fun confirmDrop(lat: String, lng: String, onDone: () -> Unit) = viewModelScope.launch {
        val la = lat.trim().ifBlank { null }?.toDoubleOrNull()
        val lo = lng.trim().ifBlank { null }?.toDoubleOrNull()
        if ((lat.isNotBlank() && la == null) || (lng.isNotBlank() && lo == null)) { _messages.send("Coordinates are not valid numbers"); return@launch }
        val r = confirmLocation(orderId, la, lo)
        report(r, "Drop location confirmed")
        if (r == ActionResult.Success) onDone()
    }

    /** Fills coordinates from Google Geocoding. The owner still checks them before confirming. */
    fun lookupCoordinates(address: String, onFound: (Double, Double) -> Unit) = viewModelScope.launch {
        when (val g = geocoder.geocode(address)) {
            is com.sapnaskitchen.aiagent.integrations.maps.GeocodeResult.Found -> {
                onFound(g.latitude, g.longitude)
                _messages.send((if (g.approximate) "Approximate match — confirm with the customer: " else "Found: ") + g.formattedAddress)
            }
            com.sapnaskitchen.aiagent.integrations.maps.GeocodeResult.NotFound -> _messages.send("Google Maps could not find this address. Ask the customer for a location pin.")
            is com.sapnaskitchen.aiagent.integrations.maps.GeocodeResult.Failed -> _messages.send(g.message)
        }
    }

    fun say(text: String) = viewModelScope.launch { _messages.send(text) }

    fun setReview(flag: Boolean) = viewModelScope.launch {
        setManualReview(orderId, flag)
        _messages.send(if (flag) "Flagged for attention" else "Attention flag cleared")
    }

    fun setPriorityRequest(requested: Boolean, note: String) = viewModelScope.launch {
        report(setPriority(orderId, requested, note), if (requested) "Marked PRIORITY_REQUESTED (not guaranteed)" else "Priority request cleared")
    }

    fun openConversation() = viewModelScope.launch {
        val o = current() ?: return@launch
        _openConversation.send(o.conversationId ?: conversations.findOrCreate(o.customerPhone, o.customerName))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrderDetailScreen(
    onBack: () -> Unit,
    onOpenConversation: (Long) -> Unit,
    onEdit: (Long) -> Unit = {},
    vm: OrderDetailViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var cancelDialog by rememberSaveable { mutableStateOf(false) }
    var bookingSheet by rememberSaveable { mutableStateOf(false) }
    var failedDialog by rememberSaveable { mutableStateOf(false) }
    var locationSheet by rememberSaveable { mutableStateOf(false) }
    var reviewSheet by rememberSaveable { mutableStateOf(false) }
    var prioritySheet by rememberSaveable { mutableStateOf(false) }
    var verifyPaymentDialog by rememberSaveable { mutableStateOf(false) }
    var screenshotDialog by rememberSaveable { mutableStateOf(false) }
    var failPaymentDialog by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.openConversation.collect(onOpenConversation) }

    val ui = (state as? LoadState.Ready)?.value
    SkScreen(title = ui?.order?.orderNumber ?: "Order", subtitle = ui?.order?.status?.label, onBack = onBack, messages = vm.messages) { padding ->
        when (state) {
            LoadState.Loading -> LoadingState(Modifier.padding(padding))
            LoadState.Missing -> EmptyState(Icons.Default.SearchOff, "Order not found", "It may have been removed by a backup restore.", Modifier.padding(padding))
            is LoadState.Ready -> {
                val o = ui!!.order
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
                        if (o.dropLatitude != null && o.dropLongitude != null) {
                            Text("Drop: %.5f, %.5f".format(o.dropLatitude, o.dropLongitude), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(Spacing.md))
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            SecondaryButton("Call", { ExternalApps.dial(context, o.customerPhone) }, Modifier.weight(1f), icon = Icons.Default.Call)
                            SecondaryButton("Map", {
                                if (o.dropLatitude != null && o.dropLongitude != null) ExternalApps.openMapsAt(context, o.dropLatitude, o.dropLongitude, o.deliveryAddress)
                                else ExternalApps.openMaps(context, o.deliveryAddress)
                            }, Modifier.weight(1f), icon = Icons.Default.Map)
                            SecondaryButton("Chat", vm::openConversation, Modifier.weight(1f), icon = Icons.Default.Chat)
                        }
                    }
                    StatusBanners(o)
                    o.primaryStep()?.let { step ->
                        PrimaryButton(step.label, {
                            when (step.action) {
                                PrimaryAction.TRANSITION, PrimaryAction.CUSTOMER_CONFIRMED, PrimaryAction.ADVANCE_TO_DELIVERY -> vm.advance()
                                PrimaryAction.CHECK_LOCATION -> locationSheet = true
                                PrimaryAction.RECORD_BOOKING -> bookingSheet = true
                                PrimaryAction.RESOLVE_REVIEW -> reviewSheet = true
                            }
                        }, Modifier.fillMaxWidth(), icon = Icons.Default.Check)
                    }
                    val ownerSettings by vm.ownerSettings.collectAsStateWithLifecycle()
                    if (o.status in OrderStatus.readyEligible && ownerSettings.operatorNumber.isNotBlank()) {
                        SecondaryButton(
                            "Send order to Chef (${PhoneValidator.display(ownerSettings.operatorNumber)})",
                            {
                                val ticket = ChefOrderTicket.format(o, ownerSettings)
                                if (!ExternalApps.openWhatsAppChat(context, ownerSettings.operatorNumber, ticket)) {
                                    vm.say("Could not open WhatsApp on this phone.")
                                }
                            },
                            Modifier.fillMaxWidth(),
                            icon = Icons.Default.Chat,
                        )
                    }
                    if (o.status.isActive) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            if (o.status.isPreConfirmation) {
                                SecondaryButton("Edit order", { onEdit(o.id) }, icon = Icons.Default.Edit)
                            }
                            SecondaryButton(if (o.priorityRequested) "Priority request" else "Early delivery request", { prioritySheet = true })
                            if (o.status != OrderStatus.NEEDS_MANUAL_REVIEW && o.status.canTransitionTo(OrderStatus.NEEDS_MANUAL_REVIEW)) {
                                SecondaryButton("Move to manual review", { vm.transition(OrderStatus.NEEDS_MANUAL_REVIEW, "Owner moved to review") })
                            }
                        }
                        SkCard(contentPadding = PaddingValues(Spacing.sm)) {
                            ToggleRow("Needs manual review", o.needsManualReview, vm::setReview, subtitle = "Keep this order on your attention list")
                        }
                    }
                    SectionHeader("Items")
                    SkCard {
                        o.items.forEach { KeyValueRow("${it.quantity}× ${it.name}", formatRupees(it.lineTotalPaise)) }
                        HorizontalDivider(Modifier.padding(vertical = Spacing.sm))
                        KeyValueRow("Subtotal", formatRupees(o.subtotalPaise))
                        KeyValueRow("Delivery fee", formatRupees(o.deliveryFeePaise))
                        KeyValueRow("Total", formatRupees(o.totalPaise), emphasize = true)
                        Text("Prices are a snapshot from when the order was placed.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (o.notes.isNotBlank()) {
                        SectionHeader("Special instructions")
                        SkCard { Text(o.notes) }
                    }
                    DeliverySection(o, context, onBook = { bookingSheet = true }, onFailed = { failedDialog = true })
                    val paymentRecords by vm.paymentRecords.collectAsStateWithLifecycle()
                    PaymentVerificationSection(
                        o = o,
                        records = paymentRecords,
                        onGenerateQr = vm::generatePaymentQr,
                        onLogScreenshot = { screenshotDialog = true },
                        onVerifyTx = { verifyPaymentDialog = true },
                        onMarkFailed = { failPaymentDialog = true },
                    )
                    val autoMessages by vm.autoMessages.collectAsStateWithLifecycle()
                    WhatsAppMessagesSection(o, autoMessages, onResendQr = vm::resendQr, onResendTracking = vm::resendTracking,
                        onRetry = vm::retryMessage, onAddTracking = { bookingSheet = true })
                    SectionHeader("Timeline")
                    SkCard {
                        KeyValueRow("Enquiry / created", formatDateTime(o.createdAt))
                        o.customerConfirmedAt?.let { KeyValueRow("Customer confirmed", formatDateTime(it)) }
                        o.ownerApprovedAt?.let { KeyValueRow("Owner approved", formatDateTime(it)) }
                        o.confirmedAt?.let { KeyValueRow("Order confirmed", formatDateTime(it)) }
                        o.estimatedDeliveryAt?.let { KeyValueRow("Estimated delivery (approx.)", formatDateTime(it)) }
                        o.readyAt?.let { KeyValueRow("Ready", formatDateTime(it)) }
                        o.deliveredAt?.let { KeyValueRow("Delivered", formatDateTime(it)) }
                        o.cancelledAt?.let { KeyValueRow("Cancelled", formatDateTime(it)) }
                        o.cancelReason?.let { KeyValueRow("Cancel reason", it) }
                        KeyValueRow("Source", o.source.label)
                        if (ui.events.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(vertical = Spacing.sm))
                            ui.events.forEach { e ->
                                Text(
                                    "${formatDateTime(e.at)} · ${e.toStatus.label}" + (if (e.note.isNotBlank()) " — ${e.note}" else "") +
                                        " (${e.actor.lowercase()})",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (o.status.isActive && o.status.canTransitionTo(OrderStatus.CANCELLED)) {
                        SecondaryButton("Cancel order", { cancelDialog = true }, Modifier.fillMaxWidth(), destructive = true)
                    }
                    Spacer(Modifier.height(Spacing.xxl))
                }
                if (cancelDialog) {
                    ReasonDialog(
                        title = "Cancel ${o.orderNumber}?",
                        text = "The customer is not notified automatically. Let them know yourself.",
                        confirm = "Cancel order",
                        onConfirm = { reason -> vm.cancel(reason); cancelDialog = false },
                        onDismiss = { cancelDialog = false },
                    )
                }
                if (bookingSheet) {
                    BookingSheet(o, onDismiss = { bookingSheet = false }) { ref, driver, phone, fare, payment, tracking ->
                        vm.recordBooking(ref, driver, phone, fare, payment, tracking) { bookingSheet = false }
                    }
                }
                if (failedDialog) {
                    ReasonDialog("Booking failed?", "Record what happened (e.g. rider cancelled). You can then book again.", "Mark failed",
                        onConfirm = { reason -> vm.bookingFailed(reason) { failedDialog = false } }, onDismiss = { failedDialog = false })
                }
                if (locationSheet) {
                    LocationSheet(o, onDismiss = { locationSheet = false }, onLookup = vm::lookupCoordinates, onSay = { vm.say(it) }) { lat, lng -> vm.confirmDrop(lat, lng) { locationSheet = false } }
                }
                if (reviewSheet) {
                    ReviewExitSheet(o, onDismiss = { reviewSheet = false }) { target -> vm.transition(target, "Resolved by owner"); reviewSheet = false }
                }
                if (prioritySheet) {
                    PrioritySheet(o, onDismiss = { prioritySheet = false }) { requested, note -> vm.setPriorityRequest(requested, note); prioritySheet = false }
                }
                if (verifyPaymentDialog) {
                    VerifyPaymentDialog(o, onDismiss = { verifyPaymentDialog = false }) { tx, amt ->
                        vm.verifyPaymentTx(tx, amt)
                        verifyPaymentDialog = false
                    }
                }
                if (screenshotDialog) {
                    ReasonDialog(
                        title = "Log payment screenshot",
                        text = "Screenshot upload NEVER marks an order Paid. Verify the transaction ID afterwards.",
                        confirm = "Log for review",
                        onConfirm = { note -> vm.submitScreenshot(note); screenshotDialog = false },
                        onDismiss = { screenshotDialog = false },
                    )
                }
                if (failPaymentDialog) {
                    ReasonDialog(
                        title = "Payment failed?",
                        text = "Enter why payment failed or could not be reconciled.",
                        confirm = "Mark failed",
                        onConfirm = { r -> vm.failPayment(r); failPaymentDialog = false },
                        onDismiss = { failPaymentDialog = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBanners(o: Order) {
    if (o.receivedWhileClosed && o.status.isPreConfirmation) {
        InfoBanner("Received while the kitchen was closed. It is kept pending — confirm only if you can fulfil it.", StatusTone.Warning)
    }
    when (o.status) {
        OrderStatus.AWAITING_CONFIRMATION -> InfoBanner(
            "Waiting for the customer to confirm items, total ${formatRupees(o.totalPaise)} and the drop address. " +
                "Tap \"Customer confirmed\" only after they said yes.", StatusTone.Info,
        )
        OrderStatus.PENDING_OWNER_CONFIRMATION -> InfoBanner("The customer confirmed. Your approval is needed before the kitchen starts.", StatusTone.Warning)
        OrderStatus.LOCATION_VALIDATION -> InfoBanner("Check the drop address before booking a rider (add coordinates if you have them).", StatusTone.Warning)
        OrderStatus.BOOKING_FAILED -> InfoBanner("The last booking failed: ${o.delivery?.failureReason ?: "no details"}. Record a new booking when ready.", StatusTone.Warning)
        OrderStatus.NEEDS_MANUAL_REVIEW -> InfoBanner("This order needs your decision. Choose where it should continue.", StatusTone.Warning)
        else -> Unit
    }
    if (o.priorityRequested && o.status.isActive) {
        InfoBanner("PRIORITY_REQUESTED: ${o.priorityNote.ifBlank { "customer asked for earlier delivery" }}. This is a request — not a promise.", StatusTone.Info)
    }
}

@Composable
private fun DeliverySection(o: Order, context: android.content.Context, onBook: () -> Unit, onFailed: () -> Unit) {
    SectionHeader("Delivery")
    SkCard {
        val d = o.delivery
        Row {
            Text("Porter", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            StatusPill(d?.status?.label ?: "Not booked", d?.status?.tone() ?: StatusTone.Neutral)
        }
        Spacer(Modifier.height(Spacing.sm))
        KeyValueRow("Estimate after confirmation", "≈ " + formatMinutes(o.estimatedDeliveryMinutes))
        if (o.estimatedDeliveryAt == null && o.status.isActive) {
            Text("The delivery estimate starts when the order is confirmed.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        o.deliveries.sortedByDescending { it.attempt }.forEach { b ->
            HorizontalDivider(Modifier.padding(vertical = Spacing.sm))
            KeyValueRow("Booking attempt ${b.attempt}", b.status.label)
            KeyValueRow("Method", b.mode.label)
            b.porterReference?.let { KeyValueRow("Porter reference", it) }
            b.driverName?.let { KeyValueRow("Rider", it) }
            b.driverPhone?.let { KeyValueRow("Rider phone", PhoneValidator.display(it)) }
            b.farePaise?.let { KeyValueRow("Fare", formatRupees(it)) }
            KeyValueRow("Payment", b.paymentMode.label)
            if (b.pickupAddress.isNotBlank()) KeyValueRow("Pickup", b.pickupAddress)
            if (b.dropAddress.isNotBlank()) KeyValueRow("Drop", b.dropAddress)
            b.failureReason?.let { KeyValueRow("Failure", it) }
        }
        if (o.status in OrderStatus.deliveryQueue && o.status != OrderStatus.PICKED_UP) {
            Spacer(Modifier.height(Spacing.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SecondaryButton("Open Porter", { ExternalApps.openPorter(context) }, Modifier.weight(1f), icon = Icons.Default.OpenInNew)
                if (o.status == OrderStatus.BOOKED) {
                    SecondaryButton("Booking failed", onFailed, Modifier.weight(1f))
                }
            }
            if (o.status == OrderStatus.BOOKED) {
                SecondaryButton("Edit booking details", onBook, Modifier.fillMaxWidth().padding(top = Spacing.sm), icon = Icons.Default.EditNote)
            }
        } else if (o.status.isActive && o.status !in OrderStatus.deliveryQueue) {
            Text("Book a rider once the order is ready.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ReasonDialog(title: String, text: String, confirm: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(text)
                SkTextField(reason, { reason = it }, "Reason")
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(reason) }, enabled = reason.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Back") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookingSheet(order: Order, onDismiss: () -> Unit, onSave: (String, String, String, String, DeliveryPaymentMode, String) -> Unit) {
    val d = order.delivery?.takeIf { it.status.isOpen }
    var ref by rememberSaveable { mutableStateOf(d?.porterReference.orEmpty()) }
    var driver by rememberSaveable { mutableStateOf(d?.driverName.orEmpty()) }
    var phone by rememberSaveable { mutableStateOf(d?.driverPhone?.let(PhoneValidator::display).orEmpty()) }
    var fare by rememberSaveable { mutableStateOf(d?.farePaise?.let { paiseToInput(it) }.orEmpty()) }
    var payment by rememberSaveable { mutableStateOf(d?.paymentMode ?: DeliveryPaymentMode.NOT_RECORDED) }
    var tracking by rememberSaveable { mutableStateOf(d?.trackingUrl.orEmpty()) }
    SkBottomSheet(onDismiss = onDismiss, title = if (d == null) "Record Porter booking" else "Edit Porter booking") {
        InfoBanner(
            "Book the rider in the Porter app first (pickup: your kitchen, drop: ${order.deliveryAddress}), then save the details here. " +
                "Nothing is sent to Porter from this app.", StatusTone.Info, icon = Icons.Default.LocalShipping,
        )
        Spacer(Modifier.height(Spacing.md))
        SkTextField(ref, { ref = it }, "Porter order / CRN reference")
        SkTextField(driver, { driver = it }, "Rider name")
        SkTextField(phone, { phone = it }, "Rider phone", keyboardType = KeyboardType.Phone)
        SkTextField(fare, { fare = it }, "Fare", keyboardType = KeyboardType.Decimal, prefix = "₹")
        SkTextField(tracking, { tracking = it }, "Tracking link from Porter (optional)", keyboardType = KeyboardType.Uri,
            supporting = "Paste the https:// tracking link Porter gives for this booking. It is sent to this order's customer only if tracking automation is on.")
        Text("Payment option you chose in the Porter app", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = Spacing.sm))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            DeliveryPaymentMode.entries.forEach { m ->
                FilterChip(selected = payment == m, onClick = { payment = m }, label = {
                    Text(
                        when (m) {
                            DeliveryPaymentMode.NOT_RECORDED -> "Not recorded"
                            DeliveryPaymentMode.CUSTOMER_AT_DROP -> "Customer pays at drop"
                            DeliveryPaymentMode.OWNER_PAID -> "Owner paid"
                        },
                    )
                })
            }
        }
        Spacer(Modifier.height(Spacing.md))
        PrimaryButton("Save booking", { onSave(ref, driver, phone, fare, payment, tracking) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun LocationSheet(
    order: Order,
    onDismiss: () -> Unit,
    onLookup: (String, (Double, Double) -> Unit) -> Unit,
    onSay: (String) -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var lat by rememberSaveable { mutableStateOf(order.dropLatitude?.toString().orEmpty()) }
    var lng by rememberSaveable { mutableStateOf(order.dropLongitude?.toString().orEmpty()) }
    var link by rememberSaveable { mutableStateOf("") }
    SkBottomSheet(onDismiss = onDismiss, title = "Confirm drop location") {
        Text(order.deliveryAddress, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(Spacing.sm))
        InfoBanner("Check the address with the customer. Coordinates are optional but enable the service-radius check.", StatusTone.Info)
        Spacer(Modifier.height(Spacing.sm))
        SkTextField(link, { link = it }, "Paste location link or \"lat, lng\"", supporting = "e.g. a Google Maps link the customer shared on WhatsApp")
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecondaryButton("Use link", {
                val p = com.sapnaskitchen.aiagent.integrations.maps.LocationLinkParser.parse(link)
                if (p != null) { lat = p.first.toString(); lng = p.second.toString() } else onSay("No coordinates found in that text.")
            }, enabled = link.isNotBlank())
            SecondaryButton("Find from address", { onLookup(order.deliveryAddress) { a, b -> lat = a.toString(); lng = b.toString() } })
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SkTextField(lat, { lat = it }, "Latitude", keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f))
            SkTextField(lng, { lng = it }, "Longitude", keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(Spacing.md))
        PrimaryButton("Address checked — continue", { onConfirm(lat, lng) }, Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewExitSheet(order: Order, onDismiss: () -> Unit, onPick: (OrderStatus) -> Unit) {
    SkBottomSheet(onDismiss = onDismiss, title = "Continue order as…") {
        Text("Pick where ${order.orderNumber} should continue. Confirming still requires the customer's confirmation.",
            style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(Spacing.md))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            OrderStatus.reviewExits.forEach { s -> SecondaryButton(s.label, { onPick(s) }, destructive = s == OrderStatus.CANCELLED) }
        }
    }
}

@Composable
private fun PrioritySheet(order: Order, onDismiss: () -> Unit, onSave: (Boolean, String) -> Unit) {
    var requested by rememberSaveable { mutableStateOf(order.priorityRequested) }
    var note by rememberSaveable { mutableStateOf(order.priorityNote) }
    SkBottomSheet(onDismiss = onDismiss, title = "Early delivery request") {
        InfoBanner("Recorded as PRIORITY_REQUESTED. The estimate does not change and nothing is promised to the customer.", StatusTone.Info)
        ToggleRow("Customer asked for earlier delivery", requested, { requested = it })
        if (requested) SkTextField(note, { note = it }, "What did they ask for?")
        Spacer(Modifier.height(Spacing.md))
        PrimaryButton("Save", { onSave(requested, note) }, Modifier.fillMaxWidth())
    }
}


/** Payment QR / tracking-link messages for this order, plus manual resend. Payment status is never changed here. */
@Composable
private fun WhatsAppMessagesSection(
    o: Order,
    messages: List<com.sapnaskitchen.aiagent.domain.model.AutoMessage>,
    onResendQr: () -> Unit,
    onResendTracking: () -> Unit,
    onRetry: (Long) -> Unit,
    onAddTracking: () -> Unit,
) {
    val d = o.delivery
    val booked = d != null && (d.status == com.sapnaskitchen.aiagent.domain.model.DeliveryStatus.BOOKED ||
        d.status == com.sapnaskitchen.aiagent.domain.model.DeliveryStatus.PICKED_UP)
    SectionHeader("WhatsApp messages")
    SkCard {
        if (booked) {
            KeyValueRow("Tracking link", d?.trackingUrl ?: "Not added")
        }
        if (messages.isEmpty()) {
            Text("No automated messages for this order yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        messages.forEach { m ->
            Row(Modifier.padding(vertical = 2.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.type.label, style = MaterialTheme.typography.bodyMedium)
                    Text(formatDateTime(m.createdAt) + (m.error?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall,
                        color = if (m.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3)
                }
                StatusPill(m.status.name, when (m.status) {
                    com.sapnaskitchen.aiagent.domain.model.AutoMessageStatus.SENT -> StatusTone.Success
                    com.sapnaskitchen.aiagent.domain.model.AutoMessageStatus.FAILED -> StatusTone.Danger
                    else -> StatusTone.Warning
                })
            }
            if (m.status != com.sapnaskitchen.aiagent.domain.model.AutoMessageStatus.SENT) {
                SecondaryButton("Retry", { onRetry(m.id) }, Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (o.status != OrderStatus.CANCELLED && o.confirmedAt != null) {
                SecondaryButton("Resend payment QR", onResendQr, Modifier.weight(1f))
            }
            if (booked) {
                if (d?.trackingUrl != null) SecondaryButton("Resend tracking", onResendTracking, Modifier.weight(1f))
                else SecondaryButton("Add tracking link", onAddTracking, Modifier.weight(1f))
            }
        }
        Text("Sending the QR does not mark the order as paid.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.xs))
    }
}

@Composable
private fun PaymentVerificationSection(
    o: Order,
    records: List<com.sapnaskitchen.aiagent.domain.model.PaymentRecord>,
    onGenerateQr: () -> Unit,
    onLogScreenshot: () -> Unit,
    onVerifyTx: () -> Unit,
    onMarkFailed: () -> Unit,
) {
    val payTone = when (o.paymentStatus) {
        com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.PAID_VERIFIED -> StatusTone.Success
        com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.PAYMENT_FAILED -> StatusTone.Danger
        com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.SCREENSHOT_SUBMITTED,
        com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.QR_SENT -> StatusTone.Warning
        else -> StatusTone.Neutral
    }
    SectionHeader("Payment & Verification")
    SkCard {
        Row {
            Text("Payment status", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            StatusPill(o.paymentStatus.label, payTone)
        }
        Spacer(Modifier.height(Spacing.sm))
        KeyValueRow("Order amount", formatRupees(o.totalPaise))
        KeyValueRow("Verified paid", formatRupees(o.paidAmountPaise), emphasize = true)
        o.paymentReference?.let { KeyValueRow("Transaction ID", it) }
        o.paymentVerifiedAt?.let { KeyValueRow("Verified at", formatDateTime(it)) }
        if (records.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = Spacing.sm))
            records.forEach { rec ->
                Text(
                    "${rec.method.label} · ${rec.status.label} · ${formatRupees(rec.amountPaise)}" +
                        (rec.gatewayTransactionId?.let { " · TX $it" } ?: "") +
                        (rec.screenshotNote?.let { " · Shot: $it" } ?: "") +
                        (rec.failureReason?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
        if (o.paymentStatus != com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.PAID_VERIFIED && o.status != OrderStatus.CANCELLED) {
            Spacer(Modifier.height(Spacing.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SecondaryButton("Generate QR", onGenerateQr, Modifier.weight(1f))
                SecondaryButton("Log screenshot", onLogScreenshot, Modifier.weight(1f))
            }
            Spacer(Modifier.height(Spacing.xs))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                PrimaryButton("Verify TX ID", onVerifyTx, Modifier.weight(1f))
                SecondaryButton("Mark failed", onMarkFailed, Modifier.weight(1f), destructive = true)
            }
            Text(
                "Only verified transactions count in dashboard turnover. Screenshot review stays Unpaid until reconciled.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
    }
}

@Composable
private fun VerifyPaymentDialog(order: Order, onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var txId by rememberSaveable { mutableStateOf("") }
    var amountRupees by rememberSaveable { mutableStateOf((order.totalPaise / 100L).toString()) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Verify payment · ${order.orderNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text("Enter the gateway or bank UPI transaction reference to mark Paid.", style = MaterialTheme.typography.bodySmall)
                SkTextField(txId, { txId = it }, "Transaction ID (e.g. UTR / pay_...)")
                SkTextField(amountRupees, { amountRupees = it }, "Amount received (₹)", keyboardType = KeyboardType.Number)
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                enabled = txId.trim().length >= 4,
                onClick = { onConfirm(txId.trim(), amountRupees.trim()) },
            ) { Text("Verify Paid") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
