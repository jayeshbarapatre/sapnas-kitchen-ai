package com.sapnaskitchen.aiagent.tests

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sapnaskitchen.aiagent.data.backup.BackupRepositoryImpl
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.DraftLine
import com.sapnaskitchen.aiagent.data.business.ExpenseInput
import com.sapnaskitchen.aiagent.data.business.OrderDraft
import com.sapnaskitchen.aiagent.data.business.ProductInput
import com.sapnaskitchen.aiagent.data.business.ProductView
import com.sapnaskitchen.aiagent.data.repository.AuditRepositoryImpl
import com.sapnaskitchen.aiagent.database.SkDatabase
import com.sapnaskitchen.aiagent.domain.business.BizPaymentMethod
import com.sapnaskitchen.aiagent.domain.business.BizPaymentStatus
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import com.sapnaskitchen.aiagent.domain.business.CostMode
import com.sapnaskitchen.aiagent.domain.business.DateRange
import com.sapnaskitchen.aiagent.domain.business.ExpenseCategory
import com.sapnaskitchen.aiagent.domain.business.FinanceEngine
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.IntegrationStatusRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.model.StoredTestResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId

/** Migration 7 → 8 and the business acceptance scenarios, on real SQLite. */
@RunWith(AndroidJUnit4::class)
class BusinessMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), SkDatabase::class.java)

    @Test
    fun migration_7_to_8_preserves_every_existing_row_and_backfills() {
        val name = "migration-78.db"
        helper.createDatabase(name, 7).apply {
            execSQL("INSERT INTO menu_items (id,name,description,category,pricePaise,isVeg,isAvailable,prepTimeMinutes,createdAt,updatedAt) VALUES (1,'Chicken Dry','','Chicken',12000,0,1,30,1,1)")
            execSQL("INSERT INTO customers (id,name,phone,address,latitude,longitude,notes,createdAt,updatedAt) VALUES (1,'Asha','+919876543210','12 Shanti Flats, Maninagar',NULL,NULL,'Likes spicy',10,10)")
            execSQL("INSERT INTO orders (id,orderNumber,customerId,customerName,customerPhone,deliveryAddress,status,source,subtotalPaise,deliveryFeePaise,totalPaise,notes,estimatedDeliveryMinutes,createdAt,updatedAt,paymentStatus,paidAmountPaise) VALUES (1,'SK-261216-001',1,'Asha','+919876543210','12 Shanti Flats','CONFIRMED','WHATSAPP',12000,0,12000,'',60,1765000000000,1765000000000,'PAID_VERIFIED',12000)")
            execSQL("INSERT INTO orders (id,orderNumber,customerId,customerName,customerPhone,deliveryAddress,status,source,subtotalPaise,deliveryFeePaise,totalPaise,notes,estimatedDeliveryMinutes,createdAt,updatedAt) VALUES (2,'SK-261216-002',1,'Asha','+919876543210','12 Shanti Flats','CANCELLED','MANUAL',24000,0,24000,'',60,1765000100000,1765000100000)")
            execSQL("INSERT INTO order_items (id,orderId,menuItemId,name,unitPricePaise,quantity) VALUES (1,1,1,'Chicken Dry',12000,1)")
            execSQL("INSERT INTO order_items (id,orderId,menuItemId,name,unitPricePaise,quantity) VALUES (2,2,1,'Chicken Dry',12000,2)")
            execSQL("INSERT INTO payment_records (id,orderId,orderNumber,customerPhone,amountPaise,method,status,dedupeKey,createdAt,updatedAt) VALUES (1,1,'SK-261216-001','+919876543210',12000,'UPI_QR','VERIFIED','k1',5,5)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 8, true, SkDatabase.MIGRATION_7_8)
        fun count(t: String) = db.query("SELECT COUNT(*) FROM $t").use { it.moveToFirst(); it.getInt(0) }
        assertEquals(1, count("menu_items")); assertEquals(1, count("customers")); assertEquals(2, count("orders"))
        assertEquals(2, count("order_items")); assertEquals(1, count("payment_records"))
        db.query("SELECT orderAt, createdAt, discountPaise, paymentMethod, area, totalPaise, paymentStatus, status FROM orders WHERE id = 1").use {
            it.moveToFirst()
            assertEquals(it.getLong(1), it.getLong(0)) // orderAt backfilled from createdAt
            assertEquals(0L, it.getLong(2)); assertEquals("UPI", it.getString(3)); assertEquals("", it.getString(4))
            assertEquals(12000L, it.getLong(5)); assertEquals("PAID_VERIFIED", it.getString(6)); assertEquals("CONFIRMED", it.getString(7))
        }
        db.query("SELECT paymentMethod FROM orders WHERE id = 2").use { it.moveToFirst(); assertEquals("", it.getString(0)) }
        db.query("SELECT unitCostPaise, unitPricePaise FROM order_items WHERE id = 1").use {
            it.moveToFirst(); assertTrue(it.isNull(0)); assertEquals(12000L, it.getLong(1))
        }
        db.query("SELECT name, phone, address, notes, area FROM customers").use {
            it.moveToFirst(); assertEquals("Asha", it.getString(0)); assertEquals("+919876543210", it.getString(1))
            assertEquals("Likes spicy", it.getString(3)); assertEquals("", it.getString(4))
        }
        for (t in listOf("product_costs", "product_cost_history", "expenses", "daily_closings", "app_settings", "backup_metadata")) assertEquals(0, count(t))
        db.close()

        // Full chain 1 → 8 still validates.
        val chain = "migration-chain-18.db"
        helper.createDatabase(chain, 1).close()
        helper.runMigrationsAndValidate(chain, 8, true, SkDatabase.MIGRATION_1_2, SkDatabase.MIGRATION_2_3, SkDatabase.MIGRATION_3_4,
            SkDatabase.MIGRATION_4_5, SkDatabase.MIGRATION_5_6, SkDatabase.MIGRATION_6_7, SkDatabase.MIGRATION_7_8).close()
    }
}

@RunWith(AndroidJUnit4::class)
class BusinessAcceptanceTest {
    private lateinit var db: SkDatabase
    private lateinit var repo: BusinessRepository
    private var now = System.currentTimeMillis()
    private val zone = ZoneId.systemDefault()
    private val month get() = DateRange.month(LocalDate.now(zone), zone)

    private class FakeSettings : SettingsRepository {
        override val settings = MutableStateFlow(OwnerSettings())
        override val integrationConfig = MutableStateFlow(IntegrationConfig())
        override suspend fun update(transform: (OwnerSettings) -> OwnerSettings) { settings.value = transform(settings.value) }
        override suspend fun updateIntegrationConfig(transform: (IntegrationConfig) -> IntegrationConfig) { integrationConfig.value = transform(integrationConfig.value) }
        override suspend fun replaceAll(settings: OwnerSettings, config: IntegrationConfig) { this.settings.value = settings; integrationConfig.value = config }
    }

    private class FakeStatus : IntegrationStatusRepository {
        override val results = MutableStateFlow<Map<IntegrationType, StoredTestResult>>(emptyMap())
        override suspend fun record(type: IntegrationType, result: ConnectionTestResult) {}
        override suspend fun clear(type: IntegrationType) {}
        override suspend fun clearAll() {}
    }

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, SkDatabase::class.java).build()
        val clock = com.sapnaskitchen.aiagent.core.time.Clock { now }
        repo = BusinessRepository(db, db.businessDao(), AuditRepositoryImpl(db.auditDao(), clock), clock)
        repo.ensureInitialCatalogue()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun product(name: String): ProductView = repo.products.first().first { it.name == name }
    private suspend fun snap() = repo.snapshot.first()
    private suspend fun engine(): FinanceEngine = snap().engine
    private suspend fun line(name: String, qty: Int) = product(name).let { DraftLine(it.id, it.name, it.sellingPricePaise, qty) }

    private suspend fun order(
        phone: String, name: String, lines: List<DraftLine>, received: Long = 0, discount: Long = 0, delivery: Long = 0,
        status: BizStatus = BizStatus.CONFIRMED,
    ): Long {
        now += 1000
        return repo.saveOrder(OrderDraft(customerName = name, phone = phone, area = "Maninagar", address = "12 Shanti Flats", orderAt = now,
            lines = lines, discountPaise = discount, deliveryFeePaise = delivery, paymentMethod = BizPaymentMethod.UPI, status = status,
            amountReceivedPaise = received))
    }

    @Test
    fun seeded_catalogue_has_both_products_with_costs_and_is_idempotent() = runBlocking {
        repo.ensureInitialCatalogue()
        val list = repo.products.first()
        assertEquals(2, list.size)
        assertEquals(42_000L, product("Chicken Dry").sellingPricePaise); assertEquals(21_000L, product("Chicken Dry").unitCostPaise)
        assertEquals(42_000L, product("Chicken Curry").sellingPricePaise); assertEquals(22_000L, product("Chicken Curry").unitCostPaise)
    }

    @Test
    fun scenarios_1_to_4_orders_customers_payments() = runBlocking {
        // 1. New customer, Chicken Dry, paid by UPI.
        val o1 = order("98765 43210", "Asha Patel", listOf(line("Chicken Dry", 1)), received = 42_000)
        var s = snap()
        assertEquals(1, s.customers.size)
        val v1 = s.orders.first { it.id == o1 }
        assertEquals(42_000L, v1.totalPaise); assertEquals(BizPaymentStatus.PAID, v1.paymentStatus)
        assertEquals(21_000L, v1.items.single().unitCostPaise); assertEquals(21_000L, v1.grossProfitPaise)

        // 2. Same customer (different phone formatting) orders Chicken Curry: no duplicate customer.
        order("+91 9876543210", "Asha Patel", listOf(line("Chicken Curry", 1)))
        s = snap()
        assertEquals(1, s.customers.size); assertEquals(2, s.customers.single().totalOrders)
        assertTrue(s.customers.single().isRepeat)

        // 3. Multiple products with discount and delivery charge.
        val o3 = order("9123456780", "Ravi", listOf(line("Chicken Dry", 2), line("Chicken Curry", 1)), discount = 2_000, delivery = 3_000)
        val v3 = snap().orders.first { it.id == o3 }
        assertEquals(126_000L, v3.subtotalPaise); assertEquals(127_000L, v3.totalPaise); assertEquals(124_000L, v3.productRevenuePaise)
        assertEquals(64_000L, v3.productCostPaise)

        // 4. Partial payment, then the rest.
        repo.addPayment(o3, 50_000, BizPaymentMethod.CASH, now, "Advance")
        var p = snap().orders.first { it.id == o3 }
        assertEquals(BizPaymentStatus.PARTIALLY_PAID, p.paymentStatus); assertEquals(77_000L, p.balancePaise)
        assertEquals(77_000L + 42_000L, engine().outstandingPaise()) // o3 balance + o2 unpaid
        repo.addPayment(o3, 77_000, BizPaymentMethod.UPI, now, "")
        p = snap().orders.first { it.id == o3 }
        assertEquals(BizPaymentStatus.PAID, p.paymentStatus); assertEquals(0L, p.balancePaise)
    }

    @Test
    fun scenario_6_cost_change_keeps_old_profit_and_records_history() = runBlocking {
        val old = order("9876543210", "Asha", listOf(line("Chicken Dry", 1)))
        val dry = product("Chicken Dry")
        repo.saveProduct(ProductInput(dry.id, dry.name, dry.sellingPricePaise, dry.portion, CostMode.TOTAL, 25_000, 0, 0, 0, 0, 0, 0, note = "Chicken price up"))
        val new = order("9876543210", "Asha", listOf(line("Chicken Dry", 1)))
        val s = snap()
        assertEquals(21_000L, s.orders.first { it.id == old }.items.single().unitCostPaise)
        assertEquals(25_000L, s.orders.first { it.id == new }.items.single().unitCostPaise)
        assertEquals(21_000L, s.orders.first { it.id == old }.grossProfitPaise)
        assertEquals(17_000L, s.orders.first { it.id == new }.grossProfitPaise)
        assertTrue(db.businessDao().observeCostHistory(dry.id).first().any { it.unitCostPaise == 25_000L })
    }

    @Test
    fun scenarios_7_8_cancel_excluded_and_expense_lowers_net() = runBlocking {
        order("9876543210", "Asha", listOf(line("Chicken Dry", 1)))
        val c = order("9123456780", "Ravi", listOf(line("Chicken Curry", 2)))
        var sum = engine().summary(month)
        assertEquals(126_000L, sum.productRevenuePaise)
        repo.setStatus(c, BizStatus.CANCELLED, "Customer cancelled")
        sum = engine().summary(month)
        assertEquals(42_000L, sum.productRevenuePaise); assertEquals(1, sum.saleOrders); assertEquals(1, sum.cancelledOrders)
        assertEquals(21_000L, sum.grossProfitPaise); assertEquals(21_000L, sum.netProfitPaise)

        // 8. Operating expense lowers net profit; ingredient purchase does not double count (estimated-cost mode).
        repo.saveExpense(ExpenseInput(amountPaise = 5_000, spentAt = now, category = ExpenseCategory.ELECTRICITY, description = "Bill share", orderId = null, notes = ""))
        repo.saveExpense(ExpenseInput(amountPaise = 30_000, spentAt = now, category = ExpenseCategory.RAW_CHICKEN, description = "2 kg", orderId = null, notes = ""))
        sum = engine().summary(month)
        assertEquals(21_000L, sum.grossProfitPaise); assertEquals(16_000L, sum.netProfitPaise)
        assertEquals(35_000L, sum.totalExpensesPaise)
    }

    @Test
    fun scenario_10_backup_clear_restore_preserves_everything() = runBlocking {
        val o = order("9876543210", "Asha", listOf(line("Chicken Dry", 2)), received = 40_000)
        repo.saveExpense(ExpenseInput(amountPaise = 7_500, spentAt = now, category = ExpenseCategory.PACKAGING, description = "Containers", orderId = o, notes = ""))
        repo.setMonthlyTarget(120)
        val before = snap()
        val beforeSummary = before.engine.summary(month)
        val backup = BackupRepositoryImpl(db, FakeSettings(), FakeStatus(), AuditRepositoryImpl(db.auditDao()) { now }) { now }
        val out = ByteArrayOutputStream()
        backup.export("correct horse".toCharArray()) { out.write(it) }
        val bytes = out.toByteArray()

        db.clearAllTables()
        assertEquals(0, snap().orders.size)

        val inspected = backup.inspect(bytes, "correct horse".toCharArray())
        assertEquals(1, inspected.orders); assertEquals(1, inspected.expenses); assertEquals(1, inspected.customers)
        backup.restore(bytes, "correct horse".toCharArray())
        val after = snap()
        assertEquals(before.orders.map { it.copy(updatedAt = 0) }, after.orders.map { it.copy(updatedAt = 0) })
        assertEquals(before.customers, after.customers)
        assertEquals(before.expenses, after.expenses)
        assertEquals(before.products.map { it.id to it.unitCostPaise }, after.products.map { it.id to it.unitCostPaise })
        assertEquals(120, after.settings.monthlyTarget)
        assertEquals(beforeSummary, after.engine.summary(month))

        // Wrong password never changes data.
        val failed = runCatching { backup.restore(bytes, "wrong password".toCharArray()) }
        assertTrue(failed.isFailure)
        assertEquals(1, snap().orders.size)
    }

    @Test
    fun scenarios_11_12_target_and_reports_use_real_orders() = runBlocking {
        repo.setMonthlyTarget(150)
        repeat(3) { order("98765432${10 + it}", "Customer $it", listOf(line("Chicken Dry", 1))) }
        order("9000000001", "Unconfirmed", listOf(line("Chicken Curry", 1)), status = BizStatus.RECEIVED)
        val e = engine()
        val t = e.target(LocalDate.now(zone).withDayOfMonth(1), LocalDate.now(zone))
        assertEquals(150, t.target); assertEquals(3, t.achieved); assertEquals(147, t.remaining)
        val day = DateRange.day(LocalDate.now(zone), zone)
        val trend = e.trend(month, FinanceEngine.Bucket.DAY)
        assertEquals(e.summary(month).productRevenuePaise, trend.sumOf { it.revenuePaise })
        assertEquals(126_000L, e.summary(day).productRevenuePaise)
        assertEquals(e.summary(month).saleOrders, e.trend(month, FinanceEngine.Bucket.WEEK).sumOf { it.orders })
        assertNull(e.target(LocalDate.now(zone).withDayOfMonth(1), LocalDate.now(zone)).previousMonthAchieved)
    }
}
