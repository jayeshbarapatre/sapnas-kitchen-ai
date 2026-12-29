package com.sapnaskitchen.aiagent.data.business

import androidx.room.withTransaction
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.database.SkDatabase
import com.sapnaskitchen.aiagent.database.dao.BusinessDao
import com.sapnaskitchen.aiagent.database.entity.AppSettingEntity
import com.sapnaskitchen.aiagent.database.entity.BackupMetadataEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerAddressEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.DailyClosingEntity
import com.sapnaskitchen.aiagent.database.entity.ExpenseEntity
import com.sapnaskitchen.aiagent.database.entity.MenuItemEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEventEntity
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import com.sapnaskitchen.aiagent.database.entity.PaymentRecordEntity
import com.sapnaskitchen.aiagent.database.entity.ProductCostEntity
import com.sapnaskitchen.aiagent.database.entity.ProductCostHistoryEntity
import com.sapnaskitchen.aiagent.domain.business.BizPaymentMethod
import com.sapnaskitchen.aiagent.domain.business.BizPaymentStatus
import com.sapnaskitchen.aiagent.domain.business.BizSettings
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import com.sapnaskitchen.aiagent.domain.business.CostMode
import com.sapnaskitchen.aiagent.domain.business.ExpenseCategory
import com.sapnaskitchen.aiagent.domain.business.FinExpense
import com.sapnaskitchen.aiagent.domain.business.FinItem
import com.sapnaskitchen.aiagent.domain.business.FinOrder
import com.sapnaskitchen.aiagent.domain.business.FinPayment
import com.sapnaskitchen.aiagent.domain.business.FinanceEngine
import com.sapnaskitchen.aiagent.domain.business.Money
import com.sapnaskitchen.aiagent.domain.business.ProfitMode
import com.sapnaskitchen.aiagent.domain.business.SaleRecognition
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.PaymentMethod
import com.sapnaskitchen.aiagent.domain.model.PaymentRecordStatus
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

// ------------------------------------------------------------------------------------------------------ View models

data class ProductView(
    val id: Long,
    val name: String,
    val sellingPricePaise: Long,
    val isAvailable: Boolean,
    val isArchived: Boolean,
    val portion: String,
    val costMode: CostMode,
    val unitCostPaise: Long?,
    val rawMaterialPaise: Long = 0,
    val packagingPaise: Long = 0,
    val masalaPaise: Long = 0,
    val oilPaise: Long = 0,
    val gasPaise: Long = 0,
    val otherPaise: Long = 0,
    val unit: String = "plate",
    val category: String = "Chicken",
    val description: String = "",
    val photoUrl: String = "",
) {
    val componentSumPaise: Long get() = rawMaterialPaise + packagingPaise + masalaPaise + oilPaise + gasPaise + otherPaise
    val marginPaise: Long? get() = unitCostPaise?.let { sellingPricePaise - it }
    val marginPct: Double? get() = unitCostPaise?.let { Money.percent(sellingPricePaise - it, sellingPricePaise) }
}

data class ProductInput(
    val id: Long? = null,
    val name: String,
    val sellingPricePaise: Long,
    val portion: String,
    val costMode: CostMode,
    val estimatedTotalPaise: Long,
    val rawMaterialPaise: Long,
    val packagingPaise: Long,
    val masalaPaise: Long,
    val oilPaise: Long,
    val gasPaise: Long,
    val otherPaise: Long,
    val isAvailable: Boolean = true,
    val note: String = "",
    val unit: String = "plate",
    val category: String = "Chicken",
    val description: String = "",
    val photoUrl: String = "",
) {
    val unitCostPaise: Long
        get() = when (costMode) {
            CostMode.TOTAL -> estimatedTotalPaise
            CostMode.COMPONENTS -> rawMaterialPaise + packagingPaise + masalaPaise + oilPaise + gasPaise + otherPaise
        }
}

data class DraftLine(
    val productId: Long?,
    val name: String,
    val unitPricePaise: Long,
    val quantity: Int,
    val unitCostPaise: Long? = null,
    val unit: String = "plate",
) {
    val linePaise: Long get() = unitPricePaise * quantity
}

data class OrderDraft(
    val orderId: Long? = null,
    val customerName: String = "",
    val phone: String = "",
    val area: String = "",
    val address: String = "",
    val customerNotes: String = "",
    val orderAt: Long = 0,
    val lines: List<DraftLine> = emptyList(),
    val discountPaise: Long = 0,
    val deliveryFeePaise: Long = 0,
    val paymentMethod: BizPaymentMethod = BizPaymentMethod.UPI,
    val status: BizStatus = BizStatus.CONFIRMED,
    val notes: String = "",
    /** On create only: money received at the time of the order. */
    val amountReceivedPaise: Long = 0,
    val source: OrderSource = OrderSource.MANUAL,
    val requestedDeliveryAt: Long? = null,
    val reminderMinutesBefore: Int = 180,
) {
    val subtotalPaise: Long get() = lines.sumOf { it.linePaise }
    val totalPaise: Long get() = Money.orderTotal(subtotalPaise, discountPaise, deliveryFeePaise)
}

data class OrderView(
    val id: Long,
    val orderNumber: String,
    val customerId: Long?,
    val customerName: String,
    val phone: String,
    val area: String,
    val address: String,
    val status: BizStatus,
    val paymentStatus: BizPaymentStatus,
    val paymentMethod: BizPaymentMethod?,
    val orderAt: Long,
    val subtotalPaise: Long,
    val discountPaise: Long,
    val deliveryFeePaise: Long,
    val totalPaise: Long,
    val paidPaise: Long,
    val items: List<OrderItemEntity>,
    val notes: String,
    val source: OrderSource,
    val cancelReason: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val requestedDeliveryAt: Long? = null,
    val reminderMinutesBefore: Int = 180,
    val reminderSentAt: Long? = null,
) {
    val balancePaise: Long get() = (totalPaise - paidPaise).coerceAtLeast(0)
    val productRevenuePaise: Long get() = (subtotalPaise - discountPaise).coerceAtLeast(0)
    val productCostPaise: Long get() = items.sumOf { (it.unitCostPaise ?: 0L) * it.quantity }
    val hasMissingCost: Boolean get() = items.any { it.unitCostPaise == null }
    val grossProfitPaise: Long get() = productRevenuePaise - productCostPaise
    val itemSummary: String get() = items.joinToString(", ") { "${it.quantity}× ${it.name}" }
    val itemCount: Int get() = items.sumOf { it.quantity }
}

data class CustomerView(
    val id: Long,
    val name: String,
    val phone: String,
    val area: String,
    val address: String,
    val notes: String,
    val createdAt: Long,
    val firstOrderAt: Long?,
    val lastOrderAt: Long?,
    val totalOrders: Int,
    val deliveredOrders: Int,
    val cancelledOrders: Int,
    val totalSpentPaise: Long,
    val pendingBalancePaise: Long,
    val favourites: List<Pair<String, Int>>,
) {
    val isRepeat: Boolean get() = totalOrders >= 2
}

data class ExpenseView(
    val id: Long,
    val amountPaise: Long,
    val spentAt: Long,
    val category: ExpenseCategory,
    val description: String,
    val orderId: Long?,
    val orderNumber: String?,
    val notes: String,
    val customCategory: String = "",
    val paymentMethod: BizPaymentMethod = BizPaymentMethod.CASH,
) {
    val displayCategory: String get() = customCategory.ifBlank { category.label }
}

data class ExpenseInput(
    val id: Long? = null,
    val amountPaise: Long,
    val spentAt: Long,
    val category: ExpenseCategory,
    val description: String,
    val orderId: Long?,
    val notes: String,
    val customCategory: String = "",
    val paymentMethod: BizPaymentMethod = BizPaymentMethod.CASH,
)

data class PaymentView(val id: Long, val amountPaise: Long, val isRefund: Boolean, val method: BizPaymentMethod?, val at: Long, val note: String)

/** Everything the dashboard and reports need, recalculated whenever any source table changes. */
data class BusinessSnapshot(
    val orders: List<OrderView>,
    val customers: List<CustomerView>,
    val expenses: List<ExpenseView>,
    val products: List<ProductView>,
    val settings: BizSettings,
    val engine: FinanceEngine,
    val itemsWithoutCost: Int,
)

@Serializable
data class ClosingSnapshot(
    val ordersReceived: Int,
    val confirmed: Int,
    val delivered: Int,
    val cancelled: Int,
    val totalSalesPaise: Long,
    val deliveryCollectedPaise: Long,
    val paymentsCollectedPaise: Long,
    val pendingPaymentsPaise: Long,
    val productCostPaise: Long,
    val otherExpensesPaise: Long,
    val grossProfitPaise: Long,
    val netProfitPaise: Long,
    val newCustomers: Int,
    val repeatCustomers: Int,
)

class BusinessValidationException(val errors: List<String>) : Exception(errors.joinToString("\n"))

object SettingKeys {
    const val MONTHLY_TARGET = "biz.monthlyTarget"
    const val PROFIT_MODE = "biz.profitMode"
    const val RECOGNITION = "biz.recognition"
    const val SEEDED_PRODUCTS = "seed.products.v1"
    const val LOCK_ENABLED = "lock.enabled"
    const val LOCK_PIN_HASH = "lock.pinHash"
    const val LOCK_PIN_SALT = "lock.pinSalt"
    const val LOCK_BIOMETRIC = "lock.biometric"
    const val CUSTOM_EXPENSE_CATEGORIES = "biz.customExpenseCategories"
    const val ADMIN_BACKEND_URL = "admin.backendUrl"
    const val ADMIN_API_TOKEN = "admin.apiToken"
    const val ADMIN_AUTO_SYNC = "admin.autoSync"
    const val ADMIN_LAST_SYNC_AT = "admin.lastSyncAt"
    const val PORTER_PICKUP_ADDRESS = "porter.pickupAddress"
    const val COLOR_PRESET = "ui.colorPreset"
    fun porterStatusKey(orderNumber: String) = "porter.status.$orderNumber"
}

enum class PorterBookingState(val label: String) {
    NOT_BOOKED("Not Booked"),
    BOOKING_STARTED("Booking Started"),
    BOOKING_CONFIRMED("Booking Confirmed"),
    DRIVER_ASSIGNED("Driver Assigned"),
    PICKED_UP("Picked Up"),
    DELIVERED("Delivered"),
    BOOKING_FAILED("Booking Failed"),
}

@Singleton
class BusinessRepository @Inject constructor(
    private val db: SkDatabase,
    private val dao: BusinessDao,
    private val audit: AuditRepository,
    private val clock: Clock,
    private val reminderScheduler: ReminderScheduler,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    var zone: ZoneId = AdvanceReminderLogic.KOLKATA

    // ============================================================================================ settings
    val settings: Flow<BizSettings> = dao.observeSettings().map { list -> list.associate { it.key to it.value }.toBizSettings() }
        .distinctUntilChanged()
    val colorPreset: Flow<com.sapnaskitchen.aiagent.coreui.theme.AppColorPreset> = dao.observeSettings().map { list ->
        val raw = list.firstOrNull { it.key == SettingKeys.COLOR_PRESET }?.value
        com.sapnaskitchen.aiagent.coreui.theme.AppColorPreset.entries.firstOrNull { it.name == raw }
            ?: com.sapnaskitchen.aiagent.coreui.theme.AppColorPreset.SIGNATURE
    }
    suspend fun setColorPreset(preset: com.sapnaskitchen.aiagent.coreui.theme.AppColorPreset) =
        putSetting(SettingKeys.COLOR_PRESET, preset.name)

    private fun Map<String, String>.toBizSettings() = BizSettings(
        monthlyTarget = this[SettingKeys.MONTHLY_TARGET]?.toIntOrNull() ?: BizSettings.DEFAULT_MONTHLY_TARGET,
        profitMode = this[SettingKeys.PROFIT_MODE]?.let { v -> ProfitMode.entries.firstOrNull { it.name == v } } ?: ProfitMode.ESTIMATED_COSTS,
        recognition = this[SettingKeys.RECOGNITION]?.let { v -> SaleRecognition.entries.firstOrNull { it.name == v } }
            ?: SaleRecognition.CONFIRMED_ONWARD,
    )

    suspend fun currentSettings(): BizSettings = dao.settings().associate { it.key to it.value }.toBizSettings()

    suspend fun putSetting(key: String, value: String) = dao.putSetting(AppSettingEntity(key, value, clock.now()))
    suspend fun getSetting(key: String): String? = dao.setting(key)

    suspend fun setMonthlyTarget(target: Int) {
        require(target in 1..10_000) { "Target must be between 1 and 10,000" }
        putSetting(SettingKeys.MONTHLY_TARGET, target.toString())
        audit.log(AuditCategory.SETTINGS, "Monthly order target set to $target")
    }

    suspend fun setProfitMode(mode: ProfitMode) = putSetting(SettingKeys.PROFIT_MODE, mode.name)
    suspend fun setRecognition(r: SaleRecognition) = putSetting(SettingKeys.RECOGNITION, r.name)

    // ============================================================================================ seed
    /**
     * Applies the owner's initial catalogue once: Chicken Dry ₹420 (cost ₹210) and Chicken Curry ₹420 (cost ₹220).
     * An existing product with the same name is reused (its old price is kept in the cost history), never duplicated.
     */
    private data class SeedItem(val name: String, val category: String, val price: Long, val cost: Long?, val portion: String)

    suspend fun ensureInitialCatalogue() {
        if (dao.setting(SettingKeys.SEEDED_PRODUCTS) != null) return
        db.withTransaction {
            if (dao.setting(SettingKeys.SEEDED_PRODUCTS) != null) return@withTransaction
            val now = clock.now()
            val defaults = listOf(
                SeedItem("Chicken Dry", "Starters", 42_000L, 21_000L, "500 gm raw chicken"),
                SeedItem("Chicken Curry", "Chicken", 42_000L, 22_000L, "500 gm raw chicken + approx. 300 gm gravy"),
                SeedItem("Chicken Kalegi", "Chicken", 35_000L, null, ""),
                SeedItem("Chicken Tikka", "Chicken", 15_000L, null, ""),
            )
            val existing = dao.products()
            for (item in defaults) {
                val match = existing.firstOrNull { it.name.trim().equals(item.name, ignoreCase = true) && !it.isArchived }
                val id = if (match == null) {
                    dao.insertProduct(
                        MenuItemEntity(
                            name = item.name, description = item.portion, category = item.category, pricePaise = item.price, isVeg = false,
                            isAvailable = true, prepTimeMinutes = 45, createdAt = now, updatedAt = now, unit = "plate",
                        ),
                    )
                } else {
                    if (match.pricePaise != item.price) {
                        dao.insertCostHistory(
                            ProductCostHistoryEntity(
                                productId = match.id, productName = match.name, sellingPricePaise = match.pricePaise,
                                unitCostPaise = dao.cost(match.id)?.unitCostPaise ?: 0, costMode = CostMode.TOTAL.name,
                                breakdown = "", note = "Price before the business manager upgrade", changedAt = now - 1,
                            ),
                        )
                    }
                    dao.updateProduct(match.copy(pricePaise = item.price, category = item.category, updatedAt = now, description = match.description.ifBlank { item.portion }))
                    match.id
                }
                if (item.cost != null) {
                    if (dao.cost(id) == null) {
                        dao.upsertCost(
                            ProductCostEntity(id, item.portion, CostMode.TOTAL.name, item.cost, 0, 0, 0, 0, 0, 0, now),
                        )
                    }
                    dao.insertCostHistory(
                        ProductCostHistoryEntity(
                            productId = id, productName = item.name, sellingPricePaise = item.price, unitCostPaise = item.cost,
                            costMode = CostMode.TOTAL.name, breakdown = "", note = "Initial estimate", changedAt = now,
                        ),
                    )
                }
            }
            dao.putSetting(AppSettingEntity(SettingKeys.SEEDED_PRODUCTS, now.toString(), now))
        }
        audit.log(AuditCategory.MENU, "Initial product catalogue applied", "Chicken Dry, Chicken Curry, Chicken Kalegi, Chicken Tikka")
    }

    // ============================================================================================ products
    val products: Flow<List<ProductView>> = combine(dao.observeProducts(), dao.observeCosts()) { items, costs ->
        val byId = costs.associateBy { it.productId }
        items.map { it.toView(byId[it.id]) }
    }

    private fun MenuItemEntity.toView(c: ProductCostEntity?) = ProductView(
        id = id, name = name, sellingPricePaise = pricePaise, isAvailable = isAvailable, isArchived = isArchived,
        portion = c?.portion ?: description, costMode = c?.costMode?.let { m -> CostMode.entries.firstOrNull { it.name == m } } ?: CostMode.TOTAL,
        unitCostPaise = c?.unitCostPaise, rawMaterialPaise = c?.rawMaterialCostPaise ?: 0, packagingPaise = c?.packagingCostPaise ?: 0,
        masalaPaise = c?.masalaCostPaise ?: 0, oilPaise = c?.oilCostPaise ?: 0, gasPaise = c?.gasCostPaise ?: 0,
        otherPaise = c?.otherCostPaise ?: 0, unit = unit.ifBlank { "plate" }, category = category.ifBlank { "Chicken" }, description = description, photoUrl = photoUri,
    )

    fun observeCostHistory(productId: Long) = dao.observeCostHistory(productId)

    /** Creates or updates a product and its costing. A price/cost change appends a history row; old orders are untouched. */
    suspend fun saveProduct(input: ProductInput): Long {
        val errors = buildList {
            if (input.name.isBlank()) add("Product name is required")
            if (input.sellingPricePaise <= 0) add("Selling price must be more than ₹0")
            if (input.unitCostPaise < 0) add("Cost cannot be negative")
        }
        if (errors.isNotEmpty()) throw BusinessValidationException(errors)
        val now = clock.now()
        val breakdown = "raw=${input.rawMaterialPaise};pack=${input.packagingPaise};masala=${input.masalaPaise};oil=${input.oilPaise};" +
            "gas=${input.gasPaise};other=${input.otherPaise}"
        return db.withTransaction {
            val duplicate = dao.products().firstOrNull { it.name.trim().equals(input.name.trim(), true) && it.id != input.id && !it.isArchived }
            if (duplicate != null) throw BusinessValidationException(listOf("A product named \"${duplicate.name}\" already exists"))
            val old = input.id?.let { dao.product(it) }
            val oldCost = input.id?.let { dao.cost(it) }
            val id = if (old == null) {
                dao.insertProduct(
                    MenuItemEntity(
                        name = input.name.trim(), description = input.description.ifBlank { input.portion }.trim(),
                        category = input.category.trim().ifBlank { "Chicken" },
                        pricePaise = input.sellingPricePaise, isVeg = false, isAvailable = input.isAvailable, prepTimeMinutes = 45,
                        photoUri = input.photoUrl.trim(),
                        createdAt = now, updatedAt = now, unit = input.unit.trim().ifBlank { "plate" },
                    ),
                )
            } else {
                dao.updateProduct(
                    old.copy(
                        name = input.name.trim(), description = input.description.ifBlank { input.portion }.trim().ifBlank { old.description },
                        category = input.category.trim().ifBlank { old.category },
                        pricePaise = input.sellingPricePaise, isAvailable = input.isAvailable && !old.isArchived, updatedAt = now,
                        unit = input.unit.trim().ifBlank { old.unit }, photoUri = input.photoUrl.trim(),
                    ),
                )
                old.id
            }
            dao.upsertCost(
                ProductCostEntity(
                    productId = id, portion = input.portion.trim(), costMode = input.costMode.name, unitCostPaise = input.unitCostPaise,
                    rawMaterialCostPaise = input.rawMaterialPaise, packagingCostPaise = input.packagingPaise,
                    masalaCostPaise = input.masalaPaise, oilCostPaise = input.oilPaise, gasCostPaise = input.gasPaise,
                    otherCostPaise = input.otherPaise, updatedAt = now,
                ),
            )
            val changed = old == null || old.pricePaise != input.sellingPricePaise || oldCost?.unitCostPaise != input.unitCostPaise ||
                oldCost.costMode != input.costMode.name
            if (changed) {
                dao.insertCostHistory(
                    ProductCostHistoryEntity(
                        productId = id, productName = input.name.trim(), sellingPricePaise = input.sellingPricePaise,
                        unitCostPaise = input.unitCostPaise, costMode = input.costMode.name, breakdown = breakdown,
                        note = input.note.ifBlank { if (old == null) "Created" else "Updated" }, changedAt = now,
                    ),
                )
            }
            id
        }.also {
            audit.log(AuditCategory.MENU, "Product saved: ${input.name.trim()}",
                "Price ${formatRupees(input.sellingPricePaise)} · cost ${formatRupees(input.unitCostPaise)}")
        }
    }

    suspend fun setProductAvailable(id: Long, available: Boolean) {
        val p = dao.product(id) ?: return
        dao.updateProduct(p.copy(isAvailable = available && !p.isArchived, updatedAt = clock.now()))
    }

    /** Products used in orders are archived (history keeps its meaning); unused ones are deleted. Returns true if deleted. */
    suspend fun removeProduct(id: Long): Boolean = db.withTransaction {
        val p = dao.product(id) ?: return@withTransaction false
        if (dao.productUsage(id) > 0) {
            dao.updateProduct(p.copy(isArchived = true, isAvailable = false, updatedAt = clock.now()))
            false
        } else {
            db.menuDao().delete(id)
            true
        }
    }

    suspend fun restoreProduct(id: Long) {
        val p = dao.product(id) ?: return
        dao.updateProduct(p.copy(isArchived = false, isAvailable = true, updatedAt = clock.now()))
    }

    // ============================================================================================ orders
    fun validate(draft: OrderDraft): List<String> = buildList {
        if (draft.customerName.isBlank()) add("Customer name is required")
        if (normalizePhone(draft.phone) == null) add("Enter a valid mobile number")
        if (draft.lines.isEmpty()) add("Add at least one product")
        if (draft.lines.any { it.quantity !in 1..99 }) add("Quantity must be between 1 and 99")
        if (draft.lines.any { it.unitPricePaise < 0 }) add("Price cannot be negative")
        if (draft.discountPaise < 0) add("Discount cannot be negative")
        if (draft.discountPaise > draft.subtotalPaise) add("Discount cannot be more than the item subtotal")
        if (draft.deliveryFeePaise < 0) add("Delivery charge cannot be negative")
        if (draft.amountReceivedPaise < 0) add("Amount received cannot be negative")
        if (draft.orderAt > clock.now() + 24 * 3_600_000L) add("Order date cannot be in the future")
    }

    /** Creates or updates an order with its items, customer and (on create) first payment — all in one transaction. */
    suspend fun saveOrder(draft: OrderDraft): Long {
        val errors = validate(draft)
        if (errors.isNotEmpty()) throw BusinessValidationException(errors)
        val now = clock.now()
        val phone = normalizePhone(draft.phone)!!
        val orderAt = if (draft.orderAt > 0) draft.orderAt else now
        val id = db.withTransaction {
            val customerId = upsertCustomerForOrder(draft, phone, now)
            val dropAddressId = ensureAddress(customerId, draft.address.trim(), now)
            val costs = dao.costs().associate { it.productId to it.unitCostPaise }
            val existing = draft.orderId?.let { dao.order(it) }
            val subtotal = draft.subtotalPaise
            val total = draft.totalPaise
            if (existing == null) {
                val number = nextOrderNumber(orderAt)
                val status = draft.status
                val orderId = dao.insertOrder(
                    OrderEntity(
                        orderNumber = number, customerId = customerId, customerName = draft.customerName.trim(), customerPhone = phone,
                        deliveryAddress = draft.address.trim(), status = status.stored.name, source = draft.source.name,
                        subtotalPaise = subtotal, deliveryFeePaise = draft.deliveryFeePaise, totalPaise = total,
                        notes = draft.notes.trim(), estimatedDeliveryMinutes = 0, createdAt = now, updatedAt = now,
                        dropAddressId = dropAddressId, customerConfirmedAt = if (status.isCommitted) orderAt else null,
                        confirmedAt = if (status.isCommitted) orderAt else null,
                        readyAt = if (status == BizStatus.READY || status == BizStatus.DELIVERED) now else null,
                        deliveredAt = if (status == BizStatus.DELIVERED) now else null,
                        cancelledAt = if (status == BizStatus.CANCELLED) now else null,
                        discountPaise = draft.discountPaise, paymentMethod = draft.paymentMethod.name, area = draft.area.trim(),
                        orderAt = orderAt,
                        requestedDeliveryAt = draft.requestedDeliveryAt,
                        reminderMinutesBefore = draft.reminderMinutesBefore,
                    ),
                )
                dao.insertItems(draft.lines.map { it.toEntity(orderId, costs) })
                db.orderDao().insertEvent(OrderEventEntity(orderId = orderId, fromStatus = null, toStatus = status.stored.name,
                    actor = "OWNER", note = "Order created" + if (draft.source == OrderSource.WHATSAPP) " from WhatsApp text" else "", at = now))
                if (draft.amountReceivedPaise > 0) {
                    insertPayment(orderId, number, phone, draft.amountReceivedPaise, draft.paymentMethod, false, orderAt, "Received with order", now)
                }
                recomputePayment(orderId, now)
                orderId
            } else {
                // Keep each existing line's cost snapshot so a product cost change never rewrites old profit.
                val oldItems = dao.items(existing.id)
                val snapshotByProduct = oldItems.filter { it.menuItemId != null }.associate { it.menuItemId to it.unitCostPaise }
                dao.deleteItems(existing.id)
                dao.insertItems(draft.lines.map { line ->
                    val keep = line.unitCostPaise ?: snapshotByProduct[line.productId]
                    line.copy(unitCostPaise = keep).toEntity(existing.id, costs)
                })
                val newStatus = draft.status
                val oldStatus = BizStatus.ofStored(existing.status)
                val deliveryChanged = existing.requestedDeliveryAt != draft.requestedDeliveryAt ||
                    existing.reminderMinutesBefore != draft.reminderMinutesBefore
                dao.updateOrder(
                    existing.copy(
                        customerId = customerId, customerName = draft.customerName.trim(), customerPhone = phone,
                        deliveryAddress = draft.address.trim(), dropAddressId = dropAddressId ?: existing.dropAddressId,
                        subtotalPaise = subtotal, deliveryFeePaise = draft.deliveryFeePaise, totalPaise = total,
                        discountPaise = draft.discountPaise, paymentMethod = draft.paymentMethod.name, area = draft.area.trim(),
                        notes = draft.notes.trim(), orderAt = orderAt, updatedAt = now,
                        status = if (newStatus == oldStatus) existing.status else newStatus.stored.name,
                        requestedDeliveryAt = draft.requestedDeliveryAt,
                        reminderMinutesBefore = draft.reminderMinutesBefore,
                        reminderSentAt = if (deliveryChanged) null else existing.reminderSentAt,
                    ).withStatusTimestamps(oldStatus, newStatus, now),
                )
                db.orderDao().insertEvent(OrderEventEntity(orderId = existing.id, fromStatus = existing.status,
                    toStatus = if (newStatus == oldStatus) existing.status else newStatus.stored.name, actor = "OWNER",
                    note = "Order edited · total ${formatRupees(existing.totalPaise)} → ${formatRupees(total)}", at = now))
                recomputePayment(existing.id, now)
                existing.id
            }
        }
        val trigger = AdvanceReminderLogic.triggerAtMillis(draft.requestedDeliveryAt, draft.reminderMinutesBefore)
        if (draft.status == BizStatus.DELIVERED || draft.status == BizStatus.CANCELLED || trigger == null || trigger <= clock.now()) {
            reminderScheduler.cancel(id)
        } else {
            reminderScheduler.schedule(id, trigger)
        }
        audit.log(AuditCategory.ORDER, if (draft.orderId == null) "Order created" else "Order edited",
            "${draft.customerName.trim()} · ${formatRupees(draft.totalPaise)}")
        return id
    }

    private fun DraftLine.toEntity(orderId: Long, costs: Map<Long, Long>) = OrderItemEntity(
        orderId = orderId, menuItemId = productId, name = name.trim(), unitPricePaise = unitPricePaise, quantity = quantity,
        unitCostPaise = unitCostPaise ?: productId?.let(costs::get), unit = unit.trim().ifBlank { "plate" },
    )

    private fun OrderEntity.withStatusTimestamps(from: BizStatus, to: BizStatus, now: Long): OrderEntity {
        if (from == to) return this
        return copy(
            confirmedAt = if (to.isCommitted) confirmedAt ?: now else confirmedAt,
            customerConfirmedAt = if (to.isCommitted) customerConfirmedAt ?: now else customerConfirmedAt,
            readyAt = if (to == BizStatus.READY || to == BizStatus.DELIVERED) readyAt ?: now else readyAt,
            deliveredAt = if (to == BizStatus.DELIVERED) now else if (from == BizStatus.DELIVERED) null else deliveredAt,
            cancelledAt = if (to == BizStatus.CANCELLED) now else if (from == BizStatus.CANCELLED) null else cancelledAt,
            cancelReason = if (from == BizStatus.CANCELLED && to != BizStatus.CANCELLED) null else cancelReason,
        )
    }

    suspend fun setStatus(orderId: Long, status: BizStatus, reason: String? = null) {
        val now = clock.now()
        db.withTransaction {
            val o = dao.order(orderId) ?: return@withTransaction
            val from = BizStatus.ofStored(o.status)
            if (from == status) return@withTransaction
            dao.updateOrder(
                o.copy(status = status.stored.name, updatedAt = now, needsManualReview = false)
                    .withStatusTimestamps(from, status, now)
                    .let { if (status == BizStatus.CANCELLED) it.copy(cancelReason = reason?.trim()?.ifBlank { null }) else it },
            )
            db.orderDao().insertEvent(OrderEventEntity(orderId = orderId, fromStatus = o.status, toStatus = status.stored.name,
                actor = "OWNER", note = reason?.trim()?.takeIf { it.isNotBlank() }?.let { "Status: ${status.label} · $it" } ?: "Status: ${status.label}", at = now))
        }
        if (status == BizStatus.DELIVERED || status == BizStatus.CANCELLED) {
            reminderScheduler.cancel(orderId)
        } else {
            dao.order(orderId)?.let { o ->
                val trigger = AdvanceReminderLogic.triggerAtMillis(o.requestedDeliveryAt, o.reminderMinutesBefore)
                if (o.reminderSentAt == null && trigger != null && trigger > clock.now()) {
                    reminderScheduler.schedule(orderId, trigger)
                }
            }
        }
        audit.log(AuditCategory.ORDER, "Order status → ${status.label}", "Order #$orderId")
    }

    suspend fun deleteOrder(orderId: Long) {
        val o = dao.order(orderId) ?: return
        reminderScheduler.cancel(orderId)
        db.withTransaction { dao.deleteOrder(orderId) }
        audit.log(AuditCategory.ORDER, "Order deleted: ${o.orderNumber}", "${o.customerName} · ${formatRupees(o.totalPaise)}")
    }

    private suspend fun nextOrderNumber(orderAt: Long): String {
        val prefix = "SK-" + SimpleDateFormat("yyMMdd", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone(zone) }.format(Date(orderAt)) + "-"
        var n = dao.countWithPrefix(prefix) + 1
        while (dao.countNumber(prefix + n.toString().padStart(3, '0')) > 0) n++
        return prefix + n.toString().padStart(3, '0')
    }

    private suspend fun upsertCustomerForOrder(draft: OrderDraft, phone: String, now: Long): Long {
        val existing = dao.customerByPhone(phone)
        return if (existing == null) {
            dao.insertCustomer(
                CustomerEntity(
                    name = draft.customerName.trim(), phone = phone, address = draft.address.trim(), notes = draft.customerNotes.trim(),
                    createdAt = now, updatedAt = now, area = draft.area.trim(),
                ),
            )
        } else {
            dao.updateCustomer(
                existing.copy(
                    name = draft.customerName.trim().ifBlank { existing.name },
                    address = draft.address.trim().ifBlank { existing.address },
                    area = draft.area.trim().ifBlank { existing.area },
                    notes = draft.customerNotes.trim().ifBlank { existing.notes },
                    updatedAt = now,
                ),
            )
            existing.id
        }
    }

    private suspend fun ensureAddress(customerId: Long, address: String, now: Long): Long? {
        if (address.isBlank()) return null
        val cdao = db.customerDao()
        val all = cdao.addresses(customerId)
        all.firstOrNull { it.address.trim().equals(address, true) }?.let { return it.id }
        return cdao.insertAddress(
            CustomerAddressEntity(customerId = customerId, label = if (all.isEmpty()) "Home" else "Address ${all.size + 1}", address = address,
                latitude = null, longitude = null, isDefault = all.isEmpty(), createdAt = now, updatedAt = now),
        )
    }

    // ============================================================================================ payments
    fun observePayments(orderId: Long): Flow<List<PaymentView>> = dao.observePaymentsFor(orderId).map { list ->
        list.filter { it.status == PaymentRecordStatus.VERIFIED.name || it.status == PaymentRecordStatus.REFUND.name }.map {
            PaymentView(it.id, it.amountPaise, it.status == PaymentRecordStatus.REFUND.name, BizPaymentMethod.fromStored(it.method),
                it.verifiedAt ?: it.createdAt, it.screenshotNote.orEmpty())
        }
    }

    suspend fun addPayment(orderId: Long, amountPaise: Long, method: BizPaymentMethod, at: Long, note: String, refund: Boolean = false) {
        if (amountPaise <= 0) throw BusinessValidationException(listOf("Amount must be more than ₹0"))
        val now = clock.now()
        db.withTransaction {
            val o = dao.order(orderId) ?: throw BusinessValidationException(listOf("Order not found"))
            if (refund && amountPaise > o.paidAmountPaise) {
                throw BusinessValidationException(listOf("Refund cannot exceed the ${formatRupees(o.paidAmountPaise)} received"))
            }
            insertPayment(orderId, o.orderNumber, o.customerPhone, amountPaise, method, refund, at, note, now)
            if (!refund && o.paymentMethod.isBlank()) dao.updateOrder(o.copy(paymentMethod = method.name))
            recomputePayment(orderId, now)
        }
        audit.log(AuditCategory.PAYMENT, if (refund) "Refund recorded" else "Payment recorded", "Order #$orderId · ${formatRupees(amountPaise)} · ${method.label}")
    }

    suspend fun deletePayment(paymentId: Long) {
        val now = clock.now()
        db.withTransaction {
            val p = dao.payment(paymentId) ?: return@withTransaction
            dao.deletePayment(paymentId)
            recomputePayment(p.orderId, now)
        }
    }

    /** Marks the full balance as received in one tap. */
    suspend fun markFullyPaid(orderId: Long, method: BizPaymentMethod) {
        val o = dao.order(orderId) ?: return
        val due = o.totalPaise - o.paidAmountPaise
        if (due > 0) addPayment(orderId, due, method, clock.now(), "Balance received")
    }

    private suspend fun insertPayment(
        orderId: Long, number: String, phone: String, amount: Long, method: BizPaymentMethod, refund: Boolean, at: Long, note: String, now: Long,
    ) {
        dao.insertPayment(
            PaymentRecordEntity(
                orderId = orderId, orderNumber = number, customerPhone = phone, amountPaise = amount,
                method = PaymentMethod.valueOf(method.name).name,
                status = if (refund) PaymentRecordStatus.REFUND.name else PaymentRecordStatus.VERIFIED.name,
                screenshotNote = note.trim().ifBlank { null }, dedupeKey = "biz:" + UUID.randomUUID(), verifiedAt = at,
                verifiedBy = "OWNER", createdAt = at, updatedAt = now,
            ),
        )
    }

    private suspend fun recomputePayment(orderId: Long, now: Long) {
        val o = dao.order(orderId) ?: return
        val records = dao.paymentsFor(orderId)
        val received = records.filter { it.status == PaymentRecordStatus.VERIFIED.name }.sumOf { it.amountPaise }
        val refunded = records.filter { it.status == PaymentRecordStatus.REFUND.name }.sumOf { it.amountPaise }
        val net = received - refunded
        val status = Money.paymentStatus(o.totalPaise, net, refunded > 0)
        val last = records.maxOfOrNull { it.verifiedAt ?: it.createdAt }
        dao.setOrderPayment(orderId, status.stored.name, net, last, now)
    }

    // ============================================================================================ customers
    suspend fun findCustomerByPhone(raw: String): CustomerEntity? = normalizePhone(raw)?.let { dao.customerByPhone(it) }

    suspend fun createCustomer(name: String, phoneRaw: String, area: String, address: String, notes: String): Long {
        val phone = normalizePhone(phoneRaw) ?: throw BusinessValidationException(listOf("Enter a valid mobile number"))
        if (name.isBlank()) throw BusinessValidationException(listOf("Name is required"))
        val now = clock.now()
        val id = db.withTransaction {
            val clash = dao.customerByPhone(phone)
            if (clash != null) {
                throw BusinessValidationException(listOf("${clash.name} already uses this number — review existing customer"))
            }
            dao.insertCustomer(
                CustomerEntity(
                    name = name.trim(), phone = phone, address = address.trim(), notes = notes.trim(),
                    createdAt = now, updatedAt = now, area = area.trim(),
                ),
            )
        }
        audit.log(AuditCategory.CUSTOMER, "Customer added", name.trim())
        return id
    }

    suspend fun deleteCustomer(id: Long) {
        val c = dao.customer(id) ?: return
        db.withTransaction { dao.deleteCustomer(id) }
        audit.log(AuditCategory.CUSTOMER, "Customer deleted", c.name)
    }

    suspend fun saveCustomer(id: Long, name: String, phoneRaw: String, area: String, address: String, notes: String) {
        val phone = normalizePhone(phoneRaw) ?: throw BusinessValidationException(listOf("Enter a valid mobile number"))
        if (name.isBlank()) throw BusinessValidationException(listOf("Name is required"))
        db.withTransaction {
            val c = dao.customer(id) ?: return@withTransaction
            val clash = dao.customerByPhone(phone)
            if (clash != null && clash.id != id) {
                throw BusinessValidationException(listOf("${clash.name} already uses this number — a customer can only have one profile"))
            }
            dao.updateCustomer(c.copy(name = name.trim(), phone = phone, area = area.trim(), address = address.trim(), notes = notes.trim(),
                updatedAt = clock.now()))
            dao.renameCustomerOnOrders(id, name.trim(), phone)
        }
        audit.log(AuditCategory.CUSTOMER, "Customer updated", name.trim())
    }

    // ============================================================================================ expenses
    val customExpenseCategories: Flow<List<String>> = dao.observeSettings().map { list ->
        list.firstOrNull { it.key == SettingKeys.CUSTOM_EXPENSE_CATEGORIES }?.value
            ?.split("|")?.map { it.trim() }?.filter { it.isNotBlank() }?.distinct().orEmpty()
    }.distinctUntilChanged()

    suspend fun addCustomExpenseCategory(name: String) {
        val clean = name.trim().replace("|", "")
        if (clean.isBlank()) return
        val existing = (dao.setting(SettingKeys.CUSTOM_EXPENSE_CATEGORIES) ?: "")
            .split("|").map { it.trim() }.filter { it.isNotBlank() }
        if (existing.any { it.equals(clean, ignoreCase = true) }) return
        putSetting(SettingKeys.CUSTOM_EXPENSE_CATEGORIES, (existing + clean).joinToString("|"))
    }

    suspend fun saveExpense(input: ExpenseInput): Long {
        val errors = buildList {
            if (input.amountPaise <= 0) add("Amount must be more than ₹0")
            if (input.description.isBlank()) add("Expense name is required")
        }
        if (errors.isNotEmpty()) throw BusinessValidationException(errors)
        val now = clock.now()
        val storedCat = input.customCategory.trim().ifBlank { input.category.name }
        val id = if (input.id == null) {
            dao.insertExpense(ExpenseEntity(amountPaise = input.amountPaise, spentAt = input.spentAt, category = storedCat,
                description = input.description.trim(), orderId = input.orderId, notes = input.notes.trim(), createdAt = now, updatedAt = now,
                paymentMethod = input.paymentMethod.name))
        } else {
            val e = dao.expense(input.id) ?: throw BusinessValidationException(listOf("Expense not found"))
            dao.updateExpense(e.copy(amountPaise = input.amountPaise, spentAt = input.spentAt, category = storedCat,
                description = input.description.trim(), orderId = input.orderId, notes = input.notes.trim(), updatedAt = now,
                paymentMethod = input.paymentMethod.name))
            e.id
        }
        audit.log(AuditCategory.SYSTEM, "Expense saved", "${input.customCategory.ifBlank { input.category.label }} · ${formatRupees(input.amountPaise)}")
        return id
    }

    suspend fun deleteExpense(id: Long) = dao.deleteExpense(id)
    suspend fun expense(id: Long) = dao.expense(id)

    // ============================================================================================ closing
    val closings: Flow<List<DailyClosingEntity>> = dao.observeClosings()

    fun decodeClosing(e: DailyClosingEntity): ClosingSnapshot? = runCatching { json.decodeFromString(ClosingSnapshot.serializer(), e.snapshotJson) }.getOrNull()

    suspend fun closeDay(dayStart: Long, snapshot: ClosingSnapshot, notes: String) {
        val existing = dao.closing(dayStart)
        dao.upsertClosing(DailyClosingEntity(id = existing?.id ?: 0, dayStart = dayStart, closedAt = clock.now(),
            snapshotJson = json.encodeToString(ClosingSnapshot.serializer(), snapshot), notes = notes.trim()))
        audit.log(AuditCategory.SYSTEM, "Day closed", "Sales ${formatRupees(snapshot.totalSalesPaise)} · net ${formatRupees(snapshot.netProfitPaise)}")
    }

    // ============================================================================================ costs of old orders
    val itemsWithoutCost: Flow<Int> = dao.observeItemsWithoutCost()

    /** Explicit owner action: give pre-v8 items (which have no snapshot) today's product cost. */
    suspend fun applyCurrentCostToItemsWithoutCost(): Int {
        val n = db.withTransaction { dao.fillMissingCostSnapshots() }
        audit.log(AuditCategory.ORDER, "Cost snapshot filled for $n older order items", "Using current product costs, by owner request")
        return n
    }

    // ============================================================================================ backup log
    val backupLog = dao.observeBackupMetadata()

    suspend fun logBackup(kind: String, fileName: String, formatVersion: Int, orders: Int, customers: Int, expenses: Int, note: String) {
        dao.insertBackupMetadata(BackupMetadataEntity(at = clock.now(), kind = kind, fileName = fileName, formatVersion = formatVersion,
            schemaVersion = SCHEMA_VERSION, orders = orders, customers = customers, expenses = expenses, note = note))
    }

    // ============================================================================================ snapshot
    val snapshot: Flow<BusinessSnapshot> = combine(
        combine(dao.observeOrders(), dao.observeOrderItems(), dao.observePayments()) { o, i, p -> Triple(o, i, p) },
        dao.observeCustomers(),
        dao.observeExpenses(),
        products,
        settings,
    ) { (orders, items, payments), customers, expenses, products, settings ->
        buildSnapshot(orders, items, payments, customers, expenses, products, settings)
    }.flowOn(Dispatchers.Default)

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)

    /** One shared, always-fresh snapshot for every screen (null until the first load). */
    val live: kotlinx.coroutines.flow.StateFlow<BusinessSnapshot?> =
        snapshot.stateIn(scope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(15_000), null)

    private fun buildSnapshot(
        orders: List<OrderEntity>, items: List<OrderItemEntity>, payments: List<PaymentRecordEntity>, customers: List<CustomerEntity>,
        expenses: List<ExpenseEntity>, products: List<ProductView>, settings: BizSettings,
    ): BusinessSnapshot {
        val itemsByOrder = items.groupBy { it.orderId }
        val views = orders.map { o ->
            val its = itemsByOrder[o.id].orEmpty()
            OrderView(
                id = o.id, orderNumber = o.orderNumber, customerId = o.customerId, customerName = o.customerName, phone = o.customerPhone,
                area = o.area, address = o.deliveryAddress, status = BizStatus.ofStored(o.status),
                paymentStatus = paymentStatusOf(o), paymentMethod = BizPaymentMethod.fromStored(o.paymentMethod),
                orderAt = if (o.orderAt > 0) o.orderAt else o.createdAt, subtotalPaise = o.subtotalPaise, discountPaise = o.discountPaise,
                deliveryFeePaise = o.deliveryFeePaise, totalPaise = o.totalPaise, paidPaise = o.paidAmountPaise, items = its,
                notes = o.notes, source = runCatching { OrderSource.valueOf(o.source) }.getOrDefault(OrderSource.MANUAL),
                cancelReason = o.cancelReason, createdAt = o.createdAt, updatedAt = o.updatedAt,
                requestedDeliveryAt = o.requestedDeliveryAt,
                reminderMinutesBefore = o.reminderMinutesBefore,
                reminderSentAt = o.reminderSentAt,
            )
        }
        val fin = views.map { v ->
            FinOrder(
                id = v.id, orderNumber = v.orderNumber, customerKey = v.phone.ifBlank { "id:${v.customerId}" }, customerName = v.customerName,
                status = v.status, orderAt = v.orderAt, subtotalPaise = v.subtotalPaise, discountPaise = v.discountPaise,
                deliveryFeePaise = v.deliveryFeePaise, totalPaise = v.totalPaise, paidPaise = v.paidPaise,
                refunded = v.paymentStatus == BizPaymentStatus.REFUNDED,
                items = v.items.map { FinItem(it.menuItemId, it.name, it.quantity, it.unitPricePaise, it.unitCostPaise) },
                paymentMethod = v.paymentMethod,
            )
        }
        val finPayments = payments.mapNotNull { p ->
            val sign = when (p.status) {
                PaymentRecordStatus.VERIFIED.name -> 1
                PaymentRecordStatus.REFUND.name -> -1
                else -> return@mapNotNull null
            }
            FinPayment(p.orderId, sign * p.amountPaise, p.verifiedAt ?: p.createdAt, BizPaymentMethod.fromStored(p.method))
        }
        val finExpenses = expenses.map { FinExpense(it.id, it.amountPaise, it.spentAt, ExpenseCategory.fromStored(it.category), it.orderId) }
        val engine = FinanceEngine(fin, finExpenses, finPayments, settings, zone)
        val stats = engine.customerStats()
        val customerViews = customers.map { c ->
            val s = stats[c.phone]
            CustomerView(
                id = c.id, name = c.name, phone = c.phone, area = c.area, address = c.address, notes = c.notes, createdAt = c.createdAt,
                firstOrderAt = s?.firstOrderAt, lastOrderAt = s?.lastOrderAt, totalOrders = s?.totalOrders ?: 0,
                deliveredOrders = s?.deliveredOrders ?: 0, cancelledOrders = s?.cancelledOrders ?: 0,
                totalSpentPaise = s?.totalSpentPaise ?: 0, pendingBalancePaise = s?.pendingBalancePaise ?: 0,
                favourites = s?.favourites.orEmpty(),
            )
        }.sortedByDescending { it.lastOrderAt ?: it.createdAt }
        val numbers = orders.associate { it.id to it.orderNumber }
        val expenseViews = expenses.map {
            val known = ExpenseCategory.entries.firstOrNull { cat -> cat.name == it.category }
            val custom = if (known == null) it.category else ""
            ExpenseView(
                id = it.id, amountPaise = it.amountPaise, spentAt = it.spentAt,
                category = known ?: ExpenseCategory.MISCELLANEOUS, description = it.description,
                orderId = it.orderId, orderNumber = it.orderId?.let(numbers::get), notes = it.notes,
                customCategory = custom, paymentMethod = BizPaymentMethod.fromStored(it.paymentMethod) ?: BizPaymentMethod.CASH,
            )
        }
        return BusinessSnapshot(views, customerViews, expenseViews, products, settings, engine, items.count { it.unitCostPaise == null })
    }

    private fun paymentStatusOf(o: OrderEntity): BizPaymentStatus =
        if (o.paymentStatus == "REFUNDED" && o.paidAmountPaise <= 0) BizPaymentStatus.REFUNDED
        else Money.paymentStatus(o.totalPaise, o.paidAmountPaise, o.paymentStatus == "REFUNDED")

    companion object {
        const val SCHEMA_VERSION = 10

        /** Indian mobiles become +91XXXXXXXXXX; other numbers with 8–15 digits are kept as +digits. Null if not a number. */
        fun normalizePhone(raw: String): String? {
            com.sapnaskitchen.aiagent.core.validation.PhoneValidator.normalizeIndianMobile(raw)?.let { return it }
            val digits = raw.filter { it.isDigit() }
            return if (raw.trim().startsWith("+") && digits.length in 8..15) "+$digits" else null
        }
    }
}
