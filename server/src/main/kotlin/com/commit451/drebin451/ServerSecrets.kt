package com.commit451.drebin451

import kotlinx.serialization.json.Json
import java.io.InputStream

internal const val ServerSecretsResource = "/drebin451-runtime-secrets.json"

/** Credentials supplied by the trusted server build; ordinary checkouts have no such resource. */
internal object ServerSecrets {
    val bundled: Map<String, String> by lazy {
        loadBundledServerSecrets(javaClass.getResourceAsStream(ServerSecretsResource))
    }
}

internal fun loadBundledServerSecrets(resource: InputStream?): Map<String, String> {
    if (resource == null) return emptyMap()
    return try {
        resource.bufferedReader(Charsets.UTF_8).use { reader ->
            Json.decodeFromString<Map<String, String>>(reader.readText())
        }
    } catch (_: Exception) {
        // Serialization exceptions can include the JSON input, which contains credentials.
        error("Could not read bundled server credentials from $ServerSecretsResource")
    }
}

/** Runtime overrides, including legacy aliases, take precedence over build-time credentials. */
internal fun serverSecret(
    vararg names: String,
    env: Map<String, String> = System.getenv(),
    bundled: Map<String, String> = ServerSecrets.bundled,
): String? = names.firstNotNullOfOrNull { env[it]?.trim()?.takeIf(String::isNotEmpty) }
    ?: names.firstNotNullOfOrNull { bundled[it]?.trim()?.takeIf(String::isNotEmpty) }
