package com.qahwatv.accountsdk

import org.junit.Assert.*
import org.junit.Test

class SdkConfigTest {
    @Test
    fun `apiBaseUrl is required`() {
        assertThrows(IllegalArgumentException::class.java) {
            SdkConfig(apiBaseUrl = "")
        }
    }

    @Test
    fun `passport type mapping is configurable`() {
        val types = PassportTypes(google = 9, apple = 10)
        assertEquals(9, types.of("google"))
        assertEquals(10, types.of("apple"))
        assertNull(types.of("unknown"))
    }

    @Test
    fun `X-Client built from identity`() {
        val identity = ClientIdentity(
            platformId = "2", platformAppId = "2002", channel = "platform",
            version = "1.0.0", osName = "Android",
        )
        val value = identity.buildValue(language = "ar-SA")!!
        assertTrue(value.contains("platformId=2"))
        assertTrue(value.contains("x-lang=ar-SA"))
        assertTrue(value.contains("channel=platform"))
    }

    @Test
    fun `empty identity sends no X-Client`() {
        assertNull(ClientIdentity().buildValue())
    }

    @Test
    fun `builder produces config`() {
        val config = SdkConfig.Builder("https://api.example.com/")
            .storageNamespace("tenant_a")
            .language("ar-SA")
            .tokenExpiredCode(99)
            .build()
        assertEquals("tenant_a", config.storageNamespace)
        assertEquals("ar-SA", config.language)
        assertEquals(99, config.tokenExpiredCode)
    }
}
