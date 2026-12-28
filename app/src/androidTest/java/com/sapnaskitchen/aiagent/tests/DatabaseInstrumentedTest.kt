package com.sapnaskitchen.aiagent.tests

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sapnaskitchen.aiagent.database.SkDatabase
import com.sapnaskitchen.aiagent.database.entity.ConversationEntity
import com.sapnaskitchen.aiagent.database.entity.DeliveryBookingEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun migration_2_to_3_moves_deliveries_and_renames_statuses() {
        val name = "migration-23.db"
        helper.createDatabase(name, 2).apply {
            execSQL("INSERT INTO menu_items (id,name,description,category,pricePaise,isVeg,isAvailable,prepTimeMinutes,createdAt,updatedAt) VALUES (1,'Thali','','Thali',25000,1,1,30,1,1)")
            execSQL("INSERT INTO customers (id,name,phone,address,latitude,longitude,notes,createdAt,updatedAt) VALUES (1,'Asha','+919876543210','45 Satellite Road',NULL,NULL,'',1,1)")
            execSQL("INSERT INTO orders (id,orderNumber,customerId,customerName,customerPhone,deliveryAddress,status,source,subtotalPaise,deliveryFeePaise,totalPaise,notes,estimatedDeliveryMinutes,createdAt,updatedAt,needsManualReview,receivedWhileClosed) VALUES (1,'SK-1',1,'Asha','+919876543210','45 Satellite Road','DELIVERED','MANUAL',50000,0,50000,'',180,100,900,0,0)")
            execSQL("INSERT INTO orders (id,orderNumber,customerId,customerName,customerPhone,deliveryAddress,status,source,subtotalPaise,deliveryFeePaise,totalPaise,notes,estimatedDeliveryMinutes,createdAt,updatedAt,needsManualReview,receivedWhileClosed) VALUES (2,'SK-2',1,'Asha','+919876543210','45 Satellite Road','PENDING_APPROVAL','MANUAL',75000,0,75000,'',180,200,200,1,1)")
            execSQL("INSERT INTO orders (id,orderNumber,customerId,customerName,customerPhone,deliveryAddress,status,source,subtotalPaise,deliveryFeePaise,totalPaise,notes,estimatedDeliveryMinutes,createdAt,updatedAt,needsManualReview,receivedWhileClosed) VALUES (3,'SK-3',1,'Asha','+919876543210','45 Satellite Road','OUT_FOR_DELIVERY','MANUAL',25000,0,25000,'',180,300,300,0,0)")
            execSQL("INSERT INTO order_items (id,orderId,menuItemId,name,unitPricePaise,quantity) VALUES (1,1,1,'Thali',25000,2)")
            execSQL("INSERT INTO deliveries (orderId,mode,status,porterReference,driverName,driverPhone,farePaise,updatedAt,bookedAt) VALUES (1,'MANUAL','DELIVERED','CRN1','Ravi',NULL,8000,900,555)")
            execSQL("INSERT INTO conversations (id,customerPhone,customerName,lastMessagePreview,lastMessageAt,unreadCount,createdAt,aiEnabled) VALUES (1,'+919876543210','Asha','',777,0,700,0)")
            execSQL("INSERT INTO messages (id,conversationId,direction,body,createdAt) VALUES (1,1,'NOTE','Gate code 12',701)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 3, true, SkDatabase.MIGRATION_2_3)
        db.query("SELECT status FROM orders ORDER BY id").use {
            val s = buildList { while (it.moveToNext()) add(it.getString(0)) }
            assertEquals(listOf("DELIVERED", "PENDING_OWNER_CONFIRMATION", "PICKED_UP"), s)
        }
        db.query("SELECT confirmedAt, estimatedDeliveryAt, deliveredAt, dropAddressId FROM orders WHERE id = 1").use {
            it.moveToFirst(); assertEquals(100L, it.getLong(0)); assertEquals(100L + 180 * 60000L, it.getLong(1)); assertEquals(900L, it.getLong(2)); assertEquals(1L, it.getLong(3))
        }
        db.query("SELECT confirmedAt FROM orders WHERE id = 2").use { it.moveToFirst(); assertEquals(true, it.isNull(0)) }
        db.query("SELECT orderId, attempt, status, porterReference, dropAddress, bookedAt, paymentMode FROM delivery_bookings").use {
            assertEquals(1, it.count); it.moveToFirst()
            assertEquals(1L, it.getLong(0)); assertEquals(1, it.getInt(1)); assertEquals("DELIVERED", it.getString(2))
            assertEquals("CRN1", it.getString(3)); assertEquals("45 Satellite Road", it.getString(4)); assertEquals(555L, it.getLong(5))
            assertEquals("NOT_RECORDED", it.getString(6))
        }
        db.query("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='deliveries'").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.query("SELECT customerId, label, address, isDefault FROM customer_addresses").use {
            assertEquals(1, it.count); it.moveToFirst(); assertEquals(1L, it.getLong(0)); assertEquals("Home", it.getString(1)); assertEquals(1, it.getInt(3))
        }
        db.query("SELECT COUNT(*) FROM order_events").use { it.moveToFirst(); assertEquals(3, it.getInt(0)) }
        db.query("SELECT aiEnabled, manualTakeover, sendLockHolder FROM conversations").use {
            it.moveToFirst(); assertEquals(0, it.getInt(0)); assertEquals(0, it.getInt(1)); assertEquals("NONE", it.getString(2))
        }
        db.query("SELECT author, source FROM messages").use { it.moveToFirst(); assertEquals("NOTE", it.getString(0)); assertEquals("APP", it.getString(1)) }
        db.query("SELECT isArchived FROM menu_items").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM order_items").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }

    @Test
    fun migration_3_to_4_adds_agent_state_and_keeps_chats() {
        val name = "migration-34.db"
        helper.createDatabase(name, 3).apply {
            execSQL("INSERT INTO conversations (id,customerPhone,customerName,lastMessagePreview,lastMessageAt,unreadCount,createdAt,aiEnabled,manualTakeover,sendLockHolder,sendLockUntil) VALUES (1,'+919876543210','Asha','hi',777,2,700,1,1,'OWNER',99)")
            execSQL("INSERT INTO messages (id,conversationId,direction,body,createdAt,author,source,outgoingState) VALUES (1,1,'INCOMING','hi',701,'CUSTOMER','NOTIFICATION','NONE')")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 4, true, SkDatabase.MIGRATION_3_4)
        db.query("SELECT agentState, manualTakeover, sendLockHolder, unreadCount FROM conversations WHERE id = 1").use {
            it.moveToFirst(); assertEquals("", it.getString(0)); assertEquals(1, it.getInt(1)); assertEquals("OWNER", it.getString(2)); assertEquals(2, it.getInt(3))
        }
        db.query("SELECT COUNT(*) FROM messages").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
    }

    @Test
    fun migration_4_to_5_adds_messaging_tables_and_keeps_bookings() {
        val name = "migration-45.db"
        helper.createDatabase(name, 4).apply {
            execSQL("INSERT INTO orders (id,orderNumber,customerId,customerName,customerPhone,deliveryAddress,status,source,subtotalPaise,deliveryFeePaise,totalPaise,notes,estimatedDeliveryMinutes,createdAt,updatedAt,needsManualReview,receivedWhileClosed,priorityRequested,priorityNote) VALUES (1,'SK-1',NULL,'Asha','+919876543210','Addr','BOOKED','MANUAL',50000,0,50000,'',180,100,100,0,0,0,'')")
            execSQL("INSERT INTO delivery_bookings (id,orderId,attempt,mode,status,porterReference,pickupAddress,dropAddress,paymentMode,createdAt,updatedAt,bookedAt) VALUES (1,1,1,'MANUAL','BOOKED','CRN1','Kitchen','Addr','NOT_RECORDED',100,100,100)")
            close()
        }
        val db = helper.runMigrationsAndValidate(name, 5, true, SkDatabase.MIGRATION_4_5)
        db.query("SELECT porterReference, trackingUrl FROM delivery_bookings WHERE id = 1").use {
            it.moveToFirst(); assertEquals("CRN1", it.getString(0)); assertTrue(it.isNull(1))
        }
        db.query("SELECT COUNT(*) FROM automation_messages").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM payment_qrs").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM menu_documents").use { it.moveToFirst(); assertEquals(0, it.getInt(0)) }
    }

    @Test
    fun full_chain_1_to_4_opens_with_room() {
        val name = "chain.db"
        helper.createDatabase(name, 1).apply {
            execSQL("INSERT INTO orders (id,orderNumber,customerId,customerName,customerPhone,deliveryAddress,status,source,subtotalPaise,deliveryFeePaise,totalPaise,notes,estimatedDeliveryMinutes,createdAt,updatedAt) VALUES (1,'SK-1',NULL,'Asha','+919876543210','Addr','CONFIRMED','MANUAL',50000,0,50000,'',180,100,100)")
            close()
        }
        helper.runMigrationsAndValidate(name, 5, true, SkDatabase.MIGRATION_1_2, SkDatabase.MIGRATION_2_3, SkDatabase.MIGRATION_3_4, SkDatabase.MIGRATION_4_5).close()
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.databaseBuilder(ctx, SkDatabase::class.java, name)
            .addMigrations(SkDatabase.MIGRATION_1_2, SkDatabase.MIGRATION_2_3, SkDatabase.MIGRATION_3_4, SkDatabase.MIGRATION_4_5,
                SkDatabase.MIGRATION_5_6, SkDatabase.MIGRATION_6_7, SkDatabase.MIGRATION_7_8).build()
        runTest {
            val o = room.orderDao().get(1)!!
            assertEquals("CONFIRMED", o.order.status)
            assertEquals(0, o.deliveries.size)
        }
        room.close()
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
            order(1, "PENDING_OWNER_CONFIRMATION", today + 1, review = true),
            order(2, "CONFIRMED", today + 2),
            order(3, "PREPARING", today + 3),
            order(4, "AWAITING_BOOKING", today + 4),
            order(5, "DELIVERED", today + 5, total = 54000).copy(deliveredAt = today + 50),
            order(6, "CANCELLED", today + 6, review = true), // closed → not counted for review
            order(7, "AWAITING_CONFIRMATION", today - 5_000), // yesterday, still pending
        ))
        dao.insertBooking(DeliveryBookingEntity(orderId = 4, attempt = 1, mode = "MANUAL", status = "FAILED", porterReference = "CRN",
            driverName = null, driverPhone = null, farePaise = null, pickupAddress = "K", dropAddress = "D", dropLatitude = null,
            dropLongitude = null, paymentMode = "NOT_RECORDED", failureReason = "Rider cancelled", createdAt = today + 10, updatedAt = today + 11, bookedAt = today + 10))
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
