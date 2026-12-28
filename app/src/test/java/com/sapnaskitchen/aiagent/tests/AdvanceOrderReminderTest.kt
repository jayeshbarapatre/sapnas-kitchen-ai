package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.data.business.AdvanceReminderLogic
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime

class AdvanceOrderReminderTest {

    private fun istMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(AdvanceReminderLogic.KOLKATA).toInstant().toEpochMilli()

    @Test fun `default 3 hour reminder triggers at 8 AM IST for 11 AM delivery`() {
        val delivery = istMillis(2026, 12, 31, 11, 0)
        val trigger = AdvanceReminderLogic.triggerAtMillis(delivery, 180)!!
        val zdt = Instant.ofEpochMilli(trigger).atZone(AdvanceReminderLogic.KOLKATA)
        assertEquals(2026, zdt.year)
        assertEquals(12, zdt.monthValue)
        assertEquals(31, zdt.dayOfMonth)
        assertEquals(8, zdt.hour)
        assertEquals(0, zdt.minute)
    }

    @Test fun `1 day before reminder triggers on previous day`() {
        val delivery = istMillis(2026, 12, 31, 11, 0)
        val trigger = AdvanceReminderLogic.triggerAtMillis(delivery, 1440)!!
        val zdt = Instant.ofEpochMilli(trigger).atZone(AdvanceReminderLogic.KOLKATA)
        assertEquals(30, zdt.dayOfMonth)
        assertEquals(11, zdt.hour)
    }

    @Test fun `disabled reminder returns null trigger`() {
        val delivery = istMillis(2026, 12, 31, 11, 0)
        assertNull(AdvanceReminderLogic.triggerAtMillis(delivery, 0))
        assertNull(AdvanceReminderLogic.triggerAtMillis(null, 180))
    }

    @Test fun `past reminder detection catches already-passed trigger time`() {
        val delivery = istMillis(2026, 12, 28, 13, 0)
        val now = istMillis(2026, 12, 28, 12, 0)
        // 3 hours before 1:00 PM is 10:00 AM <= 12:00 PM (past)
        assertTrue(AdvanceReminderLogic.isReminderInPast(delivery, 180, now))
        // 30 min before 1:00 PM is 12:30 PM > 12:00 PM (future)
        assertFalse(AdvanceReminderLogic.isReminderInPast(delivery, 30, now))
    }

    @Test fun `notification body matches exact Ravi example format`() {
        val delivery = istMillis(2026, 12, 31, 11, 0)
        val notifyAt = istMillis(2026, 12, 31, 8, 0)
        val items = listOf(
            OrderItemEntity(orderId = 1, menuItemId = 1, name = "Chicken Masala", unitPricePaise = 30000, quantity = 1, unit = "500 gm"),
            OrderItemEntity(orderId = 1, menuItemId = 2, name = "Chicken Gravy", unitPricePaise = 50000, quantity = 1, unit = "1 kg"),
        )
        val body = AdvanceReminderLogic.buildNotificationBody(
            customerName = "Ravi",
            customerPhone = "9876543210",
            items = items,
            requestedDeliveryAt = delivery,
            nowMillis = notifyAt,
        )
        assertTrue(body.contains("Upcoming Advance Order!"))
        assertTrue(body.contains("Customer: Ravi"))
        assertTrue(body.contains("Mobile: 9876543210"))
        assertTrue(body.contains("- Chicken Masala: 500 gm"))
        assertTrue(body.contains("- Chicken Gravy: 1 kg"))
        assertTrue(body.contains("Delivery scheduled: Today at 11:00 AM."))
        assertTrue(body.contains("Please prepare this order."))
    }
}
