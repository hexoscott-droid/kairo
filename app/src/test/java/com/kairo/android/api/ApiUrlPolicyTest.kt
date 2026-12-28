package com.kairo.android.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiUrlPolicyTest {
    @Test
    fun pastedEndpointSuffixesAreRemovedFromBaseUrl() {
        val host = "https://api.example.org"
        assertEquals(host, KairoApiClient.normalizeBaseUrl(" https://api.example.org/ "))
        assertEquals(host, KairoApiClient.normalizeBaseUrl("$host/health"))
        assertEquals(host, KairoApiClient.normalizeBaseUrl("$host/api/chat"))
        assertEquals(host, KairoApiClient.normalizeBaseUrl("$host/api/v1"))
        assertEquals(host, KairoApiClient.normalizeBaseUrl("$host/api/v1/"))
        assertEquals(host, KairoApiClient.normalizeBaseUrl("$host/api/v1/health"))
        assertEquals(host, KairoApiClient.normalizeBaseUrl("$host/api/v1/assistant/chat"))
        assertEquals(
            "$host/kairo",
            KairoApiClient.normalizeBaseUrl("$host/kairo/health")
        )
        assertEquals(
            "$host/kairo",
            KairoApiClient.normalizeBaseUrl("$host/kairo")
        )
        assertEquals(
            "https://health",
            KairoApiClient.normalizeBaseUrl("https://health")
        )
    }

    @Test
    fun productionUrlMustBeHttps() {
        assertTrue(KairoApiClient.isSecureBaseUrl("https://api.example.org"))
        assertTrue(KairoApiClient.isSecureBaseUrl("https://api.example.org/kairo"))
        assertFalse(KairoApiClient.isSecureBaseUrl("http://api.example.org"))
        assertFalse(KairoApiClient.isSecureBaseUrl("http://127.0.0.1:3080"))
        assertFalse(KairoApiClient.isSecureBaseUrl("https://"))
        assertFalse(KairoApiClient.isSecureBaseUrl(""))
        assertFalse(KairoApiClient.isSecureBaseUrl("ftp://api.example.org"))
    }
}
