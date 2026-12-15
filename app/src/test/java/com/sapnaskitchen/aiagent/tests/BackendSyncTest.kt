package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus
import com.sapnaskitchen.aiagent.integrations.backend.BackendConnectionTester
import com.sapnaskitchen.aiagent.integrations.backend.BackendSyncEngine
import com.sapnaskitchen.aiagent.integrations.backend.parseSetupLink
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendSyncTest {

    @Test fun `BackendConnectionTester fails honestly when unconfigured or 401`() = runTest {
        val server = MockWebServer().apply { start() }
        val settings = FakeSettingsRepository(config = IntegrationConfig(backendBaseUrl = server.url("/").toString().trimEnd('/')))
        val creds = FakeCredentials()
        val tester = BackendConnectionTester(HttpExecutor(OkHttpClient()), creds, settings)

        // Missing token
        val noToken = tester.test()
        assertFalse(noToken.success)
        assertTrue(noToken.message.contains("missing", ignoreCase = true))

        // Invalid token -> 401
        creds.save(CredentialKey.BACKEND_API_TOKEN, "bad-token")
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"Unauthorized"}"""))
        val badAuth = tester.test()
        assertFalse(badAuth.success)
        assertTrue(badAuth.message.contains("401"))
        server.shutdown()
    }

    @Test fun `BackendSyncEngine connects and auto-syncs menu, paid orders, takeovers and notifications`() = runTest {
        val server = MockWebServer().apply { start() }
        val url = server.url("/").toString().trimEnd('/')
        val clock = TestClock()
        val settings = FakeSettingsRepository(config = IntegrationConfig(backendBaseUrl = url))
        val creds = FakeCredentials(CredentialKey.BACKEND_API_TOKEN to "owner-secret-123")
        val statusRepo = FakeStatusRepository()
        val menu = FakeMenu()
        val orders = FakeOrders(clock)
        val convs = FakeConversations(clock)
        val payments = FakePaymentRepository(orders, clock)
        val notifs = FakeNotificationRepository(clock)
        val takeovers = FakeTakeoverRepository()
        val audit = FakeAudit()

        val engine = BackendSyncEngine(
            HttpExecutor(OkHttpClient()), creds, settings, statusRepo, menu, orders, convs, payments, notifs, takeovers, audit, clock,
        )

        val syncJson = """
            {
              "syncedAt": 1765780000000,
              "menu": [{"id":1,"name":"Chicken Dry","category":"Chicken","pricePaise":20000,"isVeg":0,"isAvailable":1,"prepTimeMinutes":20}],
              "conversations": [{"id":10,"customerPhone":"+919876543210","customerName":"Asha","workflowState":"NEEDS_HUMAN","manualTakeover":1,"takeoverReason":"Customer requested human","lastCompletedStep":"Greeting"}],
              "orders": [{
                "id":5,"orderNumber":"SK-261215-099","conversationId":10,"customerPhone":"+919876543210","customerName":"Asha",
                "deliveryAddress":"45 Satellite Road","itemsJson":"[{\"name\":\"Chicken Dry\",\"pricePaise\":20000,\"quantity\":2}]",
                "deliveryFeePaise":0,"notes":"Cloud order ${"X".repeat(9000)}","status":"BOOKED","paymentStatus":"PAID_VERIFIED",
                "paidAmountPaise":40000,"paymentReference":"TX_99","paymentVerifiedAt":1765780000000,"requestKey":"wa-10-turn-4"
              }],
              "takeovers": [{
                "id":1,"incidentKey":"human:10","conversationId":10,"customerPhone":"+919876543210","customerName":"Asha",
                "orderNumber":"SK-261215-099","state":"NEEDS_HUMAN","reason":"CUSTOMER_REQUESTED_HUMAN","reasonDetail":"Ask manager",
                "lastCustomerMessage":"Talk to owner","lastCompletedStep":"Greeting","requiredAction":"Reply manually"
              }],
              "notifications": [{
                "eventKey":"payok:5:TX_99","category":"PAYMENT","eventType":"PAYMENT_RECEIVED_VERIFIED","priority":"HIGH",
                "title":"Payment Received","body":"TX_99 verified","orderNumber":"SK-261215-099","customerPhone":"+919876543210","amountPaise":40000
              }]
            }
        """.trimIndent()
        val setupJson = """
            {"dryRun":true,"ownerAuthConfigured":true,"whatsAppCloudConfigured":false,"webhookVerificationReady":true,"aiConfigured":false,"aiProvider":"GEMINI","porterConfigured":false,"paymentWebhookConfigured":true,"upiQrConfigured":false,"fcmConfigured":false,"missingCredentials":["WHATSAPP_ACCESS_TOKEN"],"requiredMetaApprovals":["Meta Business Verification"]}
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(syncJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(setupJson))

        assertTrue(engine.syncIfConfigured())
        assertEquals(1, menu.items.value.size)
        assertEquals(1, orders.orders.value.size)
        val syncedOrder = orders.orders.value.single()
        assertEquals(OrderPaymentStatus.PAID_VERIFIED, syncedOrder.paymentStatus)
        assertEquals(40000L, syncedOrder.paidAmountPaise)
        assertEquals(1, takeovers.items.value.size)
        assertEquals(1, notifs.items.value.size)
        assertTrue(engine.state.value.connected)
        assertEquals(listOf("WHATSAPP_ACCESS_TOKEN"), engine.state.value.setupStatus?.missingCredentials)
        server.shutdown()
    }

    @Test fun `parseSetupLink validates HTTPS or local emulator URL and extracts token`() = runTest {
        val valid = parseSetupLink("sapnaskitchen://connect?url=https%3A%2F%2Fsapnas-kitchen.onrender.com%2F&token=abc-123-secret")
        assertEquals("https://sapnas-kitchen.onrender.com" to "abc-123-secret", valid)
        val insecure = parseSetupLink("sapnaskitchen://connect?url=http://public-server.com&token=abc")
        assertEquals(null, insecure)
    }
}
