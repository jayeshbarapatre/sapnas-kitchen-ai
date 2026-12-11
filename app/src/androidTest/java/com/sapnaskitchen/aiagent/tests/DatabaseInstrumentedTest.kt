package com.sapnaskitchen.aiagent.tests

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sapnaskitchen.aiagent.database.SkDatabase
import com.sapnaskitchen.aiagent.database.entity.ConversationEntity
import com.sapnaskitchen.aiagent.database.entity.DeliveryEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a device/emulator against real SQLite. */
@RunWith(AndroidJUnit4::class)
class DatabaseInstrumentedTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), SkDatabase::class.java)

    @Test
    fun migration_1_to_2_keeps_phase1_data_and_adds_defaults() {
        val name = "migration-test.db"
        helper.createDatabase(name, 1).apply {
            execSQL("INSERT INTO menu_items (id,name,description,category,pricePaise,isVeg,isAvailable,prepTimeMinutes,createdAt,updatedAt) VALUES (1,'Thali','','Thali',25000,1,1,30,1,1)")
            execSQL("INSERT INTO orders (id,orderNumber,customerId,customerName,customerPhone,deliveryAddress,status,source,subtotalPaise,deliveryFeePaise,totalPaise,notes,estimatedDeliveryMinutes,createdAt,updatedAt) VALUES (1,'SK-1',NULL,'Asha','+919876543210','Addr','CONFIRMED','MANUAL',50000,0,50000,'',180,100,100)")
            execSQL("INSERT INTO deliveries (orderId,mode,status,porterReference,driverName,driverPhone,farePaise,updatedAt) VALUES (1,'MANUAL','BOOKED','CRN1',NULL,NULL,NULL,555)")
            execSQL("INSERT INTO conversations (id,customerPhone,customerName,lastMessagePreview,lastMessageAt,unreadCount) VALUES (1,'+919876543210','Asha','',777,0)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 2, true, SkDatabase.MIGRATION_1_2)
        db.query("SELECT needsManualReview, receivedWhileClosed, totalPaise FROM orders WHERE id = 1").use {
            it.moveToFirst(); assertEquals(0, it.getInt(0)); assertEquals(0, it.getInt(1)); assertEquals(50000, it.getInt(2))
        }
        db.query("SELECT bookedAt FROM deliveries WHERE orderId = 1").use { it.moveToFirst(); assertEquals(555L, it.getLong(0)) }
        db.query("SELECT createdAt, aiEnabled FROM conversations WHERE id = 1").use {
            it.moveToFirst(); assertEquals(777L, it.getLong(0)); assertEquals(1, it.getInt(1))
        }
        db.query("SELECT COUNT(*) FROM menu_items").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }

    @Test
    fun dashboard_stats_are_calculated_from_room() = runTest {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, SkDatabase::class.java).build()
        val dao = db.orderDao()
        val today = 10_000L
        fun order(id: Long, status: String, created: Long, review: Boolean = false, total: Long = 1000) = OrderEntity(
            id = id, orderNumber = "SK-$id", customerId = null, customerName = "C", customerPhone = "+919876543210",
            deliveryAddress = "A", status = status, source = "MANUAL", subtotalPaise = total, deliveryFeePaise = 0,
            totalPaise = total, notes = "", estimatedDeliveryMinutes = 180, createdAt = created, updatedAt = created,
            needsManualReview = review, receivedWhileClosed = review,
        )
        dao.insertOrders(listOf(
            order(1, "PENDING_APPROVAL", today + 1, review = true),
            order(2, "CONFIRMED", today + 2),
            order(3, "PREPARING", today + 3),
            order(4, "READY", today + 4),
            order(5, "DELIVERED", today + 5, total = 54000),
            order(6, "CANCELLED", today + 6, review = true), // closed → not counted for review
            order(7, "PENDING_APPROVAL", today - 5_000),     // yesterday, still pending
        ))
        dao.upsertDelivery(DeliveryEntity(4, "MANUAL", "BOOKED", "CRN", null, null, null, today + 10, bookedAt = today + 10))
        db.conversationDao().insert(ConversationEntity(customerPhone = "+919000000001", customerName = "A", lastMessagePreview = "", lastMessageAt = today + 1, unreadCount = 0, createdAt = today + 1))
        db.conversationDao().insert(ConversationEntity(customerPhone = "+919000000002", customerName = "B", lastMessagePreview = "", lastMessageAt = today - 9_000, unreadCount = 0, createdAt = today - 9_000))

        val s = dao.observeDashboardStats(today).first()
        assertEquals(1, s.enquiries)
        assertEquals(6, s.ordersToday)
        assertEquals(2, s.pendingApproval)
        assertEquals(1, s.confirmed)
        assertEquals(1, s.preparing)
        assertEquals(1, s.ready)
        assertEquals(1, s.porterBookings)
        assertEquals(1, s.deliveredToday)
        assertEquals(1, s.manualReview)
        assertEquals(54000L, s.revenueTodayPaise)
        assertEquals(5, s.activeOrders)
        db.close()
    }

    @Test
    fun empty_database_gives_zero_stats() = runTest {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, SkDatabase::class.java).build()
        val s = db.orderDao().observeDashboardStats(0).first()
        assertEquals(0, s.ordersToday + s.pendingApproval + s.enquiries + s.manualReview + s.activeOrders)
        db.close()
    }
}
