package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.porter.PorterBookResult
import com.sapnaskitchen.aiagent.integrations.porter.PorterBookingClient
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Runs PorterBookingClient against a local mock server: no request ever reaches Porter. */
class PorterBookingClientTest {
    private val server = MockWebServer()
    private lateinit var client: PorterBookingClient
    private val owner = OwnerSettings(
        businessName = "Sapna's Kitchen",
        businessAddress = "A-32, Shivshakti Society, Opp. Ishwarkrupa Flat, Near Dhiraj Housing, Haripura, Maninagar East, Ahmedabad, Gujarat 380008",
        businessWhatsAppNumber = "+918866021829",
        pickupLatitude = 22.99,
        pickupLongitude = 72.60,
    )
    private val order = Order(
        id = 7, orderNumber = "SK-0007", customerName = "Test", customerPhone = "+919876543210",
        deliveryAddress = "Test address", status = OrderStatus.READY, items = emptyList(),
        subtotalPaise = 0, deliveryFeePaise = 0, totalPaise = 0, createdAt = 0, updatedAt = 0,
        source = com.sapnaskitchen.aiagent.domain.model.OrderSource.MANUAL, notes = "", estimatedDeliveryMinutes = 180,
        dropLatitude = 23.0, dropLongitude = 72.55,
    )

    @Before fun setUp() {
        server.start()
        val settings = FakeSettingsRepository(owner)
        kotlinx.coroutines.runBlocking { settings.updateIntegrationConfig { it.copy(porterBaseUrl = server.url("/").toString()) } }
        client = PorterBookingClient(HttpExecutor(OkHttpClient()), FakeCredentials(CredentialKey.PORTER_API_KEY to "test-key"), settings)
    }

    @After fun tearDown() = server.shutdown()

    @Test fun `success without a Porter booking id is a failure, never an invented reference`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"estimated_fare_details":{"minor_amount":9000}}"""))
        val r = client.createOrder(order, owner, attempt = 1)
        assertTrue(r.toString(), r is PorterBookResult.Failed)
    }

    @Test fun `real booking id and tracking url are kept exactly as Porter returned them`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"order_id":"CRN123","tracking_url":"https://porter.example/track/CRN123"}"""))
        val r = client.createOrder(order, owner, attempt = 1) as PorterBookResult.Booked
        assertEquals("CRN123", r.reference)
        assertEquals("https://porter.example/track/CRN123", r.trackingUrl)
        val req = server.takeRequest()
        assertEquals("/v1/orders/create", req.path)
        assertEquals("test-key", req.getHeader("x-api-key"))
        assertTrue(req.body.readUtf8().contains("Maninagar East"))
    }

    @Test fun `http error is reported as failure`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"unauthorised"}"""))
        assertTrue(client.createOrder(order, owner, attempt = 1) is PorterBookResult.Failed)
    }
}
