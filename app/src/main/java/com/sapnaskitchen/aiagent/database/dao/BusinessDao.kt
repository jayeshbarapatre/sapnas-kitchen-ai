package com.sapnaskitchen.aiagent.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.sapnaskitchen.aiagent.database.entity.AppSettingEntity
import com.sapnaskitchen.aiagent.database.entity.BackupMetadataEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.DailyClosingEntity
import com.sapnaskitchen.aiagent.database.entity.ExpenseEntity
import com.sapnaskitchen.aiagent.database.entity.MenuItemEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import com.sapnaskitchen.aiagent.database.entity.PaymentRecordEntity
import com.sapnaskitchen.aiagent.database.entity.ProductCostEntity
import com.sapnaskitchen.aiagent.database.entity.ProductCostHistoryEntity
import kotlinx.coroutines.flow.Flow

/** Data access for the v8 business manager. Multi-step writes are wrapped in transactions by BusinessRepository. */
@Dao
interface BusinessDao {
    // ---------------------------------------------------------------- Orders (flat, for analytics and lists)
    @Query("SELECT * FROM orders ORDER BY orderAt DESC, id DESC")
    suspend fun ordersOnce(): List<OrderEntity>

    @Query("SELECT * FROM orders ORDER BY orderAt DESC, id DESC")
    fun observeOrders(): Flow<List<OrderEntity>>

    @Query("SELECT * FROM order_items")
    fun observeOrderItems(): Flow<List<OrderItemEntity>>

    @Query("SELECT * FROM orders WHERE id = :id")
    fun observeOrder(id: Long): Flow<OrderEntity?>

    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun order(id: Long): OrderEntity?

    @Query("SELECT * FROM order_items WHERE orderId = :orderId ORDER BY id")
    fun observeItems(orderId: Long): Flow<List<OrderItemEntity>>

    @Query("SELECT * FROM order_items WHERE orderId = :orderId ORDER BY id")
    suspend fun items(orderId: Long): List<OrderItemEntity>

    @Query("SELECT COUNT(*) FROM orders WHERE orderNumber LIKE :prefix || '%'")
    suspend fun countWithPrefix(prefix: String): Int

    @Query("SELECT COUNT(*) FROM orders WHERE orderNumber = :number")
    suspend fun countNumber(number: String): Int

    @Insert
    suspend fun insertOrder(order: OrderEntity): Long

    @Update
    suspend fun updateOrder(order: OrderEntity)

    @Insert
    suspend fun insertItems(items: List<OrderItemEntity>)

    @Query("DELETE FROM order_items WHERE orderId = :orderId")
    suspend fun deleteItems(orderId: Long)

    @Query("DELETE FROM orders WHERE id = :id")
    suspend fun deleteOrder(id: Long)

    @Query("SELECT * FROM orders WHERE requestedDeliveryAt IS NOT NULL AND reminderMinutesBefore > 0 AND reminderSentAt IS NULL AND status NOT IN ('DELIVERED', 'CANCELLED')")
    suspend fun ordersPendingReminder(): List<OrderEntity>

    @Query("UPDATE orders SET reminderSentAt = :sentAt WHERE id = :orderId")
    suspend fun markReminderSent(orderId: Long, sentAt: Long)

    /** Items saved before v8 have no cost snapshot. Fills them from the current product cost, only when asked. */
    @Query(
        """
        UPDATE order_items SET unitCostPaise = (SELECT pc.unitCostPaise FROM product_costs pc WHERE pc.productId = order_items.menuItemId)
        WHERE unitCostPaise IS NULL AND menuItemId IN (SELECT productId FROM product_costs)
        """
    )
    suspend fun fillMissingCostSnapshots(): Int

    @Query("SELECT COUNT(*) FROM order_items WHERE unitCostPaise IS NULL")
    fun observeItemsWithoutCost(): Flow<Int>

    // ---------------------------------------------------------------- Payments
    @Query("SELECT * FROM payment_records ORDER BY createdAt DESC, id DESC")
    fun observePayments(): Flow<List<PaymentRecordEntity>>

    @Query("SELECT * FROM payment_records WHERE orderId = :orderId ORDER BY createdAt DESC, id DESC")
    fun observePaymentsFor(orderId: Long): Flow<List<PaymentRecordEntity>>

    @Query("SELECT * FROM payment_records WHERE orderId = :orderId")
    suspend fun paymentsFor(orderId: Long): List<PaymentRecordEntity>

    @Insert
    suspend fun insertPayment(payment: PaymentRecordEntity): Long

    @Query("DELETE FROM payment_records WHERE id = :id")
    suspend fun deletePayment(id: Long)

    @Query("SELECT * FROM payment_records WHERE id = :id")
    suspend fun payment(id: Long): PaymentRecordEntity?

    @Query("UPDATE orders SET paymentStatus = :status, paidAmountPaise = :paid, paymentVerifiedAt = :at, updatedAt = :now WHERE id = :orderId")
    suspend fun setOrderPayment(orderId: Long, status: String, paid: Long, at: Long?, now: Long)

    // ---------------------------------------------------------------- Products & costing
    @Query("SELECT * FROM menu_items ORDER BY isArchived ASC, name COLLATE NOCASE")
    fun observeProducts(): Flow<List<MenuItemEntity>>

    @Query("SELECT * FROM menu_items")
    suspend fun products(): List<MenuItemEntity>

    @Query("SELECT * FROM menu_items WHERE id = :id")
    suspend fun product(id: Long): MenuItemEntity?

    @Insert
    suspend fun insertProduct(item: MenuItemEntity): Long

    @Update
    suspend fun updateProduct(item: MenuItemEntity)

    @Query("SELECT * FROM product_costs")
    fun observeCosts(): Flow<List<ProductCostEntity>>

    @Query("SELECT * FROM product_costs")
    suspend fun costs(): List<ProductCostEntity>

    @Query("SELECT * FROM product_costs WHERE productId = :productId")
    suspend fun cost(productId: Long): ProductCostEntity?

    @Upsert
    suspend fun upsertCost(cost: ProductCostEntity)

    @Insert
    suspend fun insertCostHistory(entry: ProductCostHistoryEntity): Long

    @Query("SELECT * FROM product_cost_history WHERE productId = :productId ORDER BY changedAt DESC, id DESC")
    fun observeCostHistory(productId: Long): Flow<List<ProductCostHistoryEntity>>

    @Query("SELECT COUNT(*) FROM order_items WHERE menuItemId = :productId")
    suspend fun productUsage(productId: Long): Int

    // ---------------------------------------------------------------- Customers
    @Query("SELECT * FROM customers ORDER BY updatedAt DESC")
    suspend fun customersOnce(): List<CustomerEntity>

    @Query("SELECT * FROM customers ORDER BY updatedAt DESC")
    fun observeCustomers(): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers WHERE id = :id")
    fun observeCustomer(id: Long): Flow<CustomerEntity?>

    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun customer(id: Long): CustomerEntity?

    @Query("SELECT * FROM customers WHERE phone = :phone")
    suspend fun customerByPhone(phone: String): CustomerEntity?

    @Insert
    suspend fun insertCustomer(customer: CustomerEntity): Long

    @Update
    suspend fun updateCustomer(customer: CustomerEntity)

    @Query("DELETE FROM customers WHERE id = :id")
    suspend fun deleteCustomer(id: Long)

    @Query("UPDATE orders SET customerName = :name, customerPhone = :phone WHERE customerId = :customerId")
    suspend fun renameCustomerOnOrders(customerId: Long, name: String, phone: String)

    // ---------------------------------------------------------------- Expenses
    @Query("SELECT * FROM expenses ORDER BY spentAt DESC, id DESC")
    suspend fun expensesOnce(): List<ExpenseEntity>

    @Query("SELECT * FROM expenses ORDER BY spentAt DESC, id DESC")
    fun observeExpenses(): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE orderId = :orderId ORDER BY spentAt DESC")
    fun observeExpensesFor(orderId: Long): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE id = :id")
    suspend fun expense(id: Long): ExpenseEntity?

    @Insert
    suspend fun insertExpense(expense: ExpenseEntity): Long

    @Update
    suspend fun updateExpense(expense: ExpenseEntity)

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteExpense(id: Long)

    // ---------------------------------------------------------------- Daily closing
    @Query("SELECT * FROM daily_closings ORDER BY dayStart DESC")
    fun observeClosings(): Flow<List<DailyClosingEntity>>

    @Query("SELECT * FROM daily_closings WHERE dayStart = :dayStart")
    suspend fun closing(dayStart: Long): DailyClosingEntity?

    @Upsert
    suspend fun upsertClosing(closing: DailyClosingEntity)

    // ---------------------------------------------------------------- Settings
    @Query("SELECT * FROM app_settings")
    fun observeSettings(): Flow<List<AppSettingEntity>>

    @Query("SELECT * FROM app_settings")
    suspend fun settings(): List<AppSettingEntity>

    @Query("SELECT value FROM app_settings WHERE `key` = :key")
    suspend fun setting(key: String): String?

    @Upsert
    suspend fun putSetting(setting: AppSettingEntity)

    // ---------------------------------------------------------------- Backup metadata
    @Insert
    suspend fun insertBackupMetadata(entry: BackupMetadataEntity): Long

    @Query("SELECT * FROM backup_metadata ORDER BY at DESC, id DESC LIMIT 20")
    fun observeBackupMetadata(): Flow<List<BackupMetadataEntity>>

    // ---------------------------------------------------------------- Backup: full table access
    @Query("SELECT * FROM product_costs") suspend fun allCosts(): List<ProductCostEntity>
    @Query("SELECT * FROM product_cost_history") suspend fun allCostHistory(): List<ProductCostHistoryEntity>
    @Query("SELECT * FROM expenses") suspend fun allExpenses(): List<ExpenseEntity>
    @Query("SELECT * FROM daily_closings") suspend fun allClosings(): List<DailyClosingEntity>
    @Query("SELECT * FROM backup_metadata") suspend fun allBackupMetadata(): List<BackupMetadataEntity>
    @Query("SELECT * FROM payment_records") suspend fun allPayments(): List<PaymentRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertCosts(items: List<ProductCostEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertCostHistoryAll(items: List<ProductCostHistoryEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertExpenses(items: List<ExpenseEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertClosings(items: List<DailyClosingEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertSettings(items: List<AppSettingEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertBackupMetadataAll(items: List<BackupMetadataEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertPayments(items: List<PaymentRecordEntity>)

    @Query("DELETE FROM product_costs") suspend fun clearCosts()
    @Query("DELETE FROM product_cost_history") suspend fun clearCostHistory()
    @Query("DELETE FROM expenses") suspend fun clearExpenses()
    @Query("DELETE FROM daily_closings") suspend fun clearClosings()
    @Query("DELETE FROM payment_records") suspend fun clearPayments()
    @Query("DELETE FROM app_settings WHERE `key` NOT LIKE 'lock.%'") suspend fun clearPortableSettings()
}
