package com.commit451.drebin451.ui

import com.commit451.drebin451.model.StorageBreakdown
import kotlin.math.roundToInt

data class StorageUsageState(
    val loading: Boolean = true,
    // Drives the pull-to-refresh indicator; distinct from [loading] (the initial full-screen spinner).
    val refreshing: Boolean = false,
    val breakdown: StorageBreakdown? = null,
    val message: String? = null,
)

/** Fraction of [total] represented by [bytes], clamped to 0..1 for progress indicators. */
internal fun storageFraction(bytes: Long, total: Long): Float =
    if (total <= 0 || bytes <= 0) 0f
    else (bytes.toDouble() / total.toDouble()).coerceIn(0.0, 1.0).toFloat()

/** Whole-number percentage of [total] represented by [bytes], clamped to 0..100. */
internal fun storagePercent(bytes: Long, total: Long): Int {
    if (total <= 0 || bytes <= 0) return 0
    return ((bytes.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
}

internal fun versionCountLabel(count: Int): String =
    if (count == 1) "1 version" else "$count versions"
