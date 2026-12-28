package com.kairo.android.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveTextFilterTest {
    @Test
    fun passwordPinAndOtpAreSensitive() {
        assertTrue(SensitiveTextFilter.isSensitive("Introduza a sua senha"))
        assertTrue(SensitiveTextFilter.isSensitive("PIN do cartao"))
        assertTrue(SensitiveTextFilter.isSensitive("Codigo OTP: 123456"))
        assertTrue(SensitiveTextFilter.isSensitive("OTP"))
        assertTrue(SensitiveTextFilter.isSensitive("CVV"))
        assertTrue(SensitiveTextFilter.isSensitive("IBAN"))
    }

    @Test
    fun normalScreenLabelsAreKept() {
        assertFalse(SensitiveTextFilter.isSensitive("WhatsApp"))
        assertFalse(SensitiveTextFilter.isSensitive("Mensagens"))
        assertFalse(SensitiveTextFilter.isSensitive("Joao: ola"))
        assertEquals("Mensagens", SensitiveTextFilter.clean("  Mensagens  "))
        assertNull(SensitiveTextFilter.clean("Introduza a senha"))
        assertNull(SensitiveTextFilter.clean("   "))
    }

    @Test
    fun longTextIsTruncated() {
        val cleaned = SensitiveTextFilter.clean("a".repeat(300), 100)
        assertEquals(103, cleaned?.length)
    }
}
