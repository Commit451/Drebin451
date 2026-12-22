package com.commit451.drebin451.navigation

import com.commit451.drebin451.share.ShareTarget
import kotlinx.serialization.Serializable

@Serializable
internal data class ShareLandingRoute(val target: ShareTarget) : AppRoute
