package com.commit451.drebin451.share

/**
 * One private record per installation. null = never launched; waiting = browser in flight;
 * done = consumed or skipped. A captured share survives a process restart during sign-in.
 * Only store a validated public path, never an arbitrary URL or an account credential.
 */
class InstallHandoff(
    private val read: () -> String?,
    private val write: (String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private companion object {
        const val WAITING = "waiting"
        const val DONE = "done"
        const val MAX_AGE_MS = 24L * 60 * 60 * 1000
    }

    /** True only when the caller should launch a browser. Don't relaunch on activity recreation. */
    fun begin(eligible: Boolean): Boolean {
        val record = read()
        if (record == null) {
            val launch = eligible && PendingDeepLink.target.value == null
            write(if (launch) WAITING else DONE)
            return launch
        }
        if (record == DONE || record == WAITING || PendingDeepLink.target.value != null) return false
        val capturedAt = record.substringBefore(':').toLongOrNull()
        val target = DeepLink.parsePath(record.substringAfter(':', ""))
        if (capturedAt != null && isFresh(capturedAt) && target != null) {
            enqueue(target, capturedAt)
        } else {
            cancel()
        }
        return false
    }

    fun receive(callback: String?) {
        if (read() != WAITING) return
        val target = ShareInstall.parseCallback(callback)
        if (target == null || PendingDeepLink.target.value != null) return cancel()
        val capturedAt = now()
        write("$capturedAt:${target.path}")
        enqueue(target, capturedAt)
    }

    private fun isFresh(capturedAt: Long) = now() - capturedAt in 0L..MAX_AGE_MS

    private fun enqueue(target: ShareTarget, capturedAt: Long) {
        PendingDeepLink.set(target, isValid = { isFresh(capturedAt) }, onConsumed = ::cancel)
    }

    fun cancel() = write(DONE)
}
