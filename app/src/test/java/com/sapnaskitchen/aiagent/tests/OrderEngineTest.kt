package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.domain.model.ApprovalPreferences
import com.sapnaskitchen.aiagent.domain.model.DeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.OrderEdit
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.MenuRemoval
import com.sapnaskitchen.aiagent.domain.usecase.AdvanceToDeliveryUseCase
import com.sapnaskitchen.aiagent.domain.usecase.ConfirmDropLocationUseCase
import com.sapnaskitchen.aiagent.domain.usecase.CreateManualOrderUseCase
import com.sapnaskitchen.aiagent.domain.usecase.EditOrderUseCase
import com.sapnaskitchen.aiagent.domain.usecase.LocationRules
import com.sapnaskitchen.aiagent.domain.usecase.MarkBookingFailedUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle
import com.sapnaskitchen.aiagent.domain.usecase.OrderRules
import com.sapnaskitchen.aiagent.domain.usecase.RecordCustomerConfirmationUseCase
import com.sapnaskitchen.aiagent.domain.usecase.RecordManualPorterBookingUseCase
import com.sapnaskitchen.aiagent.domain.usecase.SetPriorityRequestUseCase
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderEngineTest {
    private val openNoApproval = OwnerSettings(
        setupCompleted = true, businessAddress = "Sapna's Kitchen, Navrangpura, Ahmedabad 380009",
        kitchenStatus = KitchenStatus.OPEN, approvals = ApprovalPreferences(approveEveryOrder = false),
        pickupLatitude = 23.0365, pickupLongitude = 72.5611,
    )

    private class Env(settings: OwnerSettings) {
        val clock = TestClock()
        val orders = FakeOrders(clock)
        val audit = FakeAudit()
        val menu = FakeMenu(THALI, KHICHDI, DHOKLA)
        val settings = FakeSettingsRepository(settings)
        val lifecycle = OrderLifecycle(orders, audit, clock)
        val create = CreateManualOrderUseCase(orders, this.settings, audit, menu, clock)
        val confirmCustomer = RecordCustomerConfirmationUseCase(orders, this.settings, lifecycle, clock)
        val book = RecordManualPorterBookingUseCase(orders, audit, clock, this.settings, lifecycle)
        val advance = AdvanceToDeliveryUseCase(orders, this.settings, lifecycle)
        fun order(id: Long = 1) = orders.orders.value.first { it.id == id }
    }

    private fun request(
        phone: String = "9876543210", address: String = "45 Satellite Road, Ahmedabad 380015",
        confirmed: Boolean = true, vararg lines: Pair<Long, Int> = arrayOf(1L to 2),
    ) = NewOrderRequest(
        customerName = "Asha", customerPhone = phone, deliveryAddress = address,
        items = lines.map { (id, q) -> line(listOf(THALI, KHICHDI, DHOKLA).first { it.id == id }, q) },
        deliveryFeePaise = 0, notes = "", customerConfirmed = confirmed,
    )

    // ---------- Status machine ----------

    @Test fun `every status has a whitelisted transition set and terminal states have none`() {
        OrderStatus.entries.forEach { s ->
            if (s.isTerminal) assertTrue(s.allowedTargets().isEmpty()) else assertTrue("$s has no exits", s.allowedTargets().isNotEmpty())
            assertFalse("$s must not loop to itself", s.canTransitionTo(s))
        }
    }

    @Test fun `invalid transitions are rejected`() = runTest {
        val e = Env(openNoApproval)
        e.create(request())
        assertEquals(OrderStatus.CONFIRMED, e.order().status)
        assertTrue(e.lifecycle.transition(1, OrderStatus.DELIVERED, "OWNER") is ActionResult.Blocked)
        assertTrue(e.lifecycle.transition(1, OrderStatus.BOOKED, "OWNER") is ActionResult.Blocked)
        assertTrue(e.lifecycle.transition(1, OrderStatus.NEW, "OWNER") is ActionResult.Blocked)
        assertEquals(OrderStatus.CONFIRMED, e.order().status)
    }

    @Test fun `old stored status names map onto the new lifecycle`() {
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, OrderStatus.fromStored("PENDING_APPROVAL"))
        assertEquals(OrderStatus.PICKED_UP, OrderStatus.fromStored("OUT_FOR_DELIVERY"))
        assertEquals(OrderStatus.READY, OrderStatus.fromStored("READY"))
        assertEquals(OrderStatus.NEEDS_MANUAL_REVIEW, OrderStatus.fromStored("SOMETHING_UNKNOWN"))
    }

    // ---------- Creation, pricing, confirmation ----------

    @Test fun `prices always come from the local menu, never from the request`() = runTest {
        val e = Env(openNoApproval)
        val r = e.create(request().copy(items = listOf(line(THALI, 2, fakePrice = 1))))
        assertTrue(r is CreateManualOrderUseCase.Result.Created)
        assertEquals(50_000L, e.order().totalPaise)
        assertEquals("Gujarati Thali", e.order().items.single().name)
    }

    @Test fun `unavailable, archived or unknown dishes are rejected`() = runTest {
        val e = Env(openNoApproval)
        assertTrue(e.create(request(lines = arrayOf(3L to 1))) is CreateManualOrderUseCase.Result.Invalid) // Dhokla unavailable
        e.menu.setArchived(2, true)
        assertTrue(e.create(request(lines = arrayOf(2L to 1))) is CreateManualOrderUseCase.Result.Invalid)
        assertTrue(e.create(request().copy(items = listOf(line(THALI, 1).copy(menuItemId = 99)))) is CreateManualOrderUseCase.Result.Invalid)
        assertTrue(e.orders.orders.value.isEmpty())
    }

    @Test fun `without customer confirmation the order waits and cannot be confirmed by the owner`() = runTest {
        val e = Env(openNoApproval)
        e.create(request(confirmed = false))
        assertEquals(OrderStatus.AWAITING_CONFIRMATION, e.order().status)
        assertNull(e.order().confirmedAt)
        assertNull(e.order().estimatedDeliveryAt)
        assertTrue(e.lifecycle.transition(1, OrderStatus.CONFIRMED, "OWNER") is ActionResult.Blocked)
        assertTrue(e.lifecycle.transition(1, OrderStatus.PENDING_OWNER_CONFIRMATION, "OWNER") is ActionResult.Blocked)

        assertEquals(ActionResult.Success, e.confirmCustomer(1))
        assertEquals(OrderStatus.CONFIRMED, e.order().status)
        assertNotNull(e.order().customerConfirmedAt)
    }

    @Test fun `customer confirmation still respects owner approval rules and closed kitchen`() = runTest {
        val e = Env(openNoApproval.copy(kitchenStatus = KitchenStatus.CLOSED))
        e.create(request(confirmed = false))
        e.confirmCustomer(1)
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, e.order().status)
    }

    @Test fun `kitchen capacity reached sends new orders to owner approval`() = runTest {
        val e = Env(openNoApproval.copy(maxActiveOrders = 1))
        e.create(request())
        assertEquals(OrderStatus.CONFIRMED, e.order(1).status)
        e.create(request(phone = "9876500000"))
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, e.order(2).status)
    }

    @Test fun `ETA is measured from confirmation, not from the enquiry`() = runTest {
        val e = Env(openNoApproval.copy(kitchenStatus = KitchenStatus.CLOSED))
        e.create(request())
        val created = e.order().createdAt
        assertNull(e.order().estimatedDeliveryAt)
        e.clock.advanceMinutes(90) // owner approves 90 minutes later
        assertEquals(ActionResult.Success, e.lifecycle.transition(1, OrderStatus.CONFIRMED, "OWNER"))
        val o = e.order()
        assertEquals(created + 90 * 60_000L, o.confirmedAt)
        assertEquals(o.confirmedAt!! + 180 * 60_000L, o.estimatedDeliveryAt)
        assertNotNull(o.ownerApprovedAt)
    }

    @Test fun `priority request is recorded but never changes the ETA`() = runTest {
        val e = Env(openNoApproval)
        e.create(request())
        val eta = e.order().estimatedDeliveryAt
        assertEquals(ActionResult.Success, SetPriorityRequestUseCase(e.orders, e.audit, e.clock)(1, true, "Needs it by 1 pm"))
        assertTrue(e.order().priorityRequested)
        assertEquals(eta, e.order().estimatedDeliveryAt)
        assertTrue(e.orders.events.value.any { it.note.startsWith("PRIORITY_REQUESTED") })
    }

    // ---------- Duplicates ----------

    @Test fun `same request key never creates a second order`() = runTest {
        val e = Env(openNoApproval)
        e.create(request().copy(requestKey = "wa-msg-1"))
        val r = e.create(request(phone = "9000000001").copy(requestKey = "wa-msg-1"))
        assertTrue(r is CreateManualOrderUseCase.Result.Duplicate && r.sameRequestKey)
        assertEquals(1, e.orders.orders.value.size)
    }

    @Test fun `same phone and items within 30 minutes is a possible duplicate unless the owner allows it`() = runTest {
        val e = Env(openNoApproval)
        e.create(request())
        e.clock.advanceMinutes(10)
        assertTrue(e.create(request()) is CreateManualOrderUseCase.Result.Duplicate)
        assertTrue(e.create(request().copy(allowPossibleDuplicate = true)) is CreateManualOrderUseCase.Result.Created)
        e.clock.advanceMinutes(40)
        assertTrue(e.create(request(lines = arrayOf(1L to 2))) is CreateManualOrderUseCase.Result.Created)
        // Different items are not a duplicate.
        assertTrue(e.create(request(lines = arrayOf(2L to 1))) is CreateManualOrderUseCase.Result.Created)
    }

    // ---------- Editing & cancelling ----------

    @Test fun `edits are only allowed before confirmation and require the customer to confirm again`() = runTest {
        val e = Env(openNoApproval.copy(kitchenStatus = KitchenStatus.CLOSED))
        e.create(request())
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, e.order().status)
        val edit = EditOrderUseCase(e.orders, e.menu, e.audit, e.clock)
        val r = edit(1, OrderEdit("Asha P", "46 Satellite Road, Ahmedabad", listOf(line(KHICHDI, 3, fakePrice = 5)), 2_000, "less spicy", false, ""))
        assertEquals(ActionResult.Success, r)
        val o = e.order()
        assertEquals(OrderStatus.AWAITING_CONFIRMATION, o.status)
        assertNull(o.customerConfirmedAt)
        assertEquals(3 * 18_000L + 2_000, o.totalPaise)

        e.confirmCustomer(1)
        e.lifecycle.transition(1, OrderStatus.CONFIRMED, "OWNER")
        assertTrue(edit(1, OrderEdit("x", "46 Satellite Road, Ahmedabad", listOf(line(THALI, 1)), 0, "", false, "")) is ActionResult.Blocked)
    }

    @Test fun `cancelling records the reason and closes an open booking`() = runTest {
        val e = Env(openNoApproval)
        e.create(request())
        listOf(OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.AWAITING_BOOKING).forEach { e.lifecycle.transition(1, it, "OWNER") }
        e.book(1, "CRN1", "", "", null)
        assertEquals(ActionResult.Success, e.lifecycle.transition(1, OrderStatus.CANCELLED, "OWNER", "Customer unreachable"))
        assertEquals("Customer unreachable", e.order().cancelReason)
        assertEquals(DeliveryStatus.CANCELLED, e.order().delivery!!.status)
    }

    // ---------- Delivery & location ----------

    @Test fun `ready orders without drop coordinates go to location validation first`() = runTest {
        val e = Env(openNoApproval)
        e.create(request())
        listOf(OrderStatus.PREPARING, OrderStatus.READY).forEach { e.lifecycle.transition(1, it, "OWNER") }
        e.advance(1)
        assertEquals(OrderStatus.LOCATION_VALIDATION, e.order().status)
        val confirm = ConfirmDropLocationUseCase(e.orders, e.settings, e.lifecycle)
        assertTrue(confirm(1, 23.0, null) is ActionResult.Blocked)
        assertEquals(ActionResult.Success, confirm(1, 23.0300, 72.5300))
        assertEquals(OrderStatus.AWAITING_BOOKING, e.order().status)
        assertEquals(23.03, e.order().dropLatitude!!, 1e-9)
    }

    @Test fun `drop outside the service radius blocks booking`() = runTest {
        val e = Env(openNoApproval.copy(serviceRadiusKm = 5.0))
        e.create(request().copy(dropLatitude = 23.2156, dropLongitude = 72.6369)) // Gandhinagar, ~21 km
        listOf(OrderStatus.PREPARING, OrderStatus.READY).forEach { e.lifecycle.transition(1, it, "OWNER") }
        e.advance(1)
        assertEquals(OrderStatus.LOCATION_VALIDATION, e.order().status)
        assertTrue(ConfirmDropLocationUseCase(e.orders, e.settings, e.lifecycle)(1, null, null) is ActionResult.Blocked)
    }

    @Test fun `failed booking allows a new attempt and each attempt snapshots this order's drop`() = runTest {
        val e = Env(openNoApproval)
        e.create(request(address = "Customer A, 1 Paldi, Ahmedabad").copy(dropLatitude = 23.01, dropLongitude = 72.56))
        e.create(request(phone = "9000000002", address = "Customer B, 9 Bopal, Ahmedabad").copy(dropLatitude = 23.03, dropLongitude = 72.46))
        for (id in listOf(1L, 2L)) listOf(OrderStatus.PREPARING, OrderStatus.READY).forEach { e.lifecycle.transition(id, it, "OWNER") }
        e.advance(1); e.advance(2)
        assertEquals(OrderStatus.AWAITING_BOOKING, e.order(1).status)

        e.book(1, "CRN-A1", "", "", null)
        assertEquals(ActionResult.Success, MarkBookingFailedUseCase(e.lifecycle)(1, "Rider cancelled"))
        assertEquals(OrderStatus.BOOKING_FAILED, e.order(1).status)
        assertEquals(DeliveryStatus.FAILED, e.order(1).deliveries.single().status)
        e.book(1, "CRN-A2", "", "", null)
        e.book(2, "CRN-B1", "", "", null)

        val a = e.order(1); val b = e.order(2)
        assertEquals(listOf(1, 2), a.deliveries.map { it.attempt })
        assertEquals(OrderStatus.BOOKED, a.status)
        assertTrue(a.deliveries.all { it.dropAddress == "Customer A, 1 Paldi, Ahmedabad" && it.dropLatitude == 23.01 })
        assertEquals("Customer B, 9 Bopal, Ahmedabad", b.delivery!!.dropAddress)
        assertTrue((a.deliveries + b.deliveries).all { it.pickupAddress == openNoApproval.businessAddress })
    }

    @Test fun `straight line distance is plausible`() {
        val km = LocationRules.straightLineKm(23.0225, 72.5714, 23.2156, 72.6369) // Ahmedabad → Gandhinagar
        assertTrue(km in 20.0..24.0)
        assertFalse(LocationRules.isValidCoordinate(0.0, 0.0))
        assertFalse(LocationRules.isValidCoordinate(91.0, 10.0))
    }

    // ---------- Menu archival ----------

    @Test fun `menu items used in orders are archived instead of deleted`() = runTest {
        val menu = FakeMenu(THALI, KHICHDI)
        menu.referenced += THALI.id
        assertEquals(MenuRemoval.ARCHIVED, menu.deleteOrArchive(THALI.id))
        assertTrue(menu.items.value.first { it.id == THALI.id }.isArchived)
        assertFalse(menu.items.value.first { it.id == THALI.id }.isOrderable)
        assertEquals(MenuRemoval.DELETED, menu.deleteOrArchive(KHICHDI.id))
        assertEquals(MenuRemoval.NOT_FOUND, menu.deleteOrArchive(42))
    }

    @Test fun `price changes never alter existing orders`() = runTest {
        val e = Env(openNoApproval)
        e.create(request())
        e.menu.upsert(THALI.copy(pricePaise = 30_000))
        assertEquals(25_000L, e.order().items.single().unitPricePaise)
        assertEquals(50_000L, e.order().totalPaise)
        assertTrue(OrderRules.sameItems(e.order().items, listOf(line(THALI, 2))))
    }
}
