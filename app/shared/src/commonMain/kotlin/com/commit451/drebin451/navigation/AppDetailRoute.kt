package com.commit451.drebin451.navigation

import com.commit451.drebin451.model.App
import com.commit451.drebin451.share.SelfUpdate
import kotlinx.serialization.Serializable

@Serializable
internal data class AppDetailRoute(
    val app: App,
    val selfUpdate: SelfUpdate? = null,
) : AppRoute
