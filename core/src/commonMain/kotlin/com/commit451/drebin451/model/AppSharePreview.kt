package com.commit451.drebin451.model

import kotlinx.serialization.Serializable

/** Public, read-only view. App.imageUrl contains the owner's stable ID, so never return it here. */
@Serializable
data class AppSharePreview(val label: String, val hasIcon: Boolean)
