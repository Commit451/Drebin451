package com.commit451.drebin451.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.appinfo.LocalAppBuildInfo
import com.commit451.drebin451.file.ApkInstaller
import com.commit451.drebin451.file.InstallPhase
import com.commit451.drebin451.file.InstallState
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.PaginatedResponse
import com.commit451.drebin451.share.SelfUpdate
import kotlin.coroutines.cancellation.CancellationException

/** Reuse the detail screen's first page. Newer main builds may have pushed the tag off it. */
internal suspend fun SelfUpdate.findBuild(
    state: AppDetailState,
    installedCode: Int,
    nextPage: suspend (String) -> PaginatedResponse<AppVersion>,
): AppVersion? {
    selectBuild(state.app, state.versions, installedCode)?.let { return it }
    val visited = mutableSetOf<String>()
    var token = state.nextPageToken
    while (token != null && visited.add(token)) {
        val page = nextPage(token)
        selectBuild(state.app, page.items, installedCode)?.let { return it }
        token = page.nextPageToken
    }
    return null
}

@Composable
internal fun SelfUpdateEffect(
    update: SelfUpdate,
    state: AppDetailState,
    installer: ApkInstaller,
    notify: (String) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val installedCode = LocalAppBuildInfo.current.versionCode
    val saver = Saver<SelfUpdateAttempt, String>(
        save = { it.save(installer.state) },
        restore = { SelfUpdateAttempt(update, installedCode, it) },
    )
    val attempt = rememberSaveable(update, installedCode, saver = saver) {
        SelfUpdateAttempt(update, installedCode)
    }
    LaunchedEffect(attempt, state.loading, state.refreshing, state.successfulRefreshes) {
        attempt.onListing(state, lifecycle, installer::install, notify) {
            Api.appVersions(state.app.id, pageToken = it)
        }
    }
}

internal class SelfUpdateAttempt(
    private val update: SelfUpdate,
    private val installedCode: Int,
    saved: String? = null,
) {
    private enum class Step { Pending, AwaitRefresh, Interrupted, Consumed }
    private var step = saved?.let(Step::valueOf) ?: Step.Pending
    private var lastRefresh: Int? = null

    // Read the live state at save time: a download dies with the composition, but Settings
    // owns its pending request and the package installer must never be launched twice.
    fun save(install: InstallState): String =
        if (step == Step.Consumed && install.phase == InstallPhase.Downloading &&
            install.expectedSha256 == update.sha256
        ) Step.Interrupted.name else step.name

    suspend fun onListing(
        state: AppDetailState,
        lifecycle: Lifecycle,
        install: (AppVersion, String) -> Unit,
        notify: (String) -> Unit,
        nextPage: suspend (String) -> PaginatedResponse<AppVersion>,
    ) {
        if (step == Step.Consumed) return
        if (step == Step.Interrupted) {
            step = Step.AwaitRefresh
            notify("Update download interrupted. Pull to refresh to try again.")
        }
        // Establish a new baseline on restore. Only a subsequent successful pull re-arms the lookup.
        if (lastRefresh != null && lastRefresh != state.successfulRefreshes) step = Step.Pending
        lastRefresh = state.successfulRefreshes
        if (state.loading || state.refreshing || step != Step.Pending) return
        val build = try {
            update.findBuild(state, installedCode, nextPage)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        lifecycle.withResumed {
            if (build == null) {
                step = Step.AwaitRefresh
                notify("Couldn't find Drebin451 ${update.version}. Pull to refresh to try again.")
            } else {
                step = Step.Consumed
                install(build, update.sha256)
            }
        }
    }
}
