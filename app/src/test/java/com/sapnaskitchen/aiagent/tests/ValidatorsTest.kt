package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.format.parseRupeesToPaise
import com.sapnaskitchen.aiagent.core.validation.CoordinateValidator
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.core.validation.SecretValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidatorsTest {

    @Test fun `business number in every common format normalises to E164`() {
        listOf("+91 8866021829", "8866021829", "08866021829", "918866021829", "+91 88660-21829").forEach {
            assertEquals(it, "+918866021829", PhoneValidator.normalizeIndianMobile(it))
        }
    }

    @Test fun `invalid mobile numbers are rejected`() {
        listOf("", "12345", "5866021829", "+1 415 555 0100", "88660218299").forEach {
            assertNull(it, PhoneValidator.normalizeIndianMobile(it))
        }
    }

    @Test fun `phone display format`() {
        assertEquals("+91 88660 21829", PhoneValidator.display("+918866021829"))
    }

    @Test fun `openai key validation`() {
        assertFalse(SecretValidator.validateOpenAiKey("").isValid)
        assertFalse(SecretValidator.validateOpenAiKey("sk-short").isValid)
        assertFalse(SecretValidator.validateOpenAiKey("abcdefghijklmnopqrstuvwxyz").isValid)
        assertFalse(SecretValidator.validateOpenAiKey("sk-abc def ghijklmnopqrstuvwxyz").isValid)
        assertTrue(SecretValidator.validateOpenAiKey("sk-proj-abcdefghijklmnopqrstuvwxyz").isValid)
    }

    @Test fun `maps key with unusual prefix only warns`() {
        val v = SecretValidator.validateGoogleMapsKey("XYZabcdefghijklmnopqrstuvwxyz123456")
        assertTrue(v.isValid)
        assertNotNull(v.warning)
    }

    @Test fun `mask reveals only last four characters`() {
        val masked = SecretValidator.mask("sk-proj-secretvalue1234")
        assertTrue(masked.endsWith("1234"))
        assertFalse(masked.contains("secret"))
    }

    @Test fun `coordinates must be in range and paired`() {
        assertFalse(CoordinateValidator.latitude("91").isValid)
        assertFalse(CoordinateValidator.longitude("-181").isValid)
        assertTrue(CoordinateValidator.latitude("23.0225").isValid)
        assertFalse(CoordinateValidator.pair("23.0", "").isValid)
        assertTrue(CoordinateValidator.pair("", "").isValid)
    }

    @Test fun `rupee parsing and formatting`() {
        assertEquals(12050L, parseRupeesToPaise("120.50"))
        assertEquals(100000L, parseRupeesToPaise("₹1,000"))
        assertNull(parseRupeesToPaise("abc"))
        assertNull(parseRupeesToPaise("-5"))
        assertTrue(formatRupees(123450).contains("1,234.50"))
    }
}
