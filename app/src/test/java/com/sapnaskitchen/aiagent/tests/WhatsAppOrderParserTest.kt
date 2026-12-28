package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.domain.business.CatalogProduct
import com.sapnaskitchen.aiagent.domain.business.Confidence
import com.sapnaskitchen.aiagent.domain.business.WhatsAppOrderParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppOrderParserTest {
    private val products = listOf(CatalogProduct(1, "Chicken Dry"), CatalogProduct(2, "Chicken Curry"))
    private fun parse(t: String) = WhatsAppOrderParser.parse(t, products)

    @Test fun `structured message extracts every field`() {
        val p = parse(
            """
            Name: Ravi Patel
            Mobile: 98765 43210
            Order: 2 chicken dry, 1 chicken curry
            Address: B-12 Shanti Society, near Kankaria Lake, Maninagar, Ahmedabad
            Less spicy please
            """.trimIndent(),
        )
        assertEquals("Ravi Patel", p.customerName!!.value)
        assertEquals(Confidence.HIGH, p.customerName!!.confidence)
        assertEquals("+919876543210", p.phone!!.value)
        assertEquals(2, p.items.size)
        assertEquals(2, p.items.first { it.productId == 1L }.quantity)
        assertEquals(1, p.items.first { it.productId == 2L }.quantity)
        assertTrue(p.address!!.value.contains("Shanti Society"))
        assertEquals("Maninagar", p.area!!.value)
        assertTrue(p.notes.contains("Less spicy"))
        assertTrue(p.warnings.toString(), p.warnings.isEmpty())
    }

    @Test fun `single-line message with name label without colon keeps name and note out of the address`() {
        val p = parse("Hi 2 chicken curry please. Name Rakesh Patel, 9824512345, 12 Sundarvan Society near Kankaria lake, less spicy")
        assertEquals("Rakesh Patel", p.customerName!!.value)
        assertEquals(Confidence.MEDIUM, p.customerName!!.confidence)
        assertEquals("+919824512345", p.phone!!.value)
        assertEquals("12 Sundarvan Society near Kankaria lake", p.address!!.value)
        assertEquals("Kankaria", p.area!!.value)
        assertEquals(2, p.items.single().quantity)
        assertEquals("less spicy", p.notes)
    }

    @Test fun `comma separated address without keywords in every part is kept whole`() {
        val p = parse("1 chicken dry\nB-4, Gokul Park, Maninagar\n9898012345")
        assertEquals("B-4, Gokul Park, Maninagar", p.address!!.value)
    }

    @Test fun `whatsapp export line uses sender as name`() {
        val p = parse("[24/12/26, 7:15 pm] Neha Shah: Hi, need chicken curry 2 plates. 9824012345. Flat 5, Rambaug, Maninagar")
        assertEquals("Neha Shah", p.customerName!!.value)
        assertEquals(Confidence.MEDIUM, p.customerName!!.confidence)
        assertEquals("+919824012345", p.phone!!.value)
        assertEquals(1, p.items.size)
        assertEquals(2, p.items.single().quantity)
        assertEquals(2L, p.items.single().productId)
        assertEquals("Maninagar", p.area!!.value)
        assertNotNull(p.address)
    }

    @Test fun `android export format with dash`() {
        val p = parse("24/12/2026, 19:15 - Amit: 1 dry and 1 curry, 3 Vrundavan flats near CTM")
        assertEquals("Amit", p.customerName!!.value)
        assertEquals(2, p.items.size)
        assertTrue(p.items.all { it.confidence == Confidence.MEDIUM }) // matched by single word only
        assertEquals("CTM", p.area!!.value)
    }

    @Test fun `missing quantity is assumed and flagged`() {
        val p = parse("chicken dry bhejo")
        assertEquals(1, p.items.single().quantity)
        assertEquals(Confidence.LOW, p.items.single().confidence)
        assertFalse(p.fullyConfident)
        assertTrue(p.warnings.any { it.contains("assumed") })
        assertTrue(p.warnings.any { it.contains("phone") })
    }

    @Test fun `hindi number words and suffix quantities`() {
        val p = parse("do chicken dry aur chicken curry x3")
        assertEquals(2, p.items.first { it.productId == 1L }.quantity)
        assertEquals(Confidence.MEDIUM, p.items.first { it.productId == 1L }.confidence)
        assertEquals(3, p.items.first { it.productId == 2L }.quantity)
    }

    @Test fun `weight converts to 500 g portions with medium confidence`() {
        val p = parse("1 kg chicken dry please")
        // "1" is read as the quantity directly before the product — no: "kg" sits between, so the weight rule applies.
        val item = p.items.single()
        assertEquals(2, item.quantity)
        assertEquals(Confidence.MEDIUM, item.confidence)
    }

    @Test fun `phone formats with country code and spaces`() {
        assertEquals("+919876543210", WhatsAppOrderParser.normalizePhone("+91 98765-43210"))
        assertEquals("+919876543210", WhatsAppOrderParser.normalizePhone("098765 43210"))
        assertNull(WhatsAppOrderParser.normalizePhone("12345"))
        assertNull(WhatsAppOrderParser.normalizePhone("5876543210"))
    }

    @Test fun `two phone numbers are flagged`() {
        val p = parse("Ravi 9876543210, alternate 9123456789, 1 chicken dry")
        assertEquals(Confidence.MEDIUM, p.phone!!.confidence)
        assertTrue(p.warnings.any { it.contains("More than one phone") })
    }

    @Test fun `maps link is kept and not treated as address text`() {
        val p = parse("1 chicken curry\nLocation: https://maps.app.goo.gl/AbCd123\nName - Kiran")
        assertEquals("https://maps.app.goo.gl/AbCd123", p.mapsLink)
        assertEquals("Kiran", p.customerName!!.value)
    }

    @Test fun `text without products never produces items`() {
        val p = parse("Hello, what time do you open tomorrow?")
        assertTrue(p.items.isEmpty())
        assertTrue(p.warnings.any { it.contains("No product") })
    }

    @Test fun `my name is phrase`() {
        val p = parse("Hi my name is Sunil Mehta, 2 chicken dry to 14 Ashirwad bungalows, Isanpur. 9898989898")
        assertEquals("Sunil Mehta", p.customerName!!.value)
        assertEquals("Isanpur", p.area!!.value)
        assertEquals(2, p.items.single().quantity)
    }
}
