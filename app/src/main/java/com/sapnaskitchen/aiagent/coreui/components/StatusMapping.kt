package com.sapnaskitchen.aiagent.coreui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.ui.graphics.vector.ImageVector
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.ConnectionState
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.OrderStatus

fun KitchenStatus.tone() = when (this) {
    KitchenStatus.OPEN -> StatusTone.Success
    KitchenStatus.CLOSED -> StatusTone.Neutral
    KitchenStatus.NEEDS_OWNER_SETUP -> StatusTone.Warning
}

fun AiStatus.tone() = when (this) {
    AiStatus.ACTIVE -> StatusTone.Success
    AiStatus.PAUSED -> StatusTone.Warning
}

fun ConnectionState.tone() = when (this) {
    ConnectionState.CONNECTED -> StatusTone.Success
    ConnectionState.FAILED -> StatusTone.Danger
    ConnectionState.NOT_TESTED, ConnectionState.TESTING -> StatusTone.Info
    ConnectionState.NOT_CONFIGURED -> StatusTone.Neutral
}

fun OrderStatus.tone() = when (this) {
    OrderStatus.NEW, OrderStatus.COLLECTING_DETAILS -> StatusTone.Neutral
    OrderStatus.AWAITING_CONFIRMATION, OrderStatus.PENDING_OWNER_CONFIRMATION -> StatusTone.Warning
    OrderStatus.CONFIRMED, OrderStatus.SENT_TO_KITCHEN, OrderStatus.PREPARING -> StatusTone.Info
    OrderStatus.READY, OrderStatus.LOCATION_VALIDATION, OrderStatus.AWAITING_BOOKING,
    OrderStatus.BOOKING_IN_PROGRESS, OrderStatus.BOOKED, OrderStatus.PICKED_UP -> StatusTone.Info
    OrderStatus.DELIVERED -> StatusTone.Success
    OrderStatus.NEEDS_MANUAL_REVIEW, OrderStatus.BOOKING_FAILED -> StatusTone.Warning
    OrderStatus.CANCELLED -> StatusTone.Danger
}

fun DeliveryStatus.tone() = when (this) {
    DeliveryStatus.NOT_BOOKED -> StatusTone.Neutral
    DeliveryStatus.BOOKING_IN_PROGRESS, DeliveryStatus.BOOKED, DeliveryStatus.PICKED_UP -> StatusTone.Info
    DeliveryStatus.FAILED -> StatusTone.Warning
    DeliveryStatus.DELIVERED -> StatusTone.Success
    DeliveryStatus.CANCELLED -> StatusTone.Danger
}

fun IntegrationType.icon(): ImageVector = when (this) {
    IntegrationType.OPENAI -> Icons.Default.SmartToy
    IntegrationType.GEMINI -> com.sapnaskitchen.aiagent.coreui.icons.SkIcons.Sparkle
    IntegrationType.MAPS -> Icons.Default.Map
    IntegrationType.WHATSAPP -> Icons.Default.Chat
    IntegrationType.PORTER -> Icons.Default.LocalShipping
    IntegrationType.BACKEND -> Icons.Default.Cloud
}

/**
 * Owner-facing grouping of the detailed workflow statuses into the seven buckets used on order cards
 * (New, Confirmed, Preparing, Ready, Delivery pending, Delivered, Cancelled). Display only — workflow logic is untouched.
 */
enum class OrderStage(val label: String, val tone: StatusTone) {
    NEW("New", StatusTone.Warning),
    CONFIRMED("Confirmed", StatusTone.Info),
    PREPARING("Preparing", StatusTone.Info),
    READY("Ready", StatusTone.Success),
    DELIVERY_PENDING("Delivery pending", StatusTone.Info),
    DELIVERED("Delivered", StatusTone.Success),
    CANCELLED("Cancelled", StatusTone.Danger),
}

fun OrderStatus.stage(): OrderStage = when (this) {
    OrderStatus.NEW, OrderStatus.COLLECTING_DETAILS, OrderStatus.AWAITING_CONFIRMATION,
    OrderStatus.PENDING_OWNER_CONFIRMATION, OrderStatus.NEEDS_MANUAL_REVIEW -> OrderStage.NEW
    OrderStatus.CONFIRMED, OrderStatus.SENT_TO_KITCHEN -> OrderStage.CONFIRMED
    OrderStatus.PREPARING -> OrderStage.PREPARING
    OrderStatus.READY -> OrderStage.READY
    OrderStatus.LOCATION_VALIDATION, OrderStatus.AWAITING_BOOKING, OrderStatus.BOOKING_IN_PROGRESS,
    OrderStatus.BOOKED, OrderStatus.PICKED_UP, OrderStatus.BOOKING_FAILED -> OrderStage.DELIVERY_PENDING
    OrderStatus.DELIVERED -> OrderStage.DELIVERED
    OrderStatus.CANCELLED -> OrderStage.CANCELLED
}
