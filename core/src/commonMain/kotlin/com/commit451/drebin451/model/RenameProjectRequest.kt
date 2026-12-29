package com.commit451.drebin451.model

import kotlinx.serialization.Serializable

/** Display name only. Project identity and sharing are never editable through this request. */
@Serializable
data class RenameProjectRequest(val projectName: String)
