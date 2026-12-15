package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.ApprovalPreferences
import com.sapnaskitchen.aiagent.domain.model.ConnectionState
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.StoredTestResult
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlRules
import com.sapnaskitchen.aiagent.domain.usecase.OrderRules
import com.sapnaskitchen.aiagent.domain.usecase.buildIntegrationHealth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainRulesTest {

    private val allKeys = CredentialKey.entries.toSet()
    private val fullConfig = IntegrationConfig(
        whatsAppPhoneNumberId = "123456789",
        backendBaseUrl = "https://sapnas-kitchen.example.com",
    )
    private val setUp = OwnerSettings(setupCompleted = true, businessAddress = "12 MG Road, Ahmedabad", kitchenStatus = KitchenStatus.CLOSED,
        pickupLatitude = 23.0, pickupLongitude = 72.5)

    // ---------------- First-install safety

    @Test fun `first install defaults are safe`() {
        val s = OwnerSettings()
        assertEquals(KitchenStatus.NEEDS_OWNER_SETUP, s.kitchenStatus)
        assertEquals(AiStatus.PAUSED, s.aiStatus)
        assertFalse(s.porterAutomationEnabled)
        assertFalse(s.setupCompleted)
        // The owner supplied this address (2026-12-15); it is not invented.
        assertEquals(OwnerSettings.OFFICIAL_ADDRESS, s.businessAddress)
        assertTrue(s.businessAddress.contains("Maninagar East") && s.businessAddress.contains("380008"))
        assertEquals("+918866021829", s.effectivePorterContact)
        assertEquals("https://www.google.com/maps?cid=3110263210559690984", s.googleMapsUrl)
        assertEquals(OwnerSettings.OFFICIAL_PICKUP_LATITUDE, s.pickupLatitude!!, 0.000001)
        assertEquals(OwnerSettings.OFFICIAL_PICKUP_LONGITUDE, s.pickupLongitude!!, 0.000001)
        assertEquals("+918866021829", s.businessWhatsAppNumber)
        assertEquals(180, s.defaultDeliveryEstimateMinutes)
    }

    @Test fun `every integration starts NOT_CONFIGURED`() {
        val health = buildIntegrationHealth(emptySet(), IntegrationConfig(), OwnerSettings(), emptyMap())
        assertEquals(6, health.size) // Gemini, OpenAI, Maps, WhatsApp, Porter, Backend
        assertTrue(health.all { it.state == ConnectionState.NOT_CONFIGURED })
    }

    // ---------------- Honest connection status

    @Test fun `configured but untested is never CONNECTED`() {
        val health = buildIntegrationHealth(allKeys, fullConfig, setUp, emptyMap())
        assertTrue(health.all { it.state == ConnectionState.NOT_TESTED })
    }

    @Test fun `only a stored successful test yields CONNECTED`() {
        val results = mapOf(
            IntegrationType.OPENAI to StoredTestResult(true, "ok", 1),
            IntegrationType.MAPS to StoredTestResult(false, "denied", 1),
        )
        val health = buildIntegrationHealth(allKeys, fullConfig, setUp, results).associateBy { it.type }
        assertEquals(ConnectionState.CONNECTED, health.getValue(IntegrationType.OPENAI).state)
        assertEquals(ConnectionState.FAILED, health.getValue(IntegrationType.MAPS).state)
        assertEquals(ConnectionState.NOT_TESTED, health.getValue(IntegrationType.WHATSAPP).state)
    }

    @Test fun `stale success is ignored once a credential is missing`() {
        val results = mapOf(IntegrationType.OPENAI to StoredTestResult(true, "ok", 1))
        val health = buildIntegrationHealth(emptySet(), fullConfig, setUp, results).first { it.type == IntegrationType.OPENAI }
        assertEquals(ConnectionState.NOT_CONFIGURED, health.state)
    }

    @Test fun `whatsapp needs phone number id and porter needs pickup coordinates`() {
        val noCoords = setUp.copy(pickupLatitude = null, pickupLongitude = null)
        val health = buildIntegrationHealth(allKeys, IntegrationConfig(), noCoords, emptyMap()).associateBy { it.type }
        assertEquals(ConnectionState.NOT_CONFIGURED, health.getValue(IntegrationType.WHATSAPP).state)
        assertEquals(ConnectionState.NOT_CONFIGURED, health.getValue(IntegrationType.PORTER).state)
    }

    // ---------------- Owner control guards

    @Test fun `kitchen cannot be opened before setup`() {
        assertTrue(OwnerControlRules.canSetKitchen(KitchenStatus.OPEN, OwnerSettings()) is ActionResult.Blocked)
        assertTrue(OwnerControlRules.canSetKitchen(KitchenStatus.OPEN, setUp) is ActionResult.Success)
    }

    @Test fun `completing setup closes the kitchen and keeps automation off`() {
        val result = OwnerControlRules.completeSetup(setUp.copy(setupCompleted = false), OwnerSettings())
        assertTrue(result.setupCompleted)
        assertEquals(KitchenStatus.CLOSED, result.kitchenStatus)
        assertEquals(AiStatus.PAUSED, result.aiStatus)
        assertFalse(result.porterAutomationEnabled)
    }

    @Test fun `ai cannot be resumed without verified OpenAI and WhatsApp`() {
        val untested = buildIntegrationHealth(allKeys, fullConfig, setUp, emptyMap())
        val blocked = OwnerControlRules.canSetAi(AiStatus.ACTIVE, setUp, untested)
        assertTrue(blocked is ActionResult.Blocked)
        assertEquals(2, (blocked as ActionResult.Blocked).reasons.size)

        val verified = buildIntegrationHealth(allKeys, fullConfig, setUp, mapOf(
            IntegrationType.OPENAI to StoredTestResult(true, "", 1),
            IntegrationType.WHATSAPP to StoredTestResult(true, "", 1),
        ))
        // The selected provider must be the verified one: OpenAI verified does not unlock Gemini (default).
        assertTrue(OwnerControlRules.canSetAi(AiStatus.ACTIVE, setUp, verified, com.sapnaskitchen.aiagent.domain.model.AiProvider.OPENAI) is ActionResult.Success)
        assertTrue(OwnerControlRules.canSetAi(AiStatus.ACTIVE, setUp, verified) is ActionResult.Blocked)
    }

    @Test fun `ai resumes with verified Gemini and WhatsApp, and Grok can never be selected`() {
        val verified = buildIntegrationHealth(allKeys, fullConfig, setUp, mapOf(
            IntegrationType.GEMINI to StoredTestResult(true, "", 1),
            IntegrationType.WHATSAPP to StoredTestResult(true, "", 1),
        ))
        assertTrue(OwnerControlRules.canSetAi(AiStatus.ACTIVE, setUp, verified) is ActionResult.Success)
        assertTrue(OwnerControlRules.canSetAi(AiStatus.ACTIVE, setUp, verified, com.sapnaskitchen.aiagent.domain.model.AiProvider.GROK) is ActionResult.Blocked)
    }

    @Test fun `pausing ai is always allowed`() {
        assertTrue(OwnerControlRules.canSetAi(AiStatus.PAUSED, OwnerSettings(), emptyList()) is ActionResult.Success)
    }

    @Test fun `porter automation requires verified porter`() {
        val untested = buildIntegrationHealth(allKeys, fullConfig, setUp, emptyMap())
        assertTrue(OwnerControlRules.canSetPorterAutomation(true, setUp, untested) is ActionResult.Blocked)
        assertTrue(OwnerControlRules.canSetPorterAutomation(false, OwnerSettings(), emptyList()) is ActionResult.Success)
    }

    @Test fun `setup validation requires the owner's address`() {
        assertTrue(OwnerControlRules.validateSetup(OwnerSettings(businessAddress = "")) is ActionResult.Blocked)
        assertTrue(OwnerControlRules.validateSetup(setUp) is ActionResult.Success)
    }

    // ---------------- Orders

    @Test fun `approval rules decide the initial order status`() {
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, OrderRules.initialStatus(10_000, ApprovalPreferences()))
        val threshold = ApprovalPreferences(approveEveryOrder = false, approveOrdersAboveRupees = 500)
        assertEquals(OrderStatus.CONFIRMED, OrderRules.initialStatus(49_900, threshold))
        assertEquals(OrderStatus.PENDING_OWNER_CONFIRMATION, OrderRules.initialStatus(50_000, threshold))
        assertEquals(OrderStatus.CONFIRMED, OrderRules.initialStatus(999_999, ApprovalPreferences(approveEveryOrder = false)))
    }

    @Test fun `order status transitions are strictly forward or cancel`() {
        assertTrue(OrderStatus.PENDING_OWNER_CONFIRMATION.canTransitionTo(OrderStatus.CONFIRMED))
        assertFalse(OrderStatus.PENDING_OWNER_CONFIRMATION.canTransitionTo(OrderStatus.READY))
        assertTrue(OrderStatus.PREPARING.canTransitionTo(OrderStatus.CANCELLED))
        assertFalse(OrderStatus.DELIVERED.canTransitionTo(OrderStatus.CANCELLED))
        assertFalse(OrderStatus.CANCELLED.canTransitionTo(OrderStatus.CONFIRMED))
    }
}
