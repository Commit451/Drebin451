package com.commit451.drebin451.file

/**
 * A user-picked file represented by a platform handle rather than raw bytes. Keeping the source
 * handle lets Android and web stream files as large as 1 GiB without first duplicating them in RAM.
 */
internal class PickedFile(
    val fileName: String,
    val sizeBytes: Long,
    internal val sourceId: String,
    private val onRelease: () -> Unit = {},
) : AutoCloseable {
    /** Also aborts an in-progress browser fetch, without suspending inside a cancelled coroutine. */
    override fun close() = onRelease()
}
