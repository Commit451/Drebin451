package com.commit451.drebin451.storage

data class StoredObjectInfo(
    val path: String,
    val sizeBytes: Long,
    val modifiedSeconds: Long? = null,
)
