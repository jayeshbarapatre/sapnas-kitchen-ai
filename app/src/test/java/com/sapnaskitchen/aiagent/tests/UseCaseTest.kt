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
        val result = CreateManualOrderUseCase(orders, FakeSettingsRepository(), FakeAudit())(request())
        assertTrue(result is CreateManualOrderUseCase.Result.Created)
        val order = orders.orders.value.single()
        assertEquals(OrderStatus.PENDING_APPROVAL, order.status)
        assertEquals("+919876543210", order.customerPhone)
        assertEquals(54_000L, order.totalPaise)
        assertEquals(180, order.estimatedDeliveryMinutes)
    }

    @Test fun `manual order below threshold is confirmed when kitchen is open`() = runTest {
        val orders = FakeOrders()
        val settings = FakeSettingsRepository(OwnerSettings(kitchenStatus = com.sapnaskitchen.aiagent.domain.model.KitchenStatus.OPEN, approvals = ApprovalPreferences(approveEveryOrder = false, approveOrdersAboveRupees = 1000)))
        CreateManualOrderUseCase(orders, settings, FakeAudit())(request())
        assertEquals(OrderStatus.CONFIRMED, orders.orders.value.single().status)
    }

    @Test fun `invalid order is rejected with reasons`() = runTest {
        val result = CreateManualOrderUseCase(FakeOrders(), FakeSettingsRepository(), FakeAudit())(request(phone = "123").copy(items = emptyList()))
        assertTrue(result is CreateManualOrderUseCase.Result.Invalid)
        assertEquals(2, (result as CreateManualOrderUseCase.Result.Invalid).errors.size)
    }

    @Test fun `order walks the full lifecycle and delivery follows`() = runTest {
        val orders = FakeOrders()
        CreateManualOrderUseCase(orders, FakeSettingsRepository(), FakeAudit())(request())
        val update = UpdateOrderStatusUseCase(orders, FakeAudit(), clock)
        val book = RecordManualPorterBookingUseCase(orders, FakeAudit(), clock)

        assertTrue(book(1, "CRN1", "Ravi", "", null) is ActionResult.Blocked) // not ready yet
        listOf(OrderStatus.CONFIRMED, OrderStatus.PREPARING, OrderStatus.READY).forEach {
            assertEquals(ActionResult.Success, update(1, it))
        }
        assertEquals(ActionResult.Success, book(1, "CRN1", "Ravi", "9876543210", 8_000))
        assertEquals(ActionResult.Success, update(1, OrderStatus.OUT_FOR_DELIVERY))
        assertEquals(ActionResult.Success, update(1, OrderStatus.DELIVERED))
        val o = orders.orders.value.single()
        assertEquals(OrderStatus.DELIVERED, o.status)
        assertEquals(com.sapnaskitchen.aiagent.domain.model.DeliveryStatus.DELIVERED, o.delivery!!.status)
        assertTrue(update(1, OrderStatus.CANCELLED) is ActionResult.Blocked)
    }

    @Test fun `report summarises delivered revenue only`() = runTest {
        val orders = FakeOrders()
        val create = CreateManualOrderUseCase(orders, FakeSettingsRepository(), FakeAudit())
        create(request()); create(request())
        val update = UpdateOrderStatusUseCase(orders, FakeAudit(), clock)
        listOf(OrderStatus.CONFIRMED, OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED).forEach { update(1, it) }
        update(2, OrderStatus.CANCELLED)
        val s = OrderRules.summarize(ReportRange.TODAY, orders.orders.value)
        assertEquals(2, s.totalOrders)
        assertEquals(1, s.deliveredOrders)
        assertEquals(1, s.cancelledOrders)
        assertEquals(54_000L, s.revenuePaise)
        assertEquals("Thali", s.topItems.first().name)
    }

    @Test fun `owner control end to end - open, AI blocked, removing key pauses AI`() = runTest {
        val settings = FakeSettingsRepository(OwnerSettings(setupCompleted = true, businessAddress = "12 MG Road, Ahmedabad", kitchenStatus = KitchenStatus.CLOSED))
        val creds = FakeCredentials()
        val status = FakeStatusRepository()
        val audit = FakeAudit()
        val health = ObserveIntegrationHealthUseCase(creds, settings, status)
        val control = OwnerControlUseCase(settings, health, audit)

        assertEquals(ActionResult.Success, control.setKitchenStatus(KitchenStatus.OPEN))
        assertEquals(KitchenStatus.OPEN, settings.state.value.kitchenStatus)
        assertTrue(control.setAiStatus(AiStatus.ACTIVE) is ActionResult.Blocked)
        assertEquals(AiStatus.PAUSED, settings.state.value.aiStatus)

        // Simulate both integrations having passed real tests.
        settings.configState.value = settings.configState.value.copy(whatsAppPhoneNumberId = "111")
        creds.save(CredentialKey.OPENAI_API_KEY, "sk-x"); creds.save(CredentialKey.WHATSAPP_ACCESS_TOKEN, "t")
        status.record(IntegrationType.OPENAI, ConnectionTestResult(true, "ok"))
        status.record(IntegrationType.WHATSAPP, ConnectionTestResult(true, "ok"))
        assertEquals(ActionResult.Success, control.setAiStatus(AiStatus.ACTIVE))

        // Removing the key pauses AI and clears the verified status.
        ManageCredentialsUseCase(creds, status, settings, audit).remove(IntegrationType.OPENAI)
        assertEquals(AiStatus.PAUSED, settings.state.value.aiStatus)
        assertFalse(status.state.value.containsKey(IntegrationType.OPENAI))
        assertFalse(health().first().first { it.type == IntegrationType.OPENAI }.isConnected)
    }

    @Test fun `saving a new key invalidates the previous verified status`() = runTest {
        val status = FakeStatusRepository()
        status.record(IntegrationType.MAPS, ConnectionTestResult(true, "ok"))
        ManageCredentialsUseCase(FakeCredentials(), status, FakeSettingsRepository(), FakeAudit()).save(IntegrationType.MAPS, "AIzaNewKey")
        assertFalse(status.state.value.containsKey(IntegrationType.MAPS))
    }
}
