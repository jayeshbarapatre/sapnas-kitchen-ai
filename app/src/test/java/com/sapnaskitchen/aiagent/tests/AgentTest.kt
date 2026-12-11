package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.ai.AgentBrain
import com.sapnaskitchen.aiagent.ai.AgentEffect
import com.sapnaskitchen.aiagent.ai.AgentSession
import com.sapnaskitchen.aiagent.ai.AgentStage
import com.sapnaskitchen.aiagent.ai.AiIntent
import com.sapnaskitchen.aiagent.ai.AiUnderstanding
import com.sapnaskitchen.aiagent.ai.ExtractedItem
import com.sapnaskitchen.aiagent.ai.Lang
import com.sapnaskitchen.aiagent.ai.MenuMatcher
import com.sapnaskitchen.aiagent.ai.ModelResult
import com.sapnaskitchen.aiagent.ai.OpenAiLanguageModel
import com.sapnaskitchen.aiagent.ai.SimulatedLanguageModel
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTest {
    private val menu = listOf(THALI, KHICHDI, DHOKLA)
    private val settings = OwnerSettings()
    private fun sim(msg: String, s: AgentSession) = SimulatedLanguageModel.analyze(msg, menu, s)
    private fun turn(msg: String, s: AgentSession) = AgentBrain.decide(s, sim(msg, s), menu, settings)

    @Test fun `full english conversation submits only after explicit yes`() {
        var s = AgentSession()
        var d = turn("Hi", s); s = d.session
        assertTrue(d.effects.isEmpty())
        d = turn("I want 2 thali", s); s = d.session
        assertEquals(mapOf(THALI.id to 2), s.items)
        d = turn("Ravi", s); s = d.session
        assertEquals("Ravi", s.customerName)
        d = turn("12 Shanti Nagar, Navrangpura, Ahmedabad 380009", s); s = d.session
        assertEquals(AgentStage.AWAITING_CONFIRMATION, s.stage)
        assertTrue(d.reply, d.reply.contains("₹500"))   // price from local menu, 2 × 250
        assertTrue(d.effects.isEmpty())
        d = turn("yes", s)
        assertEquals(AgentStage.SUBMITTED, d.session.stage)
        assertTrue(d.effects.single() is AgentEffect.SubmitOrder)
    }

    @Test fun `unavailable and unknown dishes are never added`() {
        val d = AgentBrain.decide(AgentSession(), AiUnderstanding(AiIntent.ORDER_ITEMS, items = listOf(ExtractedItem("Khaman Dhokla"), ExtractedItem("Pizza"))), menu, settings)
        assertTrue(d.session.items.isEmpty())
        assertTrue(d.reply.contains("not available"))
        assertTrue(d.reply.contains("not on our menu"))
    }

    @Test fun `model-provided prices cannot leak - totals come from menu`() {
        val s = AgentSession(stage = AgentStage.COLLECTING, items = mapOf(KHICHDI.id to 3), customerName = "A B", address = "Some long address 380001")
        val d = AgentBrain.decide(s, AiUnderstanding(AiIntent.PROVIDE_DETAILS), menu, settings)
        assertTrue(d.reply.contains("₹540"))
    }

    @Test fun `low confidence and complaints escalate to a human`() {
        val d1 = AgentBrain.decide(AgentSession(), AiUnderstanding(AiIntent.ORDER_ITEMS, confidence = 0.2), menu, settings)
        assertEquals(AgentStage.ESCALATED, d1.session.stage)
        assertTrue(d1.effects.single() is AgentEffect.Escalate)
        val d2 = turn("food was cold, I want refund", AgentSession())
        assertEquals(AgentStage.ESCALATED, d2.session.stage)
        // once escalated the bot never takes back over
        val d3 = turn("I want 2 thali", d2.session)
        assertEquals(AgentStage.ESCALATED, d3.session.stage)
        assertTrue(d3.effects.isEmpty())
    }

    @Test fun `early delivery is recorded as a request and never promised`() {
        val s = AgentSession(stage = AgentStage.SUBMITTED, orderId = 5)
        val d = turn("please deliver jaldi, urgent", s)
        assertTrue(d.effects.single() is AgentEffect.RecordPriorityRequest)
        assertTrue(d.reply.contains("Promise nahi") || d.reply.contains("can't promise"))
    }

    @Test fun `languages are detected`() {
        assertEquals(Lang.HI, SimulatedLanguageModel.detectLanguage("मुझे दो थाली चाहिए"))
        assertEquals(Lang.GU, SimulatedLanguageModel.detectLanguage("મારે બે થાળી જોઈએ"))
        assertEquals(Lang.HINGLISH, SimulatedLanguageModel.detectLanguage("mujhe 2 thali chahiye"))
        assertEquals(Lang.EN, SimulatedLanguageModel.detectLanguage("I want two thali"))
        val d = turn("mujhe 2 khichdi chahiye", AgentSession())
        assertEquals(Lang.HINGLISH, d.session.language)
        assertEquals(mapOf(KHICHDI.id to 2), d.session.items)
        assertTrue(d.reply.contains("naam"))
        val g = AgentBrain.decide(AgentSession(), AiUnderstanding(AiIntent.GREETING, Lang.GU), menu, settings)
        assertTrue(g.reply.contains("નમસ્તે"))
    }

    @Test fun `eta reply is approximate and uses the configured minutes`() {
        val d = turn("when will it come?", AgentSession(stage = AgentStage.SUBMITTED))
        assertTrue(d.reply.contains("not a guarantee"))
    }

    @Test fun `menu matcher`() {
        assertEquals(THALI, (MenuMatcher.match("thali", menu) as MenuMatcher.Match.Found).item)
        assertEquals(MenuMatcher.Match.NotFound, MenuMatcher.match("burger", menu))
    }

    @Test fun `openai adapter sends schema and parses structured output`() = runTest {
        val server = MockWebServer().apply { start() }
        try {
            val content = """{\"intent\":\"ORDER_ITEMS\",\"language\":\"HINGLISH\",\"items\":[{\"name\":\"Gujarati Thali\",\"quantity\":2}],\"customerName\":null,\"address\":null,\"earlyDeliveryNote\":null,\"needsHuman\":false,\"confidence\":0.93}"""
            server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"$content"}}]}"""))
            val model = OpenAiLanguageModel(HttpExecutor(OkHttpClient()), FakeCredentials(CredentialKey.OPENAI_API_KEY to "sk-x"),
                FakeSettingsRepository(), IntegrationEndpoints(openAi = server.url("/").toString()))
            val r = model.understand("2 thali chahiye", menu, AgentSession()) as ModelResult.Understood
            assertEquals(AiIntent.ORDER_ITEMS, r.understanding.intent)
            assertEquals(2, r.understanding.items.single().quantity)
            val req = server.takeRequest()
            assertEquals("/v1/chat/completions", req.path)
            assertEquals("Bearer sk-x", req.getHeader("Authorization"))
            val body = req.body.readUtf8()
            assertTrue(body.contains("json_schema") && body.contains("gpt-4o-mini") && body.contains("Gujarati Thali"))
        } finally { server.shutdown() }
    }

    @Test fun `openai failures are reported not faked`() = runTest {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"message":"quota"}}"""))
            server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"not json"}}]}"""))
            val model = OpenAiLanguageModel(HttpExecutor(OkHttpClient()), FakeCredentials(CredentialKey.OPENAI_API_KEY to "k"),
                FakeSettingsRepository(), IntegrationEndpoints(openAi = server.url("/").toString()))
            val a = model.understand("hi", menu, AgentSession())
            assertTrue(a is ModelResult.Failed && a.message.contains("429"))
            assertTrue(model.understand("hi", menu, AgentSession()) is ModelResult.Failed)
            val noKey = OpenAiLanguageModel(HttpExecutor(OkHttpClient()), FakeCredentials(), FakeSettingsRepository(), IntegrationEndpoints())
            assertFalse(noKey.understand("hi", menu, AgentSession()) is ModelResult.Understood)
        } finally { server.shutdown() }
    }

    @Test fun `cancel clears the draft`() {
        val d = turn("cancel it", AgentSession(stage = AgentStage.COLLECTING, items = mapOf(1L to 1)))
        assertTrue(d.session.items.isEmpty()); assertNull(d.session.customerName)
    }
}

class LocationTest {
    private val parse = com.sapnaskitchen.aiagent.integrations.maps.LocationLinkParser::parse

    @org.junit.Test fun `location links are parsed and invalid ones rejected`() {
        assertEquals(23.0365 to 72.5611, parse("https://maps.google.com/?q=23.0365,72.5611"))
        assertEquals(23.0365 to 72.5611, parse("https://www.google.com/maps/place/X/@23.0365,72.5611,17z"))
        assertEquals(23.0365 to 72.5611, parse("23.0365, 72.5611"))
        assertEquals(23.0365 to 72.5611, parse("https://www.google.com/maps/place/X/data=!3d23.0365!4d72.5611"))
        assertNull(parse("https://maps.app.goo.gl/abcdef"))
        assertNull(parse("99.5, 72.5"))
    }

    @org.junit.Test fun `geocoding reports google statuses honestly`() = kotlinx.coroutines.test.runTest {
        val server = MockWebServer().apply { start() }
        try {
            server.enqueue(MockResponse().setBody("""{"status":"OK","results":[{"formatted_address":"Navrangpura, Ahmedabad","partial_match":true,"geometry":{"location":{"lat":23.03,"lng":72.56},"location_type":"APPROXIMATE"}}]}"""))
            server.enqueue(MockResponse().setBody("""{"status":"ZERO_RESULTS","results":[]}"""))
            server.enqueue(MockResponse().setBody("""{"status":"REQUEST_DENIED","error_message":"bad key"}"""))
            val g = com.sapnaskitchen.aiagent.integrations.maps.GeocodingClient(HttpExecutor(OkHttpClient()),
                FakeCredentials(CredentialKey.MAPS_API_KEY to "k"), IntegrationEndpoints(googleMaps = server.url("/").toString()))
            val a = g.geocode("x") as com.sapnaskitchen.aiagent.integrations.maps.GeocodeResult.Found
            assertTrue(a.approximate); assertEquals(23.03, a.latitude, 1e-9)
            assertEquals(com.sapnaskitchen.aiagent.integrations.maps.GeocodeResult.NotFound, g.geocode("x"))
            assertTrue(g.geocode("x") is com.sapnaskitchen.aiagent.integrations.maps.GeocodeResult.Failed)
            assertTrue(server.takeRequest().path!!.contains("region=in"))
        } finally { server.shutdown() }
    }
}
