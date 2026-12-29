package com.commit451.drebin451.firebase

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FirebaseServiceAccountTest {

    @Test
    fun `base64 environment value takes precedence`() {
        val expected = "{\"project_id\":\"drebin451\"}".toByteArray()
        val env = mapOf(
            FirebaseServiceAccountBase64Env to Base64.getEncoder().encodeToString(expected),
            FirebaseServiceAccountRawEnv to "wrong",
            FirebaseServiceAccountPathEnv to "/wrong/path.json",
        )

        val actual = firebaseServiceAccountJson(
            env,
            bundled = mapOf(FirebaseServiceAccountBase64Env to "unused-bundled-value"),
        ) { error("file fallback must not be read") }

        assertContentEquals(expected, actual)
    }

    @Test
    fun `raw JSON environment value remains a local fallback`() {
        val expected = "{\"type\":\"service_account\"}".toByteArray()

        val actual = firebaseServiceAccountJson(
            env = mapOf(FirebaseServiceAccountRawEnv to expected.decodeToString()),
            bundled = mapOf(FirebaseServiceAccountBase64Env to "unused-bundled-value"),
            readFile = { error("file fallback must not be read") },
        )

        assertContentEquals(expected, actual)
    }

    @Test
    fun `explicit local file path is supported`() {
        val expected = "local-json".toByteArray()
        val requestedPaths = mutableListOf<String>()

        val actual = firebaseServiceAccountJson(
            env = mapOf(FirebaseServiceAccountPathEnv to "/tmp/firebase-admin.json"),
            bundled = mapOf(FirebaseServiceAccountBase64Env to "unused-bundled-value"),
            readFile = { path ->
                requestedPaths += path
                expected
            },
        )

        assertContentEquals(expected, actual)
        assertContentEquals(listOf("/tmp/firebase-admin.json"), requestedPaths)
    }

    @Test
    fun `invalid base64 fails without falling back to a file`() {
        val error = assertFailsWith<IllegalStateException> {
            firebaseServiceAccountJson(
                env = mapOf(FirebaseServiceAccountBase64Env to "not-base64!"),
                bundled = emptyMap(),
                readFile = { error("invalid configured base64 must not fall back") },
            )
        }

        assertTrue(error.message.orEmpty().contains(FirebaseServiceAccountBase64Env))
    }

    @Test
    fun `missing credentials never trigger a source tree search`() {
        val paths = mutableListOf<String>()
        val error = assertFailsWith<IllegalStateException> {
            firebaseServiceAccountJson(emptyMap(), bundled = emptyMap()) { path ->
                paths += path
                byteArrayOf(1)
            }
        }
        assertTrue(paths.isEmpty())

        val message = error.message.orEmpty()
        assertTrue(message.contains(FirebaseServiceAccountBase64Env))
        assertTrue(message.contains(FirebaseServiceAccountRawEnv))
        assertTrue(message.contains(FirebaseServiceAccountPathEnv))
    }

    @Test
    fun `bundled credential works without environment or local files`() {
        val expected = "{\"project_id\":\"test-project\"}".toByteArray()
        val actual = firebaseServiceAccountJson(
            env = mapOf(FirebaseServiceAccountBase64Env to "  "),
            bundled = mapOf(FirebaseServiceAccountBase64Env to Base64.getEncoder().encodeToString(expected)),
            readFile = { error("bundled credential must not require a file") },
        )

        assertContentEquals(expected, actual)
    }

    @Test
    fun `invalid bundled base64 fails without consulting local files`() {
        val error = assertFailsWith<IllegalStateException> {
            firebaseServiceAccountJson(
                env = emptyMap(),
                bundled = mapOf(FirebaseServiceAccountBase64Env to "not-base64!"),
                readFile = { error("invalid bundled credential must not fall back") },
            )
        }

        assertTrue(error.message.orEmpty().contains(FirebaseServiceAccountBase64Env))
    }
}
