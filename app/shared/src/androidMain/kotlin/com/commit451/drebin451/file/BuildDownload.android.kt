package com.commit451.drebin451.file

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.OutputStream

/** Stream to a document or Android install session. A generated ZIP has no known compressed size. */
internal suspend fun ByteReadChannel.copyDownloadTo(output: OutputStream, expectedSize: Long?) {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val read = readAvailable(buffer)
        if (read == -1) break
        total += read
        check(expectedSize == null || total <= expectedSize) { "Unexpected download size." }
        output.write(buffer, 0, read)
    }
    closedCause?.let { throw it }
    check(total > 0 && (expectedSize == null || total == expectedSize)) { "Incomplete download." }
}
