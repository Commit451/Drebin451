package com.commit451.drebin451.firebase

import com.commit451.drebin451.ServerSecrets
import java.io.File
import java.util.Base64

internal const val FirebaseServiceAccountBase64Env = "FIREBASE_SERVICE_ACCOUNT_BASE64"
internal const val FirebaseServiceAccountRawEnv = "FIREBASE_SERVICE_ACCOUNT"
internal const val FirebaseServiceAccountPathEnv = "FIREBASE_SERVICE_ACCOUNT_PATH"
internal const val DefaultFirebaseServiceAccountPath =
    "server/src/main/resources/drebin451-firebase-adminsdk.json"

private const val ServerWorkingDirectoryServiceAccountPath =
    "src/main/resources/drebin451-firebase-adminsdk.json"

/**
 * Resolves Firebase Admin credentials from runtime overrides or the private server build.
 *
 * Explicit base64, raw JSON, and file-path environment settings override the bundled credential.
 * Ordinary checkouts can also use the ignored historical source-tree path.
 */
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

    listOf(DefaultFirebaseServiceAccountPath, ServerWorkingDirectoryServiceAccountPath)
        .forEach { path ->
            runCatching { readFile(path) }.getOrNull()?.let { return it }
        }

    error(
        "No Firebase service account found in the server build. Set $FirebaseServiceAccountBase64Env, " +
                "$FirebaseServiceAccountRawEnv, or $FirebaseServiceAccountPathEnv; local fallback: " +
                DefaultFirebaseServiceAccountPath,
    )
}

private fun decodeServiceAccountBase64(encoded: String): ByteArray = try {
    Base64.getDecoder().decode(encoded).also {
        check(it.isNotEmpty()) { "$FirebaseServiceAccountBase64Env decoded to an empty value" }
    }
} catch (_: IllegalArgumentException) {
    error("$FirebaseServiceAccountBase64Env is not valid base64")
}
