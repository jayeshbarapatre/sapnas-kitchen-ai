package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.ApprovalPreferences
import com.sapnaskitchen.aiagent.domain.model.ConnectionState
import com.sapnaskitchen.aiagent.domain.model.ConnectionTestResult
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.OrderItem
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.StoredTestResult
import com.sapnaskitchen.aiagent.domain.usecase.AiDisplayState
import com.sapnaskitchen.aiagent.domain.usecase.CreateManualOrderUseCase
import com.sapnaskitchen.aiagent.domain.usecase.ObserveIntegrationHealthUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OrderRules
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlRules
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlUseCase
import com.sapnaskitchen.aiagent.domain.usecase.SetManualReviewUseCase
import com.sapnaskitchen.aiagent.domain.usecase.buildIntegrationHealth
import com.sapnaskitchen.aiagent.features.dashboard.HealthDisplay
import com.sapnaskitchen.aiagent.features.dashboard.display
import com.sapnaskitchen.aiagent.integrations.common.networkFailure
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

/** Phase 2 business control rules. */
class Phase2RulesTest {

    private val setUp = OwnerSettings(setupCompleted = true, businessAddress = "12 MG Road, Ahmedabad", kitchenStatus = KitchenStatus.CLOSED)
    private val noApprovals = ApprovalPreferences(approveEveryOrder = false)
    private fun request() = NewOrderRequest(
        "Asha", "9876543210", "45 Satellite Road, Ahmedabad",
        listOf(OrderItem(menuItemId = 1, name = "Thali", unitPricePaise = 25_000, quantity = 1)), 0, "",
    )

    // ---------------- Kitchen CLOSED never rejects

    @Test fun `closed kitchen keeps request pending even with auto-confirm`() {
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, OrderRules.initialStatus(10_000, noApprovals, KitchenStatus.CLOSED))
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, OrderRules.initialStatus(10_000, noApprovals, KitchenStatus.NEEDS_OWNER_SETUP))
        assertEquals(OrderStatus.CONFIRMED, OrderRules.initialStatus(10_000, noApprovals, KitchenStatus.OPEN))
    }

    @Test fun `order request while closed is accepted and flagged for manual review`() = runTest {
        val orders = FakeOrders()
        val settings = FakeSettingsRepository(setUp.copy(approvals = noApprovals))
        val r = createOrderUseCase(orders, settings, FakeAudit())(request())
        assertTrue(r is CreateManualOrderUseCase.Result.Created)
        val o = orders.orders.value.single()
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, o.status)
        assertTrue(o.needsManualReview)
        assertTrue(o.receivedWhileClosed)
    }

    @Test fun `reopening the kitchen does not confirm pending orders`() = runTest {
        val orders = FakeOrders()
        val settings = FakeSettingsRepository(setUp)
        createOrderUseCase(orders, settings, FakeAudit())(request())
        val control = OwnerControlUseCase(settings, ObserveIntegrationHealthUseCase(FakeCredentials(), settings, FakeStatusRepository()), FakeAudit(), FakeEvents())
        assertEquals(ActionResult.Success, control.setKitchenStatus(KitchenStatus.OPEN))
        assertEquals(KitchenStatus.OPEN, settings.state.value.kitchenStatus)
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, orders.orders.value.single().status)
        assertEquals(ActionResult.Success, control.setKitchenStatus(KitchenStatus.CLOSED))
        assertEquals(KitchenStatus.CLOSED, settings.state.value.kitchenStatus)
    }

    @Test fun `manual review flag can be set and cleared`() = runTest {
        val orders = FakeOrders()
        createOrderUseCase(orders, FakeSettingsRepository(setUp.copy(kitchenStatus = KitchenStatus.OPEN)), FakeAudit())(request())
        val uc = SetManualReviewUseCase(orders, FakeAudit())
        uc(1, true); assertTrue(orders.orders.value.single().needsManualReview)
        assertEquals(1, orders.observeDashboardStats(0).first().manualReview)
        uc(1, false); assertFalse(orders.orders.value.single().needsManualReview)
    }

    // ---------------- AI

    @Test fun `global pause overrides per-conversation switch`() {
        val paused = setUp.copy(aiStatus = AiStatus.PAUSED)
        val active = setUp.copy(aiStatus = AiStatus.ACTIVE)
        assertFalse(OwnerControlRules.isAiAllowedFor(conversationAiEnabled = true, settings = paused))
        assertFalse(OwnerControlRules.isAiAllowedFor(conversationAiEnabled = false, settings = active))
        assertTrue(OwnerControlRules.isAiAllowedFor(conversationAiEnabled = true, settings = active))
    }

    @Test fun `ai display state - not configured, paused, active`() {
        val none = buildIntegrationHealth(emptySet(), IntegrationConfig(), setUp, emptyMap())
        assertEquals(AiDisplayState.NOT_CONFIGURED, OwnerControlRules.aiDisplayState(OwnerSettings(), none))
        val configured = buildIntegrationHealth(CredentialKey.entries.toSet(), IntegrationConfig(whatsAppPhoneNumberId = "1"), setUp, emptyMap())
        assertEquals(AiDisplayState.PAUSED, OwnerControlRules.aiDisplayState(setUp, configured))
        assertEquals(AiDisplayState.ACTIVE, OwnerControlRules.aiDisplayState(setUp.copy(aiStatus = AiStatus.ACTIVE), configured))
    }

    @Test fun `first install - AI paused, porter automation off`() {
        val s = OwnerSettings()
        assertEquals(AiStatus.PAUSED, s.aiStatus)
        assertFalse(s.porterAutomationEnabled)
        assertEquals(KitchenStatus.NEEDS_OWNER_SETUP, s.kitchenStatus)
    }

    // ---------------- Integration display states

    @Test fun `network failure shows Disconnected, provider rejection shows Error`() {
        val fail = networkFailure(UnknownHostException("x"))
        assertTrue(fail.networkError)
        val keys = setOf(CredentialKey.OPENAI_API_KEY, CredentialKey.MAPS_API_KEY)
        val h = buildIntegrationHealth(keys, IntegrationConfig(), setUp, mapOf(
            IntegrationType.OPENAI to StoredTestResult(false, fail.message, 1, networkError = true),
            IntegrationType.MAPS to StoredTestResult(false, "denied", 1, networkError = false),
        )).associateBy { it.type }
        assertEquals(HealthDisplay.DISCONNECTED, h.getValue(IntegrationType.OPENAI).display())
        assertEquals(HealthDisplay.ERROR, h.getValue(IntegrationType.MAPS).display())
        assertEquals(HealthDisplay.NOT_CONFIGURED, h.getValue(IntegrationType.WHATSAPP).display())
    }

    @Test fun `configured but untested shows Configured, never Connected`() {
        val h = buildIntegrationHealth(setOf(CredentialKey.OPENAI_API_KEY), IntegrationConfig(), setUp, emptyMap())
            .first { it.type == IntegrationType.OPENAI }
        assertEquals(ConnectionState.NOT_TESTED, h.state)
        assertEquals(HealthDisplay.CONFIGURED, h.display())
    }

    @Test fun `porter automation stays off until verified`() = runTest {
        val settings = FakeSettingsRepository(setUp.copy(pickupLatitude = 23.0, pickupLongitude = 72.5))
        val creds = FakeCredentials(CredentialKey.PORTER_API_KEY to "pk")
        val status = FakeStatusRepository()
        val control = OwnerControlUseCase(settings, ObserveIntegrationHealthUseCase(creds, settings, status), FakeAudit(), FakeEvents())
        assertTrue(control.setPorterAutomation(true) is ActionResult.Blocked)
        assertFalse(settings.state.value.porterAutomationEnabled)
        status.record(IntegrationType.PORTER, ConnectionTestResult(false, "401"))
        assertTrue(control.setPorterAutomation(true) is ActionResult.Blocked)
        status.record(IntegrationType.PORTER, ConnectionTestResult(true, "quote ok"))
        assertEquals(ActionResult.Success, control.setPorterAutomation(true))
        assertTrue(settings.state.value.porterAutomationEnabled)
    }
}
