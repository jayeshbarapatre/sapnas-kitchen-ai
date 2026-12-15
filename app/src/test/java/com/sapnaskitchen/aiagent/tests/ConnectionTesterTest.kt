package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.usecase.TestIntegrationUseCase
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.maps.MapsConnectionTester
import com.sapnaskitchen.aiagent.integrations.openai.OpenAiConnectionTester
import com.sapnaskitchen.aiagent.integrations.porter.PorterConnectionTester
import com.sapnaskitchen.aiagent.integrations.whatsapp.WhatsAppConnectionTester
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Exercises the real testers over HTTP against a local mock server, verifying that
 * success is reported only for genuine success responses and that secrets go in headers.
 */
class ConnectionTesterTest {
    private lateinit var server: MockWebServer
    private lateinit var endpoints: IntegrationEndpoints
    private val http = HttpExecutor(OkHttpClient())

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        val base = server.url("/").toString().trimEnd('/')
        endpoints = IntegrationEndpoints(openAi = base, googleMaps = base, metaGraph = base)
    }

    @After fun tearDown() = server.shutdown()

    @Test fun `openai success on 200 and key sent as bearer header`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[{"id":"a"},{"id":"b"}]}"""))
        val tester = OpenAiConnectionTester(http, FakeCredentials(CredentialKey.OPENAI_API_KEY to "sk-test-123"), endpoints)
        val r = tester.test()
        assertTrue(r.message, r.success)
        val req = server.takeRequest()
        assertEquals("/v1/models", req.path)
        assertEquals("Bearer sk-test-123", req.getHeader("Authorization"))
    }

    @Test fun `openai invalid key reports failure with provider message`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"Incorrect API key provided"}}"""))
        val r = OpenAiConnectionTester(http, FakeCredentials(CredentialKey.OPENAI_API_KEY to "sk-bad"), endpoints).test()
        assertFalse(r.success)
        assertTrue(r.message.contains("401"))
        assertTrue(r.message.contains("Incorrect API key"))
    }

    @Test fun `no key means failure without any network call`() = runTest {
        val r = OpenAiConnectionTester(http, FakeCredentials(), endpoints).test()
        assertFalse(r.success)
        assertEquals(0, server.requestCount)
    }

    @Test fun `maps REQUEST_DENIED inside HTTP 200 is a failure`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"REQUEST_DENIED","error_message":"The provided API key is invalid."}"""))
        val r = MapsConnectionTester(http, FakeCredentials(CredentialKey.MAPS_API_KEY to "AIzaTest"), endpoints).test()
        assertFalse(r.success)
        assertTrue(r.message.contains("invalid"))
    }

    @Test fun `maps OK status is success`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"OK","results":[]}"""))
        val r = MapsConnectionTester(http, FakeCredentials(CredentialKey.MAPS_API_KEY to "AIzaTest"), endpoints).test()
        assertTrue(r.success)
        assertTrue(server.takeRequest().path!!.startsWith("/maps/api/geocode/json"))
    }

    @Test fun `whatsapp reads phone number details`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"display_phone_number":"+91 88660 21829","verified_name":"Sapna's Kitchen","id":"111"}"""))
        val settings = FakeSettingsRepository(config = IntegrationConfig(whatsAppPhoneNumberId = "111"))
        val r = WhatsAppConnectionTester(http, FakeCredentials(CredentialKey.WHATSAPP_ACCESS_TOKEN to "EAAtoken"), settings, endpoints).test()
        assertTrue(r.message, r.success)
        assertTrue(r.message.contains("88660"))
        val req = server.takeRequest()
        assertTrue(req.path!!.startsWith("/v23.0/111"))
        assertEquals("Bearer EAAtoken", req.getHeader("Authorization"))
    }

    @Test fun `whatsapp 200 without phone number is not treated as connected`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"111"}"""))
        val settings = FakeSettingsRepository(config = IntegrationConfig(whatsAppPhoneNumberId = "111"))
        val r = WhatsAppConnectionTester(http, FakeCredentials(CredentialKey.WHATSAPP_ACCESS_TOKEN to "EAAtoken"), settings, endpoints).test()
        assertFalse(r.success)
    }

    @Test fun `porter requires pickup coordinates before calling`() = runTest {
        val settings = FakeSettingsRepository(
            OwnerSettings(pickupLatitude = null, pickupLongitude = null),
            IntegrationConfig(porterBaseUrl = server.url("/").toString()),
        )
        val r = PorterConnectionTester(http, FakeCredentials(CredentialKey.PORTER_API_KEY to "pk"), settings).test()
        assertFalse(r.success)
        assertEquals(0, server.requestCount)
    }

    @Test fun `porter quote 2xx is success and key sent in header`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"vehicles":[]}"""))
        val settings = FakeSettingsRepository(
            OwnerSettings(pickupLatitude = 23.03, pickupLongitude = 72.58),
            IntegrationConfig(porterBaseUrl = server.url("/").toString()),
        )
        val r = PorterConnectionTester(http, FakeCredentials(CredentialKey.PORTER_API_KEY to "pk"), settings).test()
        assertTrue(r.message, r.success)
        val req = server.takeRequest()
        assertEquals("/v1/get_quote", req.path)
        assertEquals("pk", req.getHeader("x-api-key"))
    }

    @Test fun `network failure is reported, never success`() = runTest {
        val dead = IntegrationEndpoints(openAi = "http://127.0.0.1:1")
        val r = OpenAiConnectionTester(http, FakeCredentials(CredentialKey.OPENAI_API_KEY to "sk-x"), dead).test()
        assertFalse(r.success)
    }

    @Test fun `use case records the real outcome`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        val status = FakeStatusRepository()
        val audit = FakeAudit()
        val tester = OpenAiConnectionTester(http, FakeCredentials(CredentialKey.OPENAI_API_KEY to "sk-x"), endpoints)
        val result = TestIntegrationUseCase(setOf(tester), status, audit)(IntegrationType.OPENAI)
        assertFalse(result.success)
        assertFalse(status.state.value.getValue(IntegrationType.OPENAI).success)
        assertEquals(1, audit.entries.size)
    }
}
