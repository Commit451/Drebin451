package com.commit451.drebin451.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Whether pull-to-refresh gestures are available on this platform (Android: yes, web: no). */
internal expect fun isPullToRefreshSupported(): Boolean

/**
 * Pull-to-refresh wrapper for scrollable screens. Android wraps [content] in a [PullToRefreshBox];
 * web renders [content] directly so the gesture is unavailable there.
 */
@Composable
internal fun AppPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (isPullToRefreshSupported()) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = modifier,
        ) {
            content()
        }
    } else {
        Box(modifier) {
            content()
        }
    }
}
