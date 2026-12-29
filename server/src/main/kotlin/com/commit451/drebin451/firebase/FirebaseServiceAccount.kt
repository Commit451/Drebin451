package com.commit451.drebin451.firebase

import com.commit451.drebin451.ServerSecrets
import java.io.File
import java.util.Base64

internal const val FirebaseServiceAccountBase64Env = "FIREBASE_SERVICE_ACCOUNT_BASE64"
internal const val FirebaseServiceAccountRawEnv = "FIREBASE_SERVICE_ACCOUNT"
internal const val FirebaseServiceAccountPathEnv = "FIREBASE_SERVICE_ACCOUNT_PATH"

/** Only explicitly configured credentials may override the private server build. */
internal fun firebaseServiceAccountJson(
    env: Map<String, String> = System.getenv(),
    bundled: Map<String, String> = ServerSecrets.bundled,
    readFile: (String) -> ByteArray = { File(it).readBytes() },
): ByteArray {
    env[FirebaseServiceAccountBase64Env]
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { return decodeServiceAccountBase64(it) }

    env[FirebaseServiceAccountRawEnv]
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { return it.toByteArray() }

    env[FirebaseServiceAccountPathEnv]
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { configuredPath ->
            return runCatching { readFile(configuredPath) }
                .getOrElse { error ->
                    throw IllegalStateException(
                        "Could not read Firebase service account from $FirebaseServiceAccountPathEnv",
                        error,
                    )
                }
        }

    bundled[FirebaseServiceAccountBase64Env]
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.let { return decodeServiceAccountBase64(it) }

    error(
        "No Firebase service account configured. Set $FirebaseServiceAccountBase64Env, " +
                "$FirebaseServiceAccountRawEnv, or $FirebaseServiceAccountPathEnv.",
    )
}

private fun decodeServiceAccountBase64(encoded: String): ByteArray = try {
    Base64.getDecoder().decode(encoded).also {
        check(it.isNotEmpty()) { "$FirebaseServiceAccountBase64Env decoded to an empty value" }
    }
} catch (_: IllegalArgumentException) {
    error("$FirebaseServiceAccountBase64Env is not valid base64")
}
