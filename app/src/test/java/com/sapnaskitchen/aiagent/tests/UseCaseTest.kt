package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.ApprovalPreferences
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.OrderItem
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.ReportRange
import com.sapnaskitchen.aiagent.domain.usecase.CreateManualOrderUseCase
import com.sapnaskitchen.aiagent.domain.usecase.ManageCredentialsUseCase
import com.sapnaskitchen.aiagent.domain.usecase.ObserveIntegrationHealthUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OrderRules
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlUseCase
import com.sapnaskitchen.aiagent.domain.usecase.RecordManualPorterBookingUseCase
import com.sapnaskitchen.aiagent.domain.usecase.UpdateOrderStatusUseCase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UseCaseTest {
    private val clock = com.sapnaskitchen.aiagent.core.time.Clock { 1_000L }

    private fun request(phone: String = "98765 43210") = NewOrderRequest(
        customerName = "Asha", customerPhone = phone, deliveryAddress = "45 Satellite Road, Ahmedabad",
        items = listOf(OrderItem(menuItemId = 1, name = "Thali", unitPricePaise = 25_000, quantity = 2)),
        deliveryFeePaise = 4_000, notes = "",
    )

    @Test fun `manual order is normalised and waits for approval by default`() = runTest {
        val orders = FakeOrders()
        val result = createOrderUseCase(orders, FakeSettingsRepository(), FakeAudit())(request())
        assertTrue(result is CreateManualOrderUseCase.Result.Created)
        val order = orders.orders.value.single()
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, order.status)
        assertEquals("+919876543210", order.customerPhone)
        assertEquals(54_000L, order.totalPaise)
        assertEquals(180, order.estimatedDeliveryMinutes)
    }

    @Test fun `manual order below threshold is confirmed when kitchen is open`() = runTest {
        val orders = FakeOrders()
        val settings = FakeSettingsRepository(OwnerSettings(kitchenStatus = com.sapnaskitchen.aiagent.domain.model.KitchenStatus.OPEN, approvals = ApprovalPreferences(approveEveryOrder = false, approveOrdersAboveRupees = 1000)))
        createOrderUseCase(orders, settings, FakeAudit())(request())
        assertEquals(OrderStatus.CONFIRMED, orders.orders.value.single().status)
    }

    @Test fun `invalid order is rejected with reasons`() = runTest {
        val result = createOrderUseCase(FakeOrders(), FakeSettingsRepository(), FakeAudit())(request(phone = "123").copy(items = emptyList()))
        assertTrue(result is CreateManualOrderUseCase.Result.Invalid)
        assertEquals(2, (result as CreateManualOrderUseCase.Result.Invalid).errors.size)
    }

    @Test fun `order walks the full lifecycle and delivery follows`() = runTest {
        val clock = TestClock()
        val orders = FakeOrders(clock)
        val settings = FakeSettingsRepository(OwnerSettings(businessAddress = "12 MG Road, Ahmedabad"))
        val audit = FakeAudit()
        createOrderUseCase(orders, settings, audit, clock = clock)(request())
        val lifecycle = com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle(orders, audit, clock)
        val update = UpdateOrderStatusUseCase(lifecycle)
        val book = RecordManualPorterBookingUseCase(orders, audit, clock, settings, lifecycle)

        assertTrue(book(1, "CRN1", "Ravi", "", null) is ActionResult.Blocked) // not ready yet
        listOf(OrderStatus.CONFIRMED, OrderStatus.PREPARING, OrderStatus.READY).forEach {
            assertEquals(ActionResult.Success, update(1, it))
        }
        assertEquals(ActionResult.Success, book(1, "CRN1", "Ravi", "9876543210", 8_000))
        assertEquals(OrderStatus.BOOKED, orders.orders.value.single().status)
        assertEquals("12 MG Road, Ahmedabad", orders.orders.value.single().delivery!!.pickupAddress)
        assertEquals(ActionResult.Success, update(1, OrderStatus.PICKED_UP))
        assertEquals(ActionResult.Success, update(1, OrderStatus.DELIVERED))
        val o = orders.orders.value.single()
        assertEquals(OrderStatus.DELIVERED, o.status)
        assertEquals(com.sapnaskitchen.aiagent.domain.model.DeliveryStatus.DELIVERED, o.delivery!!.status)
        assertTrue(o.deliveredAt != null)
        assertTrue(update(1, OrderStatus.CANCELLED) is ActionResult.Blocked)
    }

    @Test fun `report summarises delivered revenue only`() = runTest {
        val clock = TestClock()
        val orders = FakeOrders(clock)
        val settings = FakeSettingsRepository()
        val create = createOrderUseCase(orders, settings, clock = clock)
        create(request()); create(request().copy(allowPossibleDuplicate = true))
        val lifecycle = com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle(orders, FakeAudit(), clock)
        val update = UpdateOrderStatusUseCase(lifecycle)
        listOf(OrderStatus.CONFIRMED, OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.AWAITING_BOOKING).forEach { assertEquals(ActionResult.Success, update(1, it)) }
        RecordManualPorterBookingUseCase(orders, FakeAudit(), clock, settings, lifecycle)(1, "CRN", "", "", null)
        listOf(OrderStatus.PICKED_UP, OrderStatus.DELIVERED).forEach { assertEquals(ActionResult.Success, update(1, it)) }
        update(2, OrderStatus.CANCELLED, "Customer changed mind")
        val s = OrderRules.summarize(ReportRange.TODAY, orders.orders.value)
        assertEquals(2, s.totalOrders)
        assertEquals(1, s.deliveredOrders)
        assertEquals(1, s.cancelledOrders)
        assertEquals(54_000L, s.revenuePaise)
        assertEquals("Gujarati Thali", s.topItems.first().name)
    }

    @Test fun `owner control end to end - open, AI blocked, removing key pauses AI`() = runTest {
        val settings = FakeSettingsRepository(OwnerSettings(setupCompleted = true, businessAddress = "12 MG Road, Ahmedabad", kitchenStatus = KitchenStatus.CLOSED))
        val creds = FakeCredentials()
        val status = FakeStatusRepository()
        val audit = FakeAudit()
        val health = ObserveIntegrationHealthUseCase(creds, settings, status)
        val control = OwnerControlUseCase(settings, health, audit, FakeEvents())

        assertEquals(ActionResult.Success, control.setKitchenStatus(KitchenStatus.OPEN))
        assertEquals(KitchenStatus.OPEN, settings.state.value.kitchenStatus)
        assertTrue(control.setAiStatus(AiStatus.ACTIVE) is ActionResult.Blocked)
        assertEquals(AiStatus.PAUSED, settings.state.value.aiStatus)

        // Simulate both integrations having passed real tests.
        settings.configState.value = settings.configState.value.copy(whatsAppPhoneNumberId = "111")
        creds.save(CredentialKey.GEMINI_API_KEY, "AIzaX"); creds.save(CredentialKey.WHATSAPP_ACCESS_TOKEN, "t")
        status.record(IntegrationType.GEMINI, ConnectionTestResult(true, "ok"))
        status.record(IntegrationType.WHATSAPP, ConnectionTestResult(true, "ok"))
        assertEquals(ActionResult.Success, control.setAiStatus(AiStatus.ACTIVE))

        // Removing the key pauses AI and clears the verified status.
        ManageCredentialsUseCase(creds, status, settings, audit).remove(IntegrationType.GEMINI)
        assertEquals(AiStatus.PAUSED, settings.state.value.aiStatus)
        assertFalse(status.state.value.containsKey(IntegrationType.GEMINI))
        assertFalse(health().first().first { it.type == IntegrationType.GEMINI }.isConnected)
    }

    @Test fun `saving a new key invalidates the previous verified status`() = runTest {
        val status = FakeStatusRepository()
        status.record(IntegrationType.MAPS, ConnectionTestResult(true, "ok"))
        ManageCredentialsUseCase(FakeCredentials(), status, FakeSettingsRepository(), FakeAudit()).save(IntegrationType.MAPS, "AIzaNewKey")
        assertFalse(status.state.value.containsKey(IntegrationType.MAPS))
    }
}
