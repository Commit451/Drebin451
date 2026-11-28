package com.commit451.drebin451

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ServerSecretsTest {
    @Test
    fun `ordinary checkout needs no bundled credentials`() {
        assertEquals(emptyMap(), loadBundledServerSecrets(null))
        assertNull(serverSecret("STRIPE_SECRET_KEY", env = emptyMap(), bundled = emptyMap()))
    }

    @Test
    fun `bundle preserves escaped strings and UTF-8`() {
        val json = """{"B2_APPLICATION_KEY":"test-\"quoted\"-\\-\n-é"}"""
        val bundled = loadBundledServerSecrets(json.byteInputStream(Charsets.UTF_8))

        assertEquals("test-\"quoted\"-\\-\n-é", bundled["B2_APPLICATION_KEY"])
        assertEquals(
            "test-\"quoted\"-\\-\n-é",
            serverSecret("B2_APPLICATION_KEY", env = emptyMap(), bundled = bundled),
        )
    }

    @Test
    fun `nonblank environment wins and blank environment uses bundle`() {
        val bundled = mapOf("STRIPE_SECRET_KEY" to "bundled-key")

        assertEquals(
            "runtime-key",
            serverSecret("STRIPE_SECRET_KEY", env = mapOf("STRIPE_SECRET_KEY" to " runtime-key "), bundled = bundled),
        )
        assertEquals(
            "bundled-key",
            serverSecret("STRIPE_SECRET_KEY", env = mapOf("STRIPE_SECRET_KEY" to "  "), bundled = bundled),
        )
    }

    @Test
    fun `malformed bundle fails without exposing its contents`() {
        val sensitiveValue = "private-test-value"
        val error = assertFailsWith<IllegalStateException> {
            loadBundledServerSecrets("""{"STRIPE_SECRET_KEY":"$sensitiveValue","broken":}""".byteInputStream())
        }

        assertFalse(error.stackTraceToString().contains(sensitiveValue))
        assertNull(error.cause)
    }

    @Test
    fun `cron bundle supports environment overrides including legacy alias`() {
        val bundled = mapOf("DREBIN451_CRON_SECRET" to "bundled-cron")

        assertEquals("bundled-cron", configuredCronSecret(env = emptyMap(), bundled = bundled))
        assertEquals(
            "override-cron",
            configuredCronSecret(env = mapOf("CRON_SECRET" to "override-cron"), bundled = bundled),
        )
    }
}
