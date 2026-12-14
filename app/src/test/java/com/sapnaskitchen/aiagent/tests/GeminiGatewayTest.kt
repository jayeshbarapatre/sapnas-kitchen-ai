package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.ai.AgentSession
import com.sapnaskitchen.aiagent.ai.AiErrorKind
import com.sapnaskitchen.aiagent.ai.AiGateway
import com.sapnaskitchen.aiagent.ai.AiIntent
import com.sapnaskitchen.aiagent.ai.AiUsage
import com.sapnaskitchen.aiagent.ai.AiUsageStore
import com.sapnaskitchen.aiagent.ai.GeminiLanguageModel
import com.sapnaskitchen.aiagent.ai.Lang
import com.sapnaskitchen.aiagent.ai.ModelResult
import com.sapnaskitchen.aiagent.ai.OpenAiLanguageModel
import com.sapnaskitchen.aiagent.domain.model.AiProvider
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.gemini.GeminiConnectionTester
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FakeUsageStore : AiUsageStore {
    private val s = MutableStateFlow(AiUsage())
    override val usage: StateFlow<AiUsage> = s
    override suspend fun update(transform: (AiUsage) -> AiUsage) = s.update(transform)
}

/**
 * Gemini adapter + AI gateway against a local mock server. These prove the request shape, multilingual parsing,
 * menu guarding and every failure policy WITHOUT a real Google key. Live calls are documented separately.
 */
class GeminiGatewayTest {
    private lateinit var gemini: MockWebServer
    private lateinit var openAiServer: MockWebServer
    private val http = HttpExecutor(OkHttpClient())
    private val menu = listOf(
        MenuItem(1, "Chicken Gravy", "", "Chicken", 25_000, false, true, 30),
        MenuItem(2, "Chicken Thali", "", "Thali", 30_000, false, true, 30),
        MenuItem(3, "Egg Rice", "", "Rice", 15_000, false, true, 20),
    )
    private lateinit var settings: FakeSettingsRepository
    private lateinit var usage: FakeUsageStore
    private lateinit var audit: FakeAudit
    private lateinit var clock: TestClock
    private val alerts = mutableListOf<String>()
    private lateinit var gateway: AiGateway
    private lateinit var endpoints: IntegrationEndpoints

    @Before fun setUp() {
        gemini = MockWebServer().apply { start() }
        openAiServer = MockWebServer().apply { start() }
        endpoints = IntegrationEndpoints(openAi = openAiServer.url("/").toString(), gemini = gemini.url("/").toString())
        settings = FakeSettingsRepository(OwnerSettings(aiStatus = AiStatus.ACTIVE), IntegrationConfig(aiProvider = AiProvider.GEMINI))
        usage = FakeUsageStore(); audit = FakeAudit(); clock = TestClock(); alerts.clear()
        val creds = FakeCredentials(CredentialKey.GEMINI_API_KEY to "AIzaTEST-not-a-real-key-000000000000", CredentialKey.OPENAI_API_KEY to "sk-x")
        gateway = AiGateway(
            settings,
            GeminiLanguageModel(http, creds, settings, endpoints),
            OpenAiLanguageModel(http, creds, settings, endpoints),
            usage, { t, _ -> alerts += t }, audit, clock,
        )
    }

    @After fun tearDown() { gemini.shutdown(); openAiServer.shutdown() }

    private fun answer(json: String, tokens: Int = 120) = MockResponse().setBody(
        """{"candidates":[{"content":{"role":"model","parts":[{"text":${Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(json))}}]},"finishReason":"STOP"}],"usageMetadata":{"totalTokenCount":$tokens}}""",
    )

    private suspend fun ask(text: String) = gateway.understand(text, menu, AgentSession())

    // ---------------------------------------------------------------- request shape, privacy, cost

    @Test fun `request uses header key, JSON mode, token cap, menu names only and no customer data`() = runTest {
        gemini.enqueue(answer("""{"intent":"GREETING","language":"EN","items":[],"needsHuman":false,"confidence":0.9}"""))
        ask("hello")
        val req = gemini.takeRequest()
        assertEquals("/v1beta/models/gemini-2.5-flash-lite:generateContent", req.path)
        assertEquals("AIzaTEST-not-a-real-key-000000000000", req.getHeader("x-goog-api-key"))
        assertFalse("key must not be in the URL", req.path!!.contains("key="))
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        val gen = body["generationConfig"]!!.jsonObject
        assertEquals("application/json", gen["responseMimeType"]!!.jsonPrimitive.content)
        assertEquals(300, gen["maxOutputTokens"]!!.jsonPrimitive.content.toInt())
        val prompt = body["systemInstruction"].toString()
        assertTrue(prompt.contains("Chicken Gravy"))
        assertFalse("prices must not be sent", prompt.contains("250") || prompt.contains("25000"))
        assertEquals(1, body["contents"]!!.jsonArray.size) // no history: one message only
    }

    @Test fun `long messages are truncated before sending`() = runTest {
        gemini.enqueue(answer("""{"intent":"OTHER","language":"EN","items":[],"needsHuman":false,"confidence":0.3}"""))
        ask("a".repeat(5_000))
        val body = Json.parseToJsonElement(gemini.takeRequest().body.readUtf8()).jsonObject
        val text = body["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertEquals(GeminiLanguageModel.MAX_INPUT_CHARS, text.length)
    }

    // ---------------------------------------------------------------- languages & intents (parsing of real-shaped answers)

    @Test fun `english order is parsed and tokens are counted`() = runTest {
        gemini.enqueue(answer("""{"intent":"ORDER_ITEMS","language":"EN","items":[{"name":"Chicken Thali","quantity":2}],"customerName":null,"address":null,"earlyDeliveryNote":null,"needsHuman":false,"confidence":0.95}""", 210))
        val r = ask("I want 2 chicken thali") as ModelResult.Understood
        assertEquals(AiIntent.ORDER_ITEMS, r.understanding.intent)
        assertEquals("Chicken Thali", r.understanding.items.single().name)
        assertEquals(2, r.understanding.items.single().quantity)
        assertEquals(210L, usage.usage.value.tokensToday)
        assertEquals(1, usage.usage.value.requestsToday)
    }

    @Test fun `hindi menu question is parsed`() = runTest {
        gemini.enqueue(answer("""{"intent":"MENU_QUESTION","language":"HI","items":[],"needsHuman":false,"confidence":0.9}"""))
        val r = ask("आज मेनू में क्या है?") as ModelResult.Understood
        assertEquals(AiIntent.MENU_QUESTION, r.understanding.intent)
        assertEquals(Lang.HI, r.understanding.language)
    }

    @Test fun `gujarati order is parsed`() = runTest {
        gemini.enqueue(answer("""{"intent":"ORDER_ITEMS","language":"GU","items":[{"name":"Chicken Gravy","quantity":1}],"needsHuman":false,"confidence":0.9}"""))
        val r = ask("મને એક ચિકન ગ્રેવી જોઈએ") as ModelResult.Understood
        assertEquals(Lang.GU, r.understanding.language)
        assertEquals("Chicken Gravy", r.understanding.items.single().name)
    }

    @Test fun `fenced json answers are accepted`() = runTest {
        gemini.enqueue(answer("```json\n{\"intent\":\"PRICE_QUESTION\",\"language\":\"HINGLISH\",\"items\":[],\"needsHuman\":false,\"confidence\":0.8}\n```"))
        assertEquals(AiIntent.PRICE_QUESTION, (ask("thali kitne ka hai") as ModelResult.Understood).understanding.intent)
    }

    @Test fun `dishes not on the menu are dropped even if the model invents them`() = runTest {
        gemini.enqueue(answer("""{"intent":"ORDER_ITEMS","language":"EN","items":[{"name":"Butter Chicken","quantity":1},{"name":"egg rice","quantity":99}],"needsHuman":false,"confidence":0.9}"""))
        val items = (ask("butter chicken and egg rice") as ModelResult.Understood).understanding.items
        assertEquals(1, items.size)
        assertEquals("Egg Rice", items.single().name) // canonical menu name
        assertEquals(50, items.single().quantity)     // clamped
    }

    // ---------------------------------------------------------------- failure policy

    @Test fun `quota exhausted pauses AI, notifies owner, blocks further calls and never uses OpenAI`() = runTest {
        gemini.enqueue(MockResponse().setResponseCode(429).setBody(
            """{"error":{"code":429,"message":"You exceeded your current quota.","status":"RESOURCE_EXHAUSTED","details":[{"violations":[{"quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier"}]}]}}"""))
        assertTrue(ask("hi") is ModelResult.Failed)
        assertEquals(AiStatus.PAUSED, settings.state.value.aiStatus)
        assertEquals(1, alerts.size)
        assertEquals(AiErrorKind.QUOTA_EXHAUSTED, usage.usage.value.errors.first().kind)
        // Second message: refused locally, no network call to Gemini and none to OpenAI.
        assertTrue(ask("hello again") is ModelResult.Failed)
        assertEquals(1, gemini.requestCount)
        assertEquals(0, openAiServer.requestCount)
    }

    @Test fun `per-minute 429 only cools down and does not pause AI`() = runTest {
        gemini.enqueue(MockResponse().setResponseCode(429).setBody(
            """{"error":{"code":429,"message":"Quota exceeded","status":"RESOURCE_EXHAUSTED","details":[{"violations":[{"quotaId":"GenerateRequestsPerMinutePerProjectPerModel-FreeTier"}]}]}}"""))
        ask("hi")
        assertEquals(AiStatus.ACTIVE, settings.state.value.aiStatus)
        assertEquals(AiErrorKind.RATE_LIMITED, usage.usage.value.errors.first().kind)
        assertTrue(ask("hi") is ModelResult.Failed) // inside the cool-down: no request
        assertEquals(1, gemini.requestCount)
        clock.advanceMinutes(2)
        gemini.enqueue(answer("""{"intent":"GREETING","language":"EN","items":[],"needsHuman":false,"confidence":0.9}"""))
        assertTrue(ask("hi") is ModelResult.Understood)
    }

    @Test fun `invalid key pauses AI and notifies`() = runTest {
        gemini.enqueue(MockResponse().setResponseCode(400).setBody(
            """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}"""))
        assertTrue(ask("hi") is ModelResult.Failed)
        assertEquals(AiErrorKind.INVALID_KEY, usage.usage.value.errors.first().kind)
        assertEquals(AiStatus.PAUSED, settings.state.value.aiStatus)
        assertEquals(1, alerts.size)
    }

    @Test fun `network failure is reported once without retry or pause`() = runTest {
        gemini.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val r = ask("hi") as ModelResult.Failed
        assertTrue(r.networkError)
        assertEquals(AiErrorKind.NETWORK, usage.usage.value.errors.first().kind)
        assertEquals(AiStatus.ACTIVE, settings.state.value.aiStatus)
        assertEquals(1, gemini.requestCount)
    }

    @Test fun `provider unavailable 503 is recorded without retry or pause`() = runTest {
        gemini.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":{"code":503,"message":"The model is overloaded.","status":"UNAVAILABLE"}}"""))
        assertTrue(ask("hi") is ModelResult.Failed)
        assertEquals(AiErrorKind.PROVIDER_UNAVAILABLE, usage.usage.value.errors.first().kind)
        assertEquals(1, gemini.requestCount)
        assertEquals(AiStatus.ACTIVE, settings.state.value.aiStatus)
    }

    @Test fun `app daily limit stops requests before they are sent and pauses AI`() = runTest {
        settings.configState.update { it.copy(aiDailyRequestLimit = 1) }
        gemini.enqueue(answer("""{"intent":"GREETING","language":"EN","items":[],"needsHuman":false,"confidence":0.9}"""))
        assertTrue(ask("hi") is ModelResult.Understood)
        assertTrue(ask("hi") is ModelResult.Failed)
        assertEquals(1, gemini.requestCount)
        assertEquals(AiStatus.PAUSED, settings.state.value.aiStatus)
        assertEquals(AiErrorKind.APP_LIMIT, usage.usage.value.errors.first().kind)
    }

    @Test fun `per-minute app limit is enforced`() = runTest {
        settings.configState.update { it.copy(aiPerMinuteLimit = 2) }
        repeat(2) { gemini.enqueue(answer("""{"intent":"GREETING","language":"EN","items":[],"needsHuman":false,"confidence":0.9}""")) }
        ask("1"); ask("2")
        assertTrue(ask("3") is ModelResult.Failed)
        assertEquals(2, gemini.requestCount)
        assertEquals(AiStatus.ACTIVE, settings.state.value.aiStatus)
    }

    @Test fun `grok cannot be used and makes no network calls`() = runTest {
        settings.configState.update { it.copy(aiProvider = AiProvider.GROK) }
        assertTrue(ask("hi") is ModelResult.Failed)
        assertEquals(0, gemini.requestCount + openAiServer.requestCount)
    }

    @Test fun `bad model output is a failure, not a guess`() = runTest {
        gemini.enqueue(answer("sure! here is your order"))
        assertTrue(ask("hi") is ModelResult.Failed)
        assertEquals(AiErrorKind.BAD_OUTPUT, usage.usage.value.errors.first().kind)
    }

    @Test fun `usage counters reset on a new day`() = runTest {
        gemini.enqueue(answer("""{"intent":"GREETING","language":"EN","items":[],"needsHuman":false,"confidence":0.9}"""))
        ask("hi")
        assertEquals(1, usage.usage.value.requestsToday)
        clock.advanceMinutes(24 * 60 + 1)
        assertEquals(0, usage.usage.value.rolledTo(AiGateway.dayKey(clock.now())).requestsToday)
    }

    // ---------------------------------------------------------------- connection tester

    @Test fun `tester succeeds only when the selected model is offered to the key`() = runTest {
        val creds = FakeCredentials(CredentialKey.GEMINI_API_KEY to "AIzaTEST")
        gemini.enqueue(MockResponse().setBody("""{"models":[{"name":"models/gemini-2.5-flash-lite"},{"name":"models/gemini-3.8-flash"}]}"""))
        val ok = GeminiConnectionTester(http, creds, settings, endpoints).test()
        assertTrue(ok.message, ok.success)
        val req = gemini.takeRequest()
        assertEquals("AIzaTEST", req.getHeader("x-goog-api-key"))
        assertTrue(req.path!!.startsWith("/v1beta/models"))

        settings.configState.update { it.copy(geminiModel = "gemini-3.5-flash-lite") }
        gemini.enqueue(MockResponse().setBody("""{"models":[{"name":"models/gemini-2.5-flash-lite"}]}"""))
        assertFalse(GeminiConnectionTester(http, creds, settings, endpoints).test().success)
    }

    @Test fun `tester reports invalid key and missing key honestly`() = runTest {
        gemini.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"code":400,"message":"API key not valid.","status":"INVALID_ARGUMENT"}}"""))
        val bad = GeminiConnectionTester(http, FakeCredentials(CredentialKey.GEMINI_API_KEY to "AIzaBAD"), settings, endpoints).test()
        assertFalse(bad.success)
        assertTrue(bad.message.contains("API key not valid"))
        val none = GeminiConnectionTester(http, FakeCredentials(), settings, endpoints).test()
        assertFalse(none.success)
        assertEquals(1, gemini.requestCount)
    }

    @Test fun `classifier maps provider errors`() {
        assertEquals(AiErrorKind.QUOTA_EXHAUSTED, AiGateway.classify(ModelResult.Failed("Gemini HTTP 429: quota [quota: GenerateRequestsPerDay]", httpCode = 429)))
        assertEquals(AiErrorKind.INVALID_KEY, AiGateway.classify(ModelResult.Failed("HTTP 403", httpCode = 403)))
        assertEquals(AiErrorKind.PROVIDER_UNAVAILABLE, AiGateway.classify(ModelResult.Failed("HTTP 500", httpCode = 500)))
        assertNull(null as JsonObject?)
    }
}
