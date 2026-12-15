package com.sapnaskitchen.aiagent.domain.usecase

import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.model.PaymentMethod
import com.sapnaskitchen.aiagent.domain.model.PaymentRecord
import com.sapnaskitchen.aiagent.domain.model.PaymentRecordStatus
import com.sapnaskitchen.aiagent.domain.model.TakeoverReason
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.MessagingRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.PaymentRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Payment event bridge into notifications/takeovers without introducing circular DI dependencies.
 */
interface PaymentEventSink {
    suspend fun onPaymentQrSent(order: Order, qrPayload: String)
    suspend fun onPaymentVerified(order: Order, transactionId: String, amountPaise: Long)
    suspend fun onPaymentFailed(order: Order, reason: String)
}

@Singleton
class PaymentWorkflowUseCases @Inject constructor(
    private val payments: PaymentRepository,
    private val orders: OrderRepository,
    private val messaging: MessagingRepository,
    private val settingsRepository: SettingsRepository,
    private val audit: AuditRepository,
    private val clock: Clock,
    private val eventSink: PaymentEventSink? = null,
    private val takeover: com.sapnaskitchen.aiagent.automation.takeover.TakeoverCoordinator? = null,
) {
    /**
     * Generates an order-specific UPI payment request / QR payload associated with [orderId] and exact [Order.totalPaise].
     * Prevents duplicate QR payment records for the same order unless retrying after failure.
     */
    suspend fun generatePaymentQrForOrder(orderId: Long, actor: String = "SYSTEM"): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        if (order.status == OrderStatus.CANCELLED) return ActionResult.Blocked("Cancelled orders cannot request payment.")
        if (order.paymentStatus == OrderPaymentStatus.PAID_VERIFIED) {
            return ActionResult.Blocked("Order ${order.orderNumber} is already verified as Paid.")
        }
        val activeQr = messaging.activeQr()
        val settings = settingsRepository.settings.first()
        val payee = (activeQr?.payeeName?.takeIf { it.isNotBlank() } ?: settings.businessName).trim()
        val upiId = activeQr?.upiId?.trim().orEmpty()
        val rupeesDecimal = String.format(java.util.Locale.US, "%.2f", order.totalPaise / 100.0)
        if (upiId.isBlank()) {
            // Without a UPI ID there is nothing the customer can pay: never record or announce a "QR sent".
            audit.log(AuditCategory.PAYMENT, "Payment QR not created for ${order.orderNumber}", "No active UPI payment QR is set up · $actor")
            return ActionResult.Blocked("Set up a UPI payment QR (UPI ID) before requesting payment for ${order.orderNumber}.")
        }
        val payload =
            "upi://pay?pa=${enc(upiId)}&pn=${enc(payee)}&am=$rupeesDecimal&cu=INR&tn=${enc("Order ${order.orderNumber}")}&tr=${enc(order.orderNumber)}"

        val now = clock.now()
        val key = "qr:${order.id}:${order.totalPaise}"
        val existing = payments.findByDedupeKey(key)
        if (existing == null) {
            payments.insert(
                PaymentRecord(
                    orderId = order.id,
                    orderNumber = order.orderNumber,
                    customerPhone = order.customerPhone,
                    amountPaise = order.totalPaise,
                    method = PaymentMethod.UPI_QR,
                    status = PaymentRecordStatus.QR_SENT,
                    qrPayload = payload,
                    dedupeKey = key,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
        if (order.paymentStatus == OrderPaymentStatus.UNPAID) {
            payments.updateOrderPayment(order.id, OrderPaymentStatus.QR_SENT, order.paidAmountPaise, null, existing?.gatewayTransactionId)
        }
        audit.log(AuditCategory.PAYMENT, "Payment QR prepared for ${order.orderNumber}", "${formatRupees(order.totalPaise)} · $actor")
        eventSink?.onPaymentQrSent(order, payload)
        return ActionResult.Success
    }

    /**
     * Screenshot fallback: NEVER marks an order PAID_VERIFIED solely because a screenshot was uploaded.
     * Places the payment in SCREENSHOT_SUBMITTED / SCREENSHOT_REVIEW until verified transaction reconciliation completes.
     */
    suspend fun submitScreenshotForReview(orderId: Long, note: String): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        if (order.status == OrderStatus.CANCELLED) return ActionResult.Blocked("Order is cancelled.")
        if (order.paymentStatus == OrderPaymentStatus.PAID_VERIFIED) {
            return ActionResult.Blocked("Order ${order.orderNumber} is already verified Paid.")
        }
        val cleanNote = note.trim().ifBlank { "Customer uploaded payment screenshot" }
        val now = clock.now()
        val latest = payments.latestForOrder(order.id)
        if (latest != null && latest.status != PaymentRecordStatus.FAILED) {
            payments.update(latest.copy(status = PaymentRecordStatus.SCREENSHOT_REVIEW, screenshotNote = cleanNote, updatedAt = now))
        } else {
            payments.insert(
                PaymentRecord(
                    orderId = order.id,
                    orderNumber = order.orderNumber,
                    customerPhone = order.customerPhone,
                    amountPaise = order.totalPaise,
                    method = PaymentMethod.UPI_QR,
                    status = PaymentRecordStatus.SCREENSHOT_REVIEW,
                    screenshotNote = cleanNote,
                    dedupeKey = "shot:${order.id}:$now",
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
        payments.updateOrderPayment(order.id, OrderPaymentStatus.SCREENSHOT_SUBMITTED, 0L, null, latest?.gatewayTransactionId)
        audit.log(
            AuditCategory.PAYMENT,
            "Payment screenshot logged for review (${order.orderNumber})",
            "Order stays Unpaid/Review until gateway or bank transaction ID is verified. Note: $cleanNote",
        )
        return ActionResult.Success
    }

    /**
     * Verifies a payment via official payment gateway webhook payload or verified bank/UPI transaction ID.
     * Prevents duplicate transaction IDs and rejects amount mismatches.
     */
    suspend fun verifyPayment(
        orderId: Long,
        transactionId: String,
        amountPaise: Long,
        method: PaymentMethod = PaymentMethod.MANUAL_RECONCILED,
        verifiedBy: String = "OWNER",
    ): ActionResult {
        val cleanTx = transactionId.trim()
        if (cleanTx.length < 4) return ActionResult.Blocked("Enter a valid gateway or bank transaction ID (min 4 chars).")
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        if (order.status == OrderStatus.CANCELLED) return ActionResult.Blocked("Cannot verify payment for a cancelled order.")

        payments.findByGatewayTxId(cleanTx)?.let { dup ->
            if (dup.status == PaymentRecordStatus.VERIFIED) {
                return ActionResult.Blocked("Transaction ID $cleanTx was already verified on order ${dup.orderNumber}.")
            }
        }
        if (amountPaise != order.totalPaise) {
            val reason = "Amount mismatch: received ${formatRupees(amountPaise)}, expected ${formatRupees(order.totalPaise)}."
            markPaymentFailedInternal(order, cleanTx, reason)
            return ActionResult.Blocked(reason)
        }

        val now = clock.now()
        val latest = payments.latestForOrder(order.id)
        if (latest != null && latest.status != PaymentRecordStatus.FAILED) {
            payments.update(
                latest.copy(
                    method = method,
                    status = PaymentRecordStatus.VERIFIED,
                    gatewayTransactionId = cleanTx,
                    failureReason = null,
                    verifiedAt = now,
                    verifiedBy = verifiedBy,
                    updatedAt = now,
                ),
            )
        } else {
            payments.insert(
                PaymentRecord(
                    orderId = order.id,
                    orderNumber = order.orderNumber,
                    customerPhone = order.customerPhone,
                    amountPaise = amountPaise,
                    method = method,
                    status = PaymentRecordStatus.VERIFIED,
                    gatewayTransactionId = cleanTx,
                    dedupeKey = "tx:$cleanTx",
                    verifiedAt = now,
                    verifiedBy = verifiedBy,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
        payments.updateOrderPayment(order.id, OrderPaymentStatus.PAID_VERIFIED, amountPaise, now, cleanTx)
        audit.log(
            AuditCategory.PAYMENT,
            "Payment verified for ${order.orderNumber}",
            "${formatRupees(amountPaise)} · TX: $cleanTx · By: $verifiedBy",
        )
        eventSink?.onPaymentVerified(order, cleanTx, amountPaise)
        return ActionResult.Success
    }

    /**
     * Parses a sandbox/gateway webhook JSON:
     * {"event":"payment.captured","order_number":"SK-...","transaction_id":"pay_123","amount_paise":25000,"status":"CAPTURED"}
     */
    suspend fun processGatewayWebhookJson(
        rawJson: String,
        method: PaymentMethod = PaymentMethod.GATEWAY_WEBHOOK,
        verifiedBy: String = "GATEWAY_WEBHOOK",
    ): ActionResult {
        val obj = runCatching { Json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return ActionResult.Blocked("Invalid payment webhook JSON payload.")
        val orderNumber = obj["order_number"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: return ActionResult.Blocked("Webhook missing order_number.")
        val txId = obj["transaction_id"]?.jsonPrimitive?.contentOrNull?.trim()
            ?: return ActionResult.Blocked("Webhook missing transaction_id.")
        val status = obj["status"]?.jsonPrimitive?.contentOrNull?.uppercase()?.trim().orEmpty()
        val amountPaise = obj["amount_paise"]?.jsonPrimitive?.longOrNull ?: -1L

        val order = orders.findByOrderNumber(orderNumber)
            ?: return ActionResult.Blocked("Order $orderNumber not found for payment webhook.")
        return when (status) {
            "CAPTURED", "PAID", "SUCCESS", "VERIFIED" ->
                verifyPayment(order.id, txId, amountPaise, method, verifiedBy)
            "FAILED", "ERROR", "DECLINED" -> {
                val reason = obj["failure_reason"]?.jsonPrimitive?.contentOrNull ?: "Gateway reported payment $status"
                markPaymentFailedInternal(order, txId, reason)
                ActionResult.Blocked(reason)
            }
            else -> ActionResult.Blocked("Unsupported payment webhook status: $status")
        }
    }

    suspend fun markPaymentFailed(orderId: Long, reason: String): ActionResult {
        val order = orders.getOrder(orderId) ?: return ActionResult.Blocked("Order not found.")
        val clean = reason.trim().ifBlank { "Payment verification failed" }
        markPaymentFailedInternal(order, order.paymentReference, clean)
        return ActionResult.Success
    }

    private suspend fun markPaymentFailedInternal(order: Order, txId: String?, reason: String) {
        val now = clock.now()
        val latest = payments.latestForOrder(order.id)
        if (latest != null && latest.status != PaymentRecordStatus.VERIFIED) {
            payments.update(
                latest.copy(
                    status = PaymentRecordStatus.FAILED,
                    gatewayTransactionId = txId ?: latest.gatewayTransactionId,
                    failureReason = reason,
                    updatedAt = now,
                ),
            )
        } else {
            payments.insert(
                PaymentRecord(
                    orderId = order.id,
                    orderNumber = order.orderNumber,
                    customerPhone = order.customerPhone,
                    amountPaise = order.totalPaise,
                    method = PaymentMethod.GATEWAY_WEBHOOK,
                    status = PaymentRecordStatus.FAILED,
                    gatewayTransactionId = txId?.takeIf { it.isNotBlank() },
                    dedupeKey = "fail:${order.id}:$now",
                    failureReason = reason,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
        }
        payments.updateOrderPayment(order.id, OrderPaymentStatus.PAYMENT_FAILED, 0L, null, txId)
        audit.log(AuditCategory.PAYMENT, "Payment failed for ${order.orderNumber}", reason)
        eventSink?.onPaymentFailed(order, reason)
        order.conversationId?.let { cid ->
            takeover?.triggerTakeover(
                conversationId = cid,
                reason = TakeoverReason.PAYMENT_VERIFICATION_FAILED,
                reasonDetail = reason,
                lastCustomerMessage = "",
                lastCompletedStep = "Payment verification for ${order.orderNumber}",
                requiredAction = "Reconcile payment or contact customer ${order.customerPhone}",
                orderId = order.id,
                incidentKey = "pay-fail:${order.id}:${txId ?: clock.now() / 60_000L}",
            )
        }
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
}
