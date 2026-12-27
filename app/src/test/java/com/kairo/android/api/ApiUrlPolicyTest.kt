package com.kairo.android.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiUrlPolicyTest {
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
