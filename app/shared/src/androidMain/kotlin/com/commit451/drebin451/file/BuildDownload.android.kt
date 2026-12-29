package com.commit451.drebin451.file

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.OutputStream
import java.security.MessageDigest

/** Fixed memory even for a 1 GiB build. Hash exactly what is written to the private staging file. */
internal suspend fun ByteReadChannel.copyBuildTo(
    output: OutputStream,
    expectedSize: Long,
    expectedSha256: String? = null,
): Boolean {
    val digest = expectedSha256?.let { MessageDigest.getInstance("SHA-256") }
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val read = readAvailable(buffer)
        if (read == -1) break
        total += read
        check(expectedSize <= 0 || total <= expectedSize) { "Unexpected download size." }
        output.write(buffer, 0, read)
        digest?.update(buffer, 0, read)
    }
    closedCause?.let { throw it }
    check(total > 0 && (expectedSize <= 0 || total == expectedSize)) { "Incomplete download." }
    return digest == null || digest.digest().toHexString() == expectedSha256
}
