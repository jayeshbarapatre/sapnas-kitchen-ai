package com.sapnaskitchen.aiagent.integrations.backend

import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.Delivery
import com.sapnaskitchen.aiagent.domain.model.DeliveryBookingMode
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.MenuAddon
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.MenuVariant
import com.sapnaskitchen.aiagent.domain.model.MessageAuthor
import com.sapnaskitchen.aiagent.domain.model.MessageDirection
import com.sapnaskitchen.aiagent.domain.model.MessageSource
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.NotificationCategory
import com.sapnaskitchen.aiagent.domain.model.NotificationDeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.NotificationPriority
import com.sapnaskitchen.aiagent.domain.model.OrderItem
import com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OutgoingState
import com.sapnaskitchen.aiagent.domain.model.OwnerNotification
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.model.PaymentMethod
import com.sapnaskitchen.aiagent.domain.model.PaymentRecord
import com.sapnaskitchen.aiagent.domain.model.PaymentRecordStatus
import com.sapnaskitchen.aiagent.domain.model.TakeoverIncident
import com.sapnaskitchen.aiagent.domain.model.TakeoverReason
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConnectionTester
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.IntegrationStatusRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.OwnerNotificationRepository
import com.sapnaskitchen.aiagent.domain.repository.PaymentRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.repository.TakeoverRepository
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.httpFailure
import com.sapnaskitchen.aiagent.integrations.common.networkFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class BackendSetupStatus(
    val dryRun: Boolean = true,
    val ownerAuthConfigured: Boolean = false,
    val whatsAppCloudConfigured: Boolean = false,
    val webhookVerificationReady: Boolean = false,
    val aiConfigured: Boolean = false,
    val aiProvider: String = "GEMINI",
    val googleMapsConfigured: Boolean = false,
    val porterConfigured: Boolean = false,
    val paymentWebhookConfigured: Boolean = false,
    val upiQrConfigured: Boolean = false,
    val fcmConfigured: Boolean = false,
    val businessName: String = "Sapna's Kitchen",
    val businessWhatsAppNumber: String = "+918866021829",
    val chefWhatsAppNumber: String = "+917490070723",
    val pickupAddress: String = "",
    val googleMapsUrl: String = "",
    val integrationStatuses: Map<String, String> = emptyMap(),
    val missingCredentials: List<String> = emptyList(),
    val requiredMetaApprovals: List<String> = emptyList(),
)

data class BackendSyncUiState(
    val syncing: Boolean = false,
    val lastSyncedAt: Long? = null,
    val lastSummary: String = "Backend not configured yet",
    val setupStatus: BackendSetupStatus? = null,
    val connected: Boolean = false,
)

class BackendConnectionTester @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val settingsRepository: SettingsRepository,
) : ConnectionTester {
    override val type = IntegrationType.BACKEND

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun test(): ConnectionTestResult {
        val baseUrl = settingsRepository.integrationConfig.first().backendBaseUrl.trim().trimEnd('/')
        if (baseUrl.isBlank()) return ConnectionTestResult(false, "Cloud backend URL is missing.")
        val token = credentials.get(CredentialKey.BACKEND_API_TOKEN)
            ?: return ConnectionTestResult(false, "Owner backend API token is missing.")

        val req = Request.Builder()
            .url("$baseUrl/api/setup-status")
            .header("Authorization", "Bearer $token")
            .get()
            .build()

        val result = try {
            http.execute(req)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return networkFailure(e)
        }

        if (!result.isSuccessful) return httpFailure("Cloud Backend", result)
        val parsed = runCatching { json.decodeFromString(BackendSetupStatus.serializer(), result.body) }.getOrNull()
            ?: return ConnectionTestResult(false, "Backend responded HTTP ${result.code}, but returned unexpected JSON.")

        val modeLabel = if (parsed.dryRun) "Dry-Run Sandbox" else "Live"
        val waLabel = if (parsed.whatsAppCloudConfigured) "WhatsApp API ready" else "WhatsApp credentials pending"
        return ConnectionTestResult(true, "Connected to ${parsed.businessName} ($modeLabel · $waLabel)")
    }
}

@Singleton
class BackendSyncEngine @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val settingsRepository: SettingsRepository,
    private val statusRepository: IntegrationStatusRepository,
    private val menuRepository: MenuRepository,
    private val orderRepository: OrderRepository,
    private val conversationRepository: ConversationRepository,
    private val paymentRepository: PaymentRepository,
    private val notificationRepository: OwnerNotificationRepository,
    private val takeoverRepository: TakeoverRepository,
    private val audit: AuditRepository,
    private val clock: Clock,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val _state = MutableStateFlow(BackendSyncUiState())
    val state = _state.asStateFlow()

    suspend fun fetchSetupStatus(): Result<BackendSetupStatus> {
        val cfg = settingsRepository.integrationConfig.first()
        val baseUrl = cfg.backendBaseUrl.trim().trimEnd('/')
        val token = credentials.get(CredentialKey.BACKEND_API_TOKEN)
        if (baseUrl.isBlank() || token.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Cloud Backend URL or API token not configured."))
        }
        val req = Request.Builder()
            .url("$baseUrl/api/setup-status")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return runCatching {
            val res = http.execute(req, maxBodyChars = 32_000)
            if (!res.isSuccessful) throw IllegalStateException("HTTP ${res.code}: ${res.body.take(160)}")
            val parsed = json.decodeFromString(BackendSetupStatus.serializer(), res.body)
            _state.value = _state.value.copy(setupStatus = parsed, connected = true)
            parsed
        }
    }

    /** Called automatically when dashboard mounts or owner triggers sync. Silent no-op if unconfigured. */
    suspend fun syncIfConfigured(): Boolean {
        val baseUrl = settingsRepository.integrationConfig.first().backendBaseUrl.trim().trimEnd('/')
        val token = credentials.get(CredentialKey.BACKEND_API_TOKEN)
        if (baseUrl.isBlank() || token.isNullOrBlank()) {
            _state.value = _state.value.copy(syncing = false, connected = false, lastSummary = "Not configured — local mode active")
            return false
        }
        return syncNow().isSuccess
    }

    suspend fun syncNow(): Result<String> {
        val baseUrl = settingsRepository.integrationConfig.first().backendBaseUrl.trim().trimEnd('/')
        val token = credentials.get(CredentialKey.BACKEND_API_TOKEN)
        if (baseUrl.isBlank() || token.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Enter Backend URL & Owner API Token first."))
        }
        _state.value = _state.value.copy(syncing = true)

        return runCatching {
            val req = Request.Builder()
                .url("$baseUrl/api/sync")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            val res = http.execute(req, maxBodyChars = 2_000_000)
            if (!res.isSuccessful) {
                val msg = httpFailure("Cloud Backend", res).message
                statusRepository.record(IntegrationType.BACKEND, ConnectionTestResult(false, msg))
                _state.value = _state.value.copy(syncing = false, connected = false, lastSummary = msg)
                throw IllegalStateException(msg)
            }
            val root = json.parseToJsonElement(res.body).jsonObject
            var importedOrders = 0
            var importedNotifs = 0
            var importedTakeovers = 0

            // 0. Keep restaurant profile aligned with authoritative backend metadata
            val cloudBiz = root["businessName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val cloudAddr = root["pickupAddress"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val cloudLat = root["pickupLatitude"]?.jsonPrimitive?.doubleOrNull
            val cloudLng = root["pickupLongitude"]?.jsonPrimitive?.doubleOrNull
            val cloudWa = root["businessWhatsAppNumber"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val cloudChef = root["chefWhatsAppNumber"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (cloudBiz.isNotBlank() || cloudAddr.isNotBlank() || cloudWa.isNotBlank() || cloudChef.isNotBlank() || (cloudLat != null && cloudLng != null)) {
                settingsRepository.update { cur ->
                    cur.copy(
                        businessName = cloudBiz.ifBlank { cur.businessName },
                        businessAddress = cloudAddr.ifBlank { cur.businessAddress },
                        pickupLatitude = cloudLat ?: cur.pickupLatitude,
                        pickupLongitude = cloudLng ?: cur.pickupLongitude,
                        businessWhatsAppNumber = cloudWa.ifBlank { cur.businessWhatsAppNumber },
                        operatorNumber = cloudChef.ifBlank { cur.operatorNumber },
                    )
                }
            }

            // 1. Two-way Menu sync: push any local active dishes missing from cloudMenu, then merge cloud updates
            val existingMenu = menuRepository.observeMenu().first().associateBy { it.name.lowercase() }
            val cloudMenu = root["menu"]?.jsonArray.orEmpty()
            val cloudNames = cloudMenu.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase() }.toSet()
            val toPush = existingMenu.values.filter { !it.isArchived && it.name.lowercase() !in cloudNames }
            if (toPush.isNotEmpty()) {
                val itemsJson = buildString {
                    append("{\"items\":[")
                    toPush.forEachIndexed { idx, item ->
                        if (idx > 0) append(',')
                        append(menuItemToJson(item))
                    }
                    append("]}")
                }
                runCatching {
                    http.execute(
                        Request.Builder()
                            .url("$baseUrl/api/menu")
                            .header("Authorization", "Bearer $token")
                            .post(itemsJson.toRequestBody("application/json".toMediaType()))
                            .build(),
                    )
                }
            }
            if (cloudMenu.isNotEmpty()) {
                val jsonCodec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                for (el in cloudMenu) {
                    val m = el.jsonObject
                    val name = m["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: continue
                    val variantsRaw = m["variantsJson"]?.jsonPrimitive?.contentOrNull ?: "[]"
                    val addonsRaw = m["addonsJson"]?.jsonPrimitive?.contentOrNull ?: "[]"
                    val parsedVariants = runCatching { jsonCodec.decodeFromString<List<MenuVariant>>(variantsRaw) }.getOrDefault(emptyList())
                    val parsedAddons = runCatching { jsonCodec.decodeFromString<List<MenuAddon>>(addonsRaw) }.getOrDefault(emptyList())
                    val cloudPrice = m["pricePaise"]?.jsonPrimitive?.longOrNull ?: 0L
                    val cloudAvail = (m["isAvailable"]?.jsonPrimitive?.intOrNull ?: 1) == 1
                    val cloudArchived = (m["isArchived"]?.jsonPrimitive?.intOrNull ?: 0) == 1
                    val cloudUntil = m["availableUntil"]?.jsonPrimitive?.longOrNull
                    val existing = existingMenu[name.lowercase()]
                    if (existing == null) {
                        menuRepository.upsert(
                            MenuItem(
                                name = name,
                                description = m["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                category = m["category"]?.jsonPrimitive?.contentOrNull ?: "Main",
                                pricePaise = cloudPrice,
                                isVeg = (m["isVeg"]?.jsonPrimitive?.intOrNull ?: 0) == 1,
                                isAvailable = cloudAvail,
                                prepTimeMinutes = m["prepTimeMinutes"]?.jsonPrimitive?.intOrNull ?: 25,
                                isArchived = cloudArchived,
                                photoUri = m["photoUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                variants = parsedVariants,
                                addons = parsedAddons,
                                availableUntil = cloudUntil,
                            ),
                        )
                    } else if (
                        existing.pricePaise != cloudPrice ||
                        existing.isAvailable != cloudAvail ||
                        existing.isArchived != cloudArchived ||
                        existing.variants != parsedVariants ||
                        existing.addons != parsedAddons
                    ) {
                        menuRepository.upsert(
                            existing.copy(
                                description = m["description"]?.jsonPrimitive?.contentOrNull ?: existing.description,
                                category = m["category"]?.jsonPrimitive?.contentOrNull ?: existing.category,
                                pricePaise = cloudPrice,
                                isAvailable = cloudAvail,
                                isArchived = cloudArchived,
                                variants = parsedVariants,
                                addons = parsedAddons,
                                availableUntil = cloudUntil,
                            ),
                        )
                    }
                }
            }
            val allMenuByName = menuRepository.observeMenu().first().associateBy { it.name.lowercase() }

            // 2. Sync Conversations from cloud
            val convMap = mutableMapOf<Long, Long>() // cloudConvId -> localConvId
            for (el in root["conversations"]?.jsonArray.orEmpty()) {
                val c = el.jsonObject
                val cloudId = c["id"]?.jsonPrimitive?.longOrNull ?: continue
                val rawPhone = c["customerPhone"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val phone = PhoneValidator.normalizeIndianMobile(rawPhone) ?: rawPhone
                if (phone.isBlank()) continue
                val name = c["customerName"]?.jsonPrimitive?.contentOrNull ?: phone
                val localCid = conversationRepository.findOrCreate(phone, name)
                convMap[cloudId] = localCid
                val wfState = ConversationWorkflowState.fromStored(c["workflowState"]?.jsonPrimitive?.contentOrNull ?: "AI_ACTIVE")
                val reason = c["takeoverReason"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val step = c["lastCompletedStep"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val incKey = c["activeIncidentKey"]?.jsonPrimitive?.contentOrNull
                conversationRepository.updateWorkflowState(localCid, wfState, reason, step, incKey)
                val manual = (c["manualTakeover"]?.jsonPrimitive?.intOrNull ?: 0) == 1
                conversationRepository.setTakeover(localCid, manual)
            }

            // 3. Sync Orders from cloud (matched by requestKey or orderNumber)
            val orderMap = mutableMapOf<Long, Long>() // cloudOrderId -> localOrderId
            for (el in root["orders"]?.jsonArray.orEmpty()) {
                val o = el.jsonObject
                val cloudOrderId = o["id"]?.jsonPrimitive?.longOrNull
                val orderNumber = o["orderNumber"]?.jsonPrimitive?.contentOrNull ?: continue
                val reqKey = o["requestKey"]?.jsonPrimitive?.contentOrNull ?: "cloud-$orderNumber"
                val status = OrderStatus.fromStored(o["status"]?.jsonPrimitive?.contentOrNull ?: "CONFIRMED")
                val payStatus = runCatching {
                    OrderPaymentStatus.valueOf(o["paymentStatus"]?.jsonPrimitive?.contentOrNull ?: "UNPAID")
                }.getOrDefault(OrderPaymentStatus.UNPAID)
                val paidPaise = o["paidAmountPaise"]?.jsonPrimitive?.longOrNull ?: 0L
                val payRef = o["paymentReference"]?.jsonPrimitive?.contentOrNull
                val verifiedAt = o["paymentVerifiedAt"]?.jsonPrimitive?.longOrNull

                val existing = orderRepository.findByRequestKey(reqKey) ?: orderRepository.findByOrderNumber(orderNumber)
                if (existing == null) {
                    val phone = PhoneValidator.normalizeIndianMobile(o["customerPhone"]?.jsonPrimitive?.contentOrNull.orEmpty())
                        ?: o["customerPhone"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val itemsJsonStr = o["itemsJson"]?.jsonPrimitive?.contentOrNull ?: "[]"
                    val parsedItems = runCatching { json.parseToJsonElement(itemsJsonStr).jsonArray }.getOrNull().orEmpty().mapNotNull { iEl ->
                        val io = iEl.jsonObject
                        val iName = io["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                        val qty = io["quantity"]?.jsonPrimitive?.intOrNull ?: 1
                        val price = io["pricePaise"]?.jsonPrimitive?.longOrNull ?: 0L
                        OrderItem(
                            menuItemId = allMenuByName[iName.lowercase()]?.id,
                            name = iName,
                            unitPricePaise = price,
                            quantity = qty,
                        )
                    }
                    val cloudConvId = o["conversationId"]?.jsonPrimitive?.longOrNull
                    val newId = orderRepository.createOrder(
                        NewOrderRequest(
                            customerName = o["customerName"]?.jsonPrimitive?.contentOrNull ?: phone,
                            customerPhone = phone,
                            deliveryAddress = o["deliveryAddress"]?.jsonPrimitive?.contentOrNull ?: "",
                            items = parsedItems,
                            deliveryFeePaise = o["deliveryFeePaise"]?.jsonPrimitive?.longOrNull ?: 0L,
                            notes = "Synced $orderNumber · ${o["notes"]?.jsonPrimitive?.contentOrNull.orEmpty()}",
                            customerConfirmed = true,
                            source = OrderSource.WHATSAPP,
                            conversationId = cloudConvId?.let { convMap[it] },
                            requestKey = reqKey,
                        ),
                        initialStatus = status,
                        estimatedMinutes = 45,
                        actor = "CLOUD_SYNC",
                    )
                    if (payStatus != OrderPaymentStatus.UNPAID) {
                        paymentRepository.updateOrderPayment(newId, payStatus, paidPaise, verifiedAt, payRef)
                    }
                    if (cloudOrderId != null) orderMap[cloudOrderId] = newId
                    val porterRef = o["porterReference"]?.jsonPrimitive?.contentOrNull
                    if (!porterRef.isNullOrBlank()) {
                        val delStatus = runCatching {
                            DeliveryStatus.valueOf(o["deliveryStatus"]?.jsonPrimitive?.contentOrNull ?: "BOOKED")
                        }.getOrDefault(DeliveryStatus.BOOKED)
                        val nowMs = clock.now()
                        orderRepository.addBooking(
                            Delivery(
                                orderId = newId,
                                attempt = 1,
                                mode = DeliveryBookingMode.API,
                                status = delStatus,
                                porterReference = porterRef,
                                driverName = null,
                                driverPhone = null,
                                farePaise = null,
                                updatedAt = nowMs,
                                bookedAt = o["readyAt"]?.jsonPrimitive?.longOrNull ?: nowMs,
                                pickupAddress = cloudAddr,
                                dropAddress = o["deliveryAddress"]?.jsonPrimitive?.contentOrNull ?: "",
                                trackingUrl = o["porterTrackingUrl"]?.jsonPrimitive?.contentOrNull,
                            ),
                        )
                    }
                    importedOrders++
                } else {
                    if (existing.status != status) {
                        orderRepository.saveOrder(existing.copy(status = status))
                    }
                    if (existing.paymentStatus != payStatus || existing.paidAmountPaise != paidPaise) {
                        paymentRepository.updateOrderPayment(existing.id, payStatus, paidPaise, verifiedAt, payRef)
                    }
                    if (cloudOrderId != null) orderMap[cloudOrderId] = existing.id
                    val porterRef = o["porterReference"]?.jsonPrimitive?.contentOrNull
                    if (!porterRef.isNullOrBlank() && existing.deliveries.none { it.porterReference == porterRef }) {
                        val delStatus = runCatching {
                            DeliveryStatus.valueOf(o["deliveryStatus"]?.jsonPrimitive?.contentOrNull ?: "BOOKED")
                        }.getOrDefault(DeliveryStatus.BOOKED)
                        val nowMs = clock.now()
                        orderRepository.addBooking(
                            Delivery(
                                orderId = existing.id,
                                attempt = (existing.deliveries.maxOfOrNull { it.attempt } ?: 0) + 1,
                                mode = DeliveryBookingMode.API,
                                status = delStatus,
                                porterReference = porterRef,
                                driverName = null,
                                driverPhone = null,
                                farePaise = null,
                                updatedAt = nowMs,
                                bookedAt = o["readyAt"]?.jsonPrimitive?.longOrNull ?: nowMs,
                                pickupAddress = cloudAddr,
                                dropAddress = existing.deliveryAddress,
                                trackingUrl = o["porterTrackingUrl"]?.jsonPrimitive?.contentOrNull,
                            ),
                        )
                    }
                }
            }

            // 3b. Sync WhatsApp & AI messages (idempotent via externalKey)
            for (el in root["messages"]?.jsonArray.orEmpty()) {
                val msg = el.jsonObject
                val msgId = msg["id"]?.jsonPrimitive?.longOrNull ?: continue
                val cloudCid = msg["conversationId"]?.jsonPrimitive?.longOrNull ?: continue
                val localCid = convMap[cloudCid] ?: continue
                val dir = runCatching { MessageDirection.valueOf(msg["direction"]?.jsonPrimitive?.contentOrNull ?: "INCOMING") }
                    .getOrDefault(MessageDirection.INCOMING)
                val author = runCatching { MessageAuthor.valueOf(msg["author"]?.jsonPrimitive?.contentOrNull ?: "CUSTOMER") }
                    .getOrDefault(MessageAuthor.CUSTOMER)
                val delStatusStr = msg["deliveryStatus"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val outState = when {
                    dir != MessageDirection.OUTGOING -> OutgoingState.NONE
                    delStatusStr.startsWith("DRY_RUN") -> OutgoingState.SIMULATED
                    else -> OutgoingState.HANDED_TO_WHATSAPP
                }
                val source = if (delStatusStr.startsWith("DRY_RUN")) MessageSource.SIMULATION else MessageSource.APP
                val extKey = msg["externalKey"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: "cloud-msg-$msgId"
                conversationRepository.addMessage(
                    conversationId = localCid,
                    direction = dir,
                    author = author,
                    source = source,
                    body = msg["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    outgoingState = outState,
                    externalKey = extKey,
                    at = msg["createdAt"]?.jsonPrimitive?.longOrNull ?: clock.now(),
                )
            }

            // 3c. Sync Payment Records (QR + Verified Transactions, idempotent by dedupeKey)
            for (el in root["payments"]?.jsonArray.orEmpty()) {
                val p = el.jsonObject
                val orderNum = p["orderNumber"]?.jsonPrimitive?.contentOrNull ?: continue
                val cloudOrderId = p["orderId"]?.jsonPrimitive?.longOrNull
                val localOrder = (cloudOrderId?.let { orderMap[it]?.let { lid -> orderRepository.getOrder(lid) } }
                    ?: orderRepository.findByOrderNumber(orderNum)) ?: continue
                val dedupeKey = p["dedupeKey"]?.jsonPrimitive?.contentOrNull ?: continue
                val recStatus = runCatching {
                    PaymentRecordStatus.valueOf(p["status"]?.jsonPrimitive?.contentOrNull ?: "QR_SENT")
                }.getOrDefault(PaymentRecordStatus.QR_SENT)
                val existingPay = paymentRepository.findByDedupeKey(dedupeKey)
                val nowMs = clock.now()
                if (existingPay == null) {
                    paymentRepository.insert(
                        PaymentRecord(
                            orderId = localOrder.id,
                            orderNumber = orderNum,
                            customerPhone = p["customerPhone"]?.jsonPrimitive?.contentOrNull ?: localOrder.customerPhone,
                            amountPaise = p["amountPaise"]?.jsonPrimitive?.longOrNull ?: localOrder.totalPaise,
                            method = runCatching {
                                PaymentMethod.valueOf(p["method"]?.jsonPrimitive?.contentOrNull ?: "UPI_QR")
                            }.getOrDefault(PaymentMethod.UPI_QR),
                            status = recStatus,
                            gatewayTransactionId = p["gatewayTransactionId"]?.jsonPrimitive?.contentOrNull,
                            qrPayload = p["qrPayload"]?.jsonPrimitive?.contentOrNull,
                            screenshotNote = p["screenshotNote"]?.jsonPrimitive?.contentOrNull,
                            dedupeKey = dedupeKey,
                            failureReason = p["failureReason"]?.jsonPrimitive?.contentOrNull,
                            verifiedAt = p["verifiedAt"]?.jsonPrimitive?.longOrNull,
                            verifiedBy = p["verifiedBy"]?.jsonPrimitive?.contentOrNull,
                            createdAt = p["createdAt"]?.jsonPrimitive?.longOrNull ?: nowMs,
                            updatedAt = p["updatedAt"]?.jsonPrimitive?.longOrNull ?: nowMs,
                        ),
                    )
                } else if (existingPay.status != recStatus) {
                    paymentRepository.update(
                        existingPay.copy(
                            status = recStatus,
                            gatewayTransactionId = p["gatewayTransactionId"]?.jsonPrimitive?.contentOrNull ?: existingPay.gatewayTransactionId,
                            verifiedAt = p["verifiedAt"]?.jsonPrimitive?.longOrNull ?: existingPay.verifiedAt,
                            verifiedBy = p["verifiedBy"]?.jsonPrimitive?.contentOrNull ?: existingPay.verifiedBy,
                            updatedAt = p["updatedAt"]?.jsonPrimitive?.longOrNull ?: nowMs,
                        ),
                    )
                }
            }

            // 4. Sync Takeover Incidents (idempotent by incidentKey)
            for (el in root["takeovers"]?.jsonArray.orEmpty()) {
                val t = el.jsonObject
                val key = t["incidentKey"]?.jsonPrimitive?.contentOrNull ?: continue
                val cloudConvId = t["conversationId"]?.jsonPrimitive?.longOrNull ?: continue
                val localCid = convMap[cloudConvId] ?: continue
                val stateEnum = ConversationWorkflowState.fromStored(t["state"]?.jsonPrimitive?.contentOrNull ?: "NEEDS_HUMAN")
                val existingInc = takeoverRepository.findByIncidentKey(key)
                if (existingInc == null) {
                    val inserted = takeoverRepository.insertIfAbsent(
                        TakeoverIncident(
                            incidentKey = key,
                            conversationId = localCid,
                            customerPhone = t["customerPhone"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            customerName = t["customerName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            orderNumber = t["orderNumber"]?.jsonPrimitive?.contentOrNull,
                            state = stateEnum,
                            reason = TakeoverReason.fromStored(t["reason"]?.jsonPrimitive?.contentOrNull ?: "OTHER"),
                            reasonDetail = t["reasonDetail"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            lastCustomerMessage = t["lastCustomerMessage"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            lastCompletedStep = t["lastCompletedStep"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            requiredAction = t["requiredAction"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            assignedAgent = t["assignedAgent"]?.jsonPrimitive?.contentOrNull,
                            takenOverBy = t["takenOverBy"]?.jsonPrimitive?.contentOrNull,
                            createdAt = t["createdAt"]?.jsonPrimitive?.longOrNull ?: clock.now(),
                            updatedAt = t["updatedAt"]?.jsonPrimitive?.longOrNull ?: clock.now(),
                        ),
                    )
                    if (inserted != null) importedTakeovers++
                } else if (existingInc.state != stateEnum) {
                    takeoverRepository.update(existingInc.copy(state = stateEnum, updatedAt = clock.now()))
                }
            }

            // 5. Sync Owner Notifications (idempotent by eventKey)
            for (el in root["notifications"]?.jsonArray.orEmpty()) {
                val n = el.jsonObject
                val key = n["eventKey"]?.jsonPrimitive?.contentOrNull ?: continue
                val inserted = notificationRepository.insertIfAbsent(
                    OwnerNotification(
                        eventKey = key,
                        category = runCatching { NotificationCategory.valueOf(n["category"]?.jsonPrimitive?.contentOrNull ?: "ORDER") }
                            .getOrDefault(NotificationCategory.ORDER),
                        eventType = runCatching { OwnerNotificationType.valueOf(n["eventType"]?.jsonPrimitive?.contentOrNull ?: "NEW_ORDER_RECEIVED") }
                            .getOrDefault(OwnerNotificationType.NEW_ORDER_RECEIVED),
                        priority = runCatching { NotificationPriority.valueOf(n["priority"]?.jsonPrimitive?.contentOrNull ?: "NORMAL") }
                            .getOrDefault(NotificationPriority.NORMAL),
                        title = n["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        body = n["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        orderNumber = n["orderNumber"]?.jsonPrimitive?.contentOrNull,
                        customerPhone = n["customerPhone"]?.jsonPrimitive?.contentOrNull,
                        statusLabel = n["statusLabel"]?.jsonPrimitive?.contentOrNull,
                        amountPaise = n["amountPaise"]?.jsonPrimitive?.longOrNull,
                        takeoverReason = n["takeoverReason"]?.jsonPrimitive?.contentOrNull,
                        lastCustomerMessage = n["lastCustomerMessage"]?.jsonPrimitive?.contentOrNull,
                        lastCompletedStep = n["lastCompletedStep"]?.jsonPrimitive?.contentOrNull,
                        requiredAction = n["requiredAction"]?.jsonPrimitive?.contentOrNull,
                        isRead = (n["isRead"]?.jsonPrimitive?.intOrNull ?: 0) == 1,
                        deliveryStatus = NotificationDeliveryStatus.LOCAL_POSTED,
                        createdAt = n["createdAt"]?.jsonPrimitive?.longOrNull ?: clock.now(),
                        updatedAt = n["updatedAt"]?.jsonPrimitive?.longOrNull ?: clock.now(),
                    ),
                )
                if (inserted != null) importedNotifs++
            }

            val setupDiag = fetchSetupStatus().getOrNull()
            val summary = "Synced cloud backend (${importedOrders} new orders, ${importedTakeovers} takeovers, ${importedNotifs} alerts)"
            val now = clock.now()
            statusRepository.record(IntegrationType.BACKEND, ConnectionTestResult(true, summary))
            _state.value = BackendSyncUiState(
                syncing = false,
                lastSyncedAt = now,
                lastSummary = summary,
                setupStatus = setupDiag,
                connected = true,
            )
            audit.log(AuditCategory.INTEGRATION, "Cloud backend synced", summary)
            summary
        }.onFailure { err ->
            _state.value = _state.value.copy(syncing = false, connected = false, lastSummary = err.message ?: "Sync failed")
        }
    }

    suspend fun pairFromSetupLink(rawLink: String): Result<String> {
        val parsed = parseSetupLink(rawLink)
            ?: return Result.failure(IllegalArgumentException("Invalid setup link. Expected ?url=https://...&token=..."))
        val (url, token) = parsed
        settingsRepository.updateIntegrationConfig { it.copy(backendBaseUrl = url) }
        credentials.save(CredentialKey.BACKEND_API_TOKEN, token)
        return syncNow()
    }

    private fun menuItemToJson(item: MenuItem): String {
        val esc = { s: String -> s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") }
        val variantsJson = item.variants.joinToString(",", "[", "]") {
            "{\"name\":\"${esc(it.name)}\",\"pricePaise\":${it.pricePaise}}"
        }
        val addonsJson = item.addons.joinToString(",", "[", "]") {
            "{\"name\":\"${esc(it.name)}\",\"pricePaise\":${it.pricePaise}}"
        }
        val untilJson = item.availableUntil?.toString() ?: "null"
        return "{\"name\":\"${esc(item.name)}\",\"description\":\"${esc(item.description)}\",\"category\":\"${esc(item.category)}\"," +
            "\"pricePaise\":${item.pricePaise},\"isVeg\":${item.isVeg},\"isAvailable\":${item.isAvailable}," +
            "\"prepTimeMinutes\":${item.prepTimeMinutes},\"isArchived\":${item.isArchived}," +
            "\"photoUrl\":\"${esc(item.photoUri)}\",\"variants\":$variantsJson,\"addons\":$addonsJson,\"availableUntil\":$untilJson}"
    }

    suspend fun pushMenuItemIfConfigured(item: MenuItem): Boolean {
        val baseUrl = settingsRepository.integrationConfig.first().backendBaseUrl.trim().trimEnd('/')
        val apiToken = credentials.get(CredentialKey.BACKEND_API_TOKEN)
        if (baseUrl.isBlank() || apiToken.isNullOrBlank()) return false
        return runCatching {
            val res = http.execute(
                Request.Builder()
                    .url("$baseUrl/api/menu")
                    .header("Authorization", "Bearer $apiToken")
                    .post(menuItemToJson(item).toRequestBody("application/json".toMediaType()))
                    .build(),
            )
            res.isSuccessful
        }.getOrDefault(false)
    }

    suspend fun pushFcmTokenIfConfigured(token: String) {
        val baseUrl = settingsRepository.integrationConfig.first().backendBaseUrl.trim().trimEnd('/')
        val apiToken = credentials.get(CredentialKey.BACKEND_API_TOKEN)
        if (baseUrl.isBlank() || apiToken.isNullOrBlank() || token.isBlank()) return
        runCatching {
            val body = """{"token":"$token","platform":"android"}""".toRequestBody("application/json".toMediaType())
            http.execute(
                Request.Builder()
                    .url("$baseUrl/api/device/fcm-token")
                    .header("Authorization", "Bearer $apiToken")
                    .post(body)
                    .build(),
            )
        }
    }
}

fun parseSetupLink(raw: String): Pair<String, String>? {
    val trimmed = raw.trim()
    val query = trimmed.substringAfter('?', "").ifBlank { return null }
    val params = query.split('&').mapNotNull { part ->
        val eq = part.indexOf('=')
        if (eq <= 0) null
        else java.net.URLDecoder.decode(part.substring(0, eq), "UTF-8") to
            java.net.URLDecoder.decode(part.substring(eq + 1), "UTF-8")
    }.toMap()
    val url = params["url"]?.trim()?.trimEnd('/').orEmpty()
    val token = params["token"]?.trim().orEmpty()
    if (url.isBlank() || token.isBlank()) return null
    val isLocal = url.startsWith("http://10.0.2.2") || url.startsWith("http://127.0.0.1") || url.startsWith("http://localhost")
    if (!url.startsWith("https://") && !isLocal) return null
    return url to token
}
