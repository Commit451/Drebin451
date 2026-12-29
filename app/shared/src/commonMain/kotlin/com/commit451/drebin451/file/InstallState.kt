package com.commit451.drebin451.file

/**
 * Snapshot of the (single) in-flight transfer. [versionId] identifies which version's button should
 * show progress; [message] carries a success or error message.
 */
data class InstallState(
    val phase: InstallPhase = InstallPhase.Idle,
    val versionId: String = "",
    val message: String = "",
    // Only present while downloading a verified self-update, never during installer handoff.
    val expectedSha256: String? = null,
)
