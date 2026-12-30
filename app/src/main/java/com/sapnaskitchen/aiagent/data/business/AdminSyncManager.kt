package com.sapnaskitchen.aiagent.data.business

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import com.sapnaskitchen.aiagent.R
import com.sapnaskitchen.aiagent.app.MainActivity
import com.sapnaskitchen.aiagent.core.time.Clock
import dagger.hilt.android.qualifiers.ApplicationContext
import com.sapnaskitchen.aiagent.database.SkDatabase
import com.sapnaskitchen.aiagent.database.dao.BusinessDao
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.ExpenseEntity
import com.sapnaskitchen.aiagent.database.entity.MenuItemEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import com.sapnaskitchen.aiagent.database.entity.ProductCostEntity
import com.sapnaskitchen.aiagent.domain.business.CostMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AdminSyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: SkDatabase,
    private val dao: BusinessDao,
    private val repo: BusinessRepository,
    private val reminderScheduler: ReminderScheduler,
    private val clock: Clock,
) {
    data class OwnerNotificationView(
        val id: Long,
        val title: String,
        val body: String,
        val orderNumber: String,
        val orderId: Long,
        val isRead: Boolean,
        val createdAt: Long,
    )

    private val _notifications = MutableStateFlow<List<OwnerNotificationView>>(emptyList())
    val notifications = _notifications.asStateFlow()

    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    companion object {
        const val DEFAULT_BACKEND_URL = "https://sapnas-kitchen-ai-backend.onrender.com"
    }

    fun startAutoSync(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                val enabled = repo.getSetting(SettingKeys.ADMIN_AUTO_SYNC) != "false"
                val token = repo.getSetting(SettingKeys.ADMIN_API_TOKEN).orEmpty().trim()
                if (enabled && token.isNotBlank()) {
                    runCatching { syncNow() }
                }
                delay(25_000L)
            }
        }
    }

    suspend fun syncNow(): Result<String> = mutex.withLock {
        runCatching {
            val baseUrl = (repo.getSetting(SettingKeys.ADMIN_BACKEND_URL)?.trim()?.ifBlank { DEFAULT_BACKEND_URL } ?: DEFAULT_BACKEND_URL).trimEnd('/')
            val token = repo.getSetting(SettingKeys.ADMIN_API_TOKEN).orEmpty().trim()
            if (token.isBlank()) return@runCatching "Admin token not set"

            val localCosts = dao.costs().associateBy { it.productId }
            val localMenuItems = dao.products()
            val localCustomersList = dao.customersOnce()
            val localOrdersList = dao.ordersOnce()
            val localOrderItemsByOrder = dao.observeOrderItems().let { _ ->
                localOrdersList.associate { o -> o.id to dao.items(o.id) }
            }
            val localExpensesList = dao.expensesOnce()

            val payload = buildJsonObject {
                put("menu", buildJsonArray {
                    for (m in localMenuItems) {
                        add(buildJsonObject {
                            put("name", m.name)
                            put("description", m.description)
                            put("category", m.category)
                            put("unit", m.unit)
                            put("pricePaise", m.pricePaise)
                            localCosts[m.id]?.unitCostPaise?.let { put("costPaise", it) }
                            put("isAvailable", m.isAvailable)
                            put("isArchived", m.isArchived)
                            put("photoUrl", m.photoUri)
                            put("updatedAt", m.updatedAt)
                        })
                    }
                })
                put("customers", buildJsonArray {
                    for (c in localCustomersList) {
                        add(buildJsonObject {
                            put("name", c.name)
                            put("phone", c.phone)
                            put("area", c.area)
                            put("address", c.address)
                            put("notes", c.notes)
                            put("createdAt", c.createdAt)
                            put("updatedAt", c.updatedAt)
                        })
                    }
                })
                put("orders", buildJsonArray {
                    for (o in localOrdersList) {
                        val items = localOrderItemsByOrder[o.id].orEmpty()
                        add(buildJsonObject {
                            put("orderNumber", o.orderNumber)
                            put("customerName", o.customerName)
                            put("customerPhone", o.customerPhone)
                            put("deliveryAddress", o.deliveryAddress)
                            put("area", o.area)
                            put("subtotalPaise", o.subtotalPaise)
                            put("discountPaise", o.discountPaise)
                            put("deliveryFeePaise", o.deliveryFeePaise)
                            put("totalPaise", o.totalPaise)
                            put("paidAmountPaise", o.paidAmountPaise)
                            put("paymentStatus", o.paymentStatus)
                            put("paymentMethod", o.paymentMethod)
                            put("status", o.status)
                            put("notes", o.notes)
                            put("orderAt", o.orderAt)
                            o.requestedDeliveryAt?.let { put("requestedDeliveryAt", it) }
                            put("reminderMinutesBefore", o.reminderMinutesBefore)
                            put("createdAt", o.createdAt)
                            put("updatedAt", o.updatedAt)
                            put("items", buildJsonArray {
                                for (it in items) {
                                    add(buildJsonObject {
                                        put("name", it.name)
                                        put("unit", it.unit)
                                        put("quantity", it.quantity)
                                        put("unitPricePaise", it.unitPricePaise)
                                    })
                                }
                            })
                        })
                    }
                })
                put("expenses", buildJsonArray {
                    for (e in localExpensesList) {
                        add(buildJsonObject {
                            put("amountPaise", e.amountPaise)
                            put("spentAt", e.spentAt)
                            put("category", e.category)
                            put("description", e.description)
                            put("paymentMethod", e.paymentMethod)
                            put("notes", e.notes)
                            put("createdAt", e.createdAt)
                            put("updatedAt", e.updatedAt)
                        })
                    }
                })
            }.toString()

            val req = Request.Builder()
                .url("$baseUrl/api/business/sync")
                .header("Authorization", "Bearer $token")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            val bodyStr = withContext(Dispatchers.IO) {
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    resp.body?.string().orEmpty()
                }
            }

            val root = json.parseToJsonElement(bodyStr).jsonObject
            val menuArr = root["menu"]?.jsonArray ?: JsonArray(emptyList())
            val custArr = root["customers"]?.jsonArray ?: JsonArray(emptyList())
            val orderArr = root["orders"]?.jsonArray ?: JsonArray(emptyList())
            val expArr = root["expenses"]?.jsonArray ?: JsonArray(emptyList())
            val delObj = root["deleted"]?.jsonObject

            val hadSyncedBefore = !repo.getSetting(SettingKeys.ADMIN_LAST_SYNC_AT).isNullOrBlank()
            val newOrderAlerts = mutableListOf<Triple<Long, String, String>>()
            val now = clock.now()
            db.withTransaction {
                // 0. Apply Admin deletes locally so deleted items don't resurrect
                if (delObj != null) {
                    val delMenuKeys = delObj["menu"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull?.lowercase() }?.toSet().orEmpty()
                    if (delMenuKeys.isNotEmpty()) {
                        dao.products().filter { !it.isArchived && it.name.trim().lowercase() in delMenuKeys }.forEach {
                            dao.updateProduct(it.copy(isArchived = true, isAvailable = false, updatedAt = now))
                        }
                    }
                    val delCustPhones = delObj["customers"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet().orEmpty()
                    if (delCustPhones.isNotEmpty()) {
                        dao.customersOnce().filter { it.phone in delCustPhones }.forEach { dao.deleteCustomer(it.id) }
                    }
                    val delOrderNums = delObj["orders"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet().orEmpty()
                    if (delOrderNums.isNotEmpty()) {
                        dao.ordersOnce().filter { it.orderNumber in delOrderNums }.forEach {
                            reminderScheduler.cancel(it.id)
                            dao.deleteItems(it.id)
                            dao.deleteOrder(it.id)
                        }
                    }
                    val delExpKeys = delObj["expenses"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }?.toSet().orEmpty()
                    if (delExpKeys.isNotEmpty()) {
                        dao.expensesOnce().filter { "${it.spentAt}|${it.amountPaise}|${it.description.trim().lowercase()}" in delExpKeys }.forEach {
                            dao.deleteExpense(it.id)
                        }
                    }
                }
                // 1. Menu items
                val localMenu = dao.products().associateBy { it.name.trim().lowercase() }.toMutableMap()
                for (el in menuArr) {
                    val obj = el.jsonObject
                    val name = obj.str("name").trim()
                    if (name.isBlank()) continue
                    val price = obj.lng("pricePaise") ?: continue
                    val category = obj.str("category").ifBlank { "Chicken" }
                    val unit = obj.str("unit").ifBlank { "plate" }
                    val desc = obj.str("description")
                    val avail = (obj.int("isAvailable") ?: 1) != 0
                    val archived = (obj.int("isArchived") ?: 0) != 0
                    val photoUrl = obj.str("photoUrl")
                    val costPaise = obj.lng("costPaise")

                    val existing = localMenu[name.lowercase()]
                    val id = if (existing == null) {
                        val insertedId = dao.insertProduct(
                            MenuItemEntity(
                                name = name, description = desc, category = category, pricePaise = price,
                                isVeg = false, isAvailable = avail && !archived, prepTimeMinutes = 45,
                                photoUri = photoUrl, createdAt = now, updatedAt = now, isArchived = archived, unit = unit,
                            ),
                        )
                        insertedId
                    } else {
                        dao.updateProduct(
                            existing.copy(
                                name = name, description = desc.ifBlank { existing.description }, category = category,
                                pricePaise = price, isAvailable = avail && !archived, isArchived = archived,
                                photoUri = photoUrl.ifBlank { existing.photoUri },
                                unit = unit, updatedAt = now,
                            ),
                        )
                        existing.id
                    }
                    if (costPaise != null && costPaise >= 0) {
                        val oldCost = dao.cost(id)
                        dao.upsertCost(
                            ProductCostEntity(
                                productId = id, portion = unit, costMode = oldCost?.costMode ?: CostMode.TOTAL.name,
                                unitCostPaise = costPaise,
                                rawMaterialCostPaise = oldCost?.rawMaterialCostPaise ?: 0,
                                packagingCostPaise = oldCost?.packagingCostPaise ?: 0,
                                masalaCostPaise = oldCost?.masalaCostPaise ?: 0,
                                oilCostPaise = oldCost?.oilCostPaise ?: 0,
                                gasCostPaise = oldCost?.gasCostPaise ?: 0,
                                otherCostPaise = oldCost?.otherCostPaise ?: 0,
                                updatedAt = now,
                            ),
                        )
                    }
                }

                // 2. Customers
                for (el in custArr) {
                    val obj = el.jsonObject
                    val name = obj.str("name").trim()
                    val phone = BusinessRepository.normalizePhone(obj.str("phone")) ?: continue
                    if (name.isBlank()) continue
                    val area = obj.str("area")
                    val addr = obj.str("address")
                    val notes = obj.str("notes")
                    val existing = dao.customerByPhone(phone)
                    if (existing == null) {
                        dao.insertCustomer(CustomerEntity(name = name, phone = phone, address = addr, notes = notes, createdAt = now, updatedAt = now, area = area))
                    } else {
                        dao.updateCustomer(existing.copy(name = name, area = area.ifBlank { existing.area }, address = addr.ifBlank { existing.address }, notes = notes.ifBlank { existing.notes }, updatedAt = now))
                    }
                }

                // 3. Orders
                val localOrders = dao.ordersOnce().associateBy { it.orderNumber }
                val costsByName = dao.products().associate { p -> p.name.lowercase() to (dao.cost(p.id)?.unitCostPaise) }
                for (el in orderArr) {
                    val obj = el.jsonObject
                    val orderNumber = obj.str("orderNumber").trim()
                    val custName = obj.str("customerName").trim()
                    val rawPhone = obj.str("customerPhone")
                    val phone = BusinessRepository.normalizePhone(rawPhone) ?: rawPhone.trim()
                    if (orderNumber.isBlank() || custName.isBlank()) continue
                    val cust = BusinessRepository.normalizePhone(rawPhone)?.let { dao.customerByPhone(it) }
                    val status = obj.str("status").ifBlank { "CONFIRMED" }
                    val payStatus = obj.str("paymentStatus").ifBlank { "UNPAID" }
                    val paidPaise = obj.lng("paidAmountPaise") ?: 0L
                    val subtotal = obj.lng("subtotalPaise") ?: 0L
                    val discount = obj.lng("discountPaise") ?: 0L
                    val delFee = obj.lng("deliveryFeePaise") ?: 0L
                    val total = obj.lng("totalPaise") ?: ((subtotal - discount).coerceAtLeast(0) + delFee)
                    val orderAt = obj.lng("orderAt") ?: obj.lng("createdAt") ?: now
                    val reqDelAt = obj.lng("requestedDeliveryAt")
                    val remMins = obj.int("reminderMinutesBefore") ?: 180
                    val itemsJsonStr = obj.str("itemsJson").ifBlank { "[]" }
                    val itemsArr = runCatching { json.parseToJsonElement(itemsJsonStr).jsonArray }.getOrDefault(JsonArray(emptyList()))

                    val existing = localOrders[orderNumber]
                    val orderId = if (existing == null) {
                        val newId = dao.insertOrder(
                            OrderEntity(
                                orderNumber = orderNumber, customerId = cust?.id, customerName = custName, customerPhone = phone,
                                deliveryAddress = obj.str("deliveryAddress"), status = status, source = "MANUAL",
                                subtotalPaise = subtotal, deliveryFeePaise = delFee, totalPaise = total,
                                notes = obj.str("notes"), estimatedDeliveryMinutes = 0, createdAt = now, updatedAt = now,
                                paymentStatus = payStatus, paidAmountPaise = paidPaise, discountPaise = discount,
                                paymentMethod = obj.str("paymentMethod").ifBlank { "UPI" }, area = obj.str("area"),
                                orderAt = orderAt, requestedDeliveryAt = reqDelAt, reminderMinutesBefore = remMins,
                            ),
                        )
                        val areaText = obj.str("area").ifBlank { obj.str("deliveryAddress") }.ifBlank { "No location" }
                        val rupeesText = "₹${total / 100}"
                        newOrderAlerts += Triple(newId, "New Order $orderNumber", "$custName ($phone) · $areaText · $rupeesText")
                        newId
                    } else {
                        dao.updateOrder(
                            existing.copy(
                                customerId = cust?.id ?: existing.customerId,
                                customerName = custName, customerPhone = phone,
                                deliveryAddress = obj.str("deliveryAddress").ifBlank { existing.deliveryAddress },
                                status = status, subtotalPaise = subtotal, deliveryFeePaise = delFee, totalPaise = total,
                                discountPaise = discount, paymentStatus = payStatus, paidAmountPaise = paidPaise,
                                paymentMethod = obj.str("paymentMethod").ifBlank { existing.paymentMethod },
                                area = obj.str("area").ifBlank { existing.area },
                                notes = obj.str("notes"), orderAt = orderAt,
                                requestedDeliveryAt = reqDelAt, reminderMinutesBefore = remMins,
                                reminderSentAt = if (existing.requestedDeliveryAt != reqDelAt || existing.reminderMinutesBefore != remMins) null else existing.reminderSentAt,
                                updatedAt = now,
                            ),
                        )
                        existing.id
                    }
                    if (itemsArr.isNotEmpty()) {
                        dao.deleteItems(orderId)
                        dao.insertItems(
                            itemsArr.mapNotNull { ie ->
                                val io = ie.jsonObject
                                val iName = io.str("name").trim()
                                if (iName.isBlank()) return@mapNotNull null
                                OrderItemEntity(
                                    orderId = orderId,
                                    menuItemId = null,
                                    name = iName,
                                    unitPricePaise = io.lng("unitPricePaise") ?: 0L,
                                    quantity = (io.int("quantity") ?: 1).coerceAtLeast(1),
                                    unitCostPaise = costsByName[iName.lowercase()],
                                    unit = io.str("unit").ifBlank { "plate" },
                                )
                            },
                        )
                    }
                }

                // 4. Expenses
                val localExpKeys = db.businessDao().expensesOnce().map { "${it.spentAt}|${it.amountPaise}|${it.description.lowercase()}" }.toMutableSet()
                for (el in expArr) {
                    val obj = el.jsonObject
                    val amt = obj.lng("amountPaise") ?: continue
                    val spentAt = obj.lng("spentAt") ?: continue
                    val desc = obj.str("description").trim()
                    if (amt <= 0 || desc.isBlank()) continue
                    val key = "$spentAt|$amt|${desc.lowercase()}"
                    if (key !in localExpKeys) {
                        dao.insertExpense(
                            ExpenseEntity(
                                amountPaise = amt, spentAt = spentAt,
                                category = obj.str("category").ifBlank { "Other Expenses" },
                                description = desc, orderId = null, notes = obj.str("notes"),
                                createdAt = now, updatedAt = now,
                                paymentMethod = obj.str("paymentMethod").ifBlank { "CASH" },
                            ),
                        )
                        localExpKeys += key
                    }
                }
            }

            val notifArr = root["notifications"]?.jsonArray ?: JsonArray(emptyList())
            val orderIdByNumber = dao.ordersOnce().associate { it.orderNumber to it.id }
            _notifications.value = notifArr.mapNotNull { el ->
                val obj = el.jsonObject
                val id = obj.lng("id") ?: return@mapNotNull null
                val ordNum = obj.str("orderNumber")
                val localOrdId = orderIdByNumber[ordNum] ?: (obj.lng("orderId") ?: 0L)
                OwnerNotificationView(
                    id = id,
                    title = obj.str("title").ifBlank { "Order Notification" },
                    body = obj.str("body"),
                    orderNumber = ordNum,
                    orderId = localOrdId,
                    isRead = (obj.int("isRead") ?: 0) != 0,
                    createdAt = obj.lng("createdAt") ?: now,
                )
            }

            if (root.containsKey("daisyTheme")) {
                repo.setDaisyTheme(root.str("daisyTheme").trim())
            }

            repo.putSetting(SettingKeys.ADMIN_LAST_SYNC_AT, now.toString())
            reminderScheduler.rescheduleAll()
            if (hadSyncedBefore && newOrderAlerts.isNotEmpty()) {
                newOrderAlerts.forEach { (id, title, body) -> notifyNewOrder(id, title, body) }
            }
            "Synced ${menuArr.size} items, ${custArr.size} customers, ${orderArr.size} orders, ${expArr.size} expenses"
        }
    }

    suspend fun loginWithCredentials(
        backendUrl: String,
        username: String,
        password: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanUrl = backendUrl.trim().ifBlank { DEFAULT_BACKEND_URL }.trimEnd('/')
        val cleanUser = username.trim()
        if (cleanUser.isBlank() || password.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter both User ID and Password"))
        }
        val payload = buildJsonObject {
            put("username", cleanUser)
            put("password", password)
        }.toString()
        val loginRes = runCatching {
            val req = Request.Builder()
                .url("$cleanUrl/api/admin/login")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                if (!resp.isSuccessful) {
                    error(obj?.str("error")?.ifBlank { null } ?: "Invalid User ID or Password (HTTP ${resp.code})")
                }
                obj?.str("token")?.trim().orEmpty().also { tok ->
                    if (tok.isBlank()) error("Server did not return an API token")
                }
            }
        }
        val tok = loginRes.getOrElse { return@withContext Result.failure(it) }
        repo.putSetting(SettingKeys.ADMIN_BACKEND_URL, cleanUrl)
        repo.putSetting(SettingKeys.ADMIN_API_TOKEN, tok)
        syncNow()
    }

    suspend fun saveDaisyTheme(themeName: String) = withContext(Dispatchers.IO) {
        repo.setDaisyTheme(themeName)
        runCatching {
            val baseUrl = (repo.getSetting(SettingKeys.ADMIN_BACKEND_URL)?.trim()?.ifBlank { DEFAULT_BACKEND_URL } ?: DEFAULT_BACKEND_URL).trimEnd('/')
            val token = repo.getSetting(SettingKeys.ADMIN_API_TOKEN).orEmpty().trim()
            if (token.isBlank()) return@runCatching
            val payload = buildJsonObject { put("theme", themeName.trim().lowercase()) }.toString()
            val req = Request.Builder()
                .url("$baseUrl/api/business/theme")
                .header("Authorization", "Bearer $token")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().close()
        }
    }

    suspend fun markNotificationRead(id: Long) = withContext(Dispatchers.IO) {
        _notifications.value = _notifications.value.map { if (it.id == id) it.copy(isRead = true) else it }
        runCatching {
            val baseUrl = (repo.getSetting(SettingKeys.ADMIN_BACKEND_URL)?.trim()?.ifBlank { DEFAULT_BACKEND_URL } ?: DEFAULT_BACKEND_URL).trimEnd('/')
            val token = repo.getSetting(SettingKeys.ADMIN_API_TOKEN).orEmpty().trim()
            if (token.isBlank()) return@runCatching
            val req = Request.Builder()
                .url("$baseUrl/api/notifications/$id/read")
                .header("Authorization", "Bearer $token")
                .post("{}".toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().close()
        }
    }

    suspend fun markAllNotificationsRead() = withContext(Dispatchers.IO) {
        _notifications.value = _notifications.value.map { it.copy(isRead = true) }
        runCatching {
            val baseUrl = (repo.getSetting(SettingKeys.ADMIN_BACKEND_URL)?.trim()?.ifBlank { DEFAULT_BACKEND_URL } ?: DEFAULT_BACKEND_URL).trimEnd('/')
            val token = repo.getSetting(SettingKeys.ADMIN_API_TOKEN).orEmpty().trim()
            if (token.isBlank()) return@runCatching
            val req = Request.Builder()
                .url("$baseUrl/api/notifications/read-all")
                .header("Authorization", "Bearer $token")
                .post("{}".toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().close()
        }
    }

    private fun ensureRingChannel(): android.net.Uri {
        val ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            if (mgr != null && mgr.getNotificationChannel(RING_CHANNEL_ID) == null) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val ch = NotificationChannel(RING_CHANNEL_ID, "New Customer Order Ring", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Rings the phone immediately when a customer submits a new order"
                    setSound(ringUri, attrs)
                    enableVibration(true)
                    vibrationPattern = longArrayOf(0, 600, 300, 600, 300, 800)
                    setBypassDnd(true)
                }
                mgr.createNotificationChannel(ch)
            }
        }
        return ringUri
    }

    private fun notifyNewOrder(orderId: Long, title: String, body: String) {
        val ringUri = ensureRingChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AdvanceOrderReminderLogic_ORDER_ID, orderId)
        }
        val pi = PendingIntent.getActivity(
            context, (orderId % 100000).toInt() + 50000, tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, RING_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setSound(ringUri)
            .setVibrate(longArrayOf(0, 600, 300, 600, 300, 800))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        notif.flags = notif.flags or Notification.FLAG_INSISTENT
        NotificationManagerCompat.from(context).notify((orderId % 100000).toInt() + 50000, notif)
    }

    private val RING_CHANNEL_ID = "customer_orders_ring_v1"
    private val AdvanceOrderReminderLogic_ORDER_ID = AdvanceReminderLogic.EXTRA_ORDER_ID

    private fun JsonObject.str(k: String): String = this[k]?.jsonPrimitive?.contentOrNull.orEmpty()
    private fun JsonObject.lng(k: String): Long? = this[k]?.jsonPrimitive?.longOrNull
    private fun JsonObject.int(k: String): Int? = this[k]?.jsonPrimitive?.intOrNull
}
