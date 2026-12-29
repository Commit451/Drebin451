package com.commit451.drebin451.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.commit451.drebin451.api.Api
import com.commit451.drebin451.api.HttpException
import com.commit451.drebin451.model.AppSharePreview
import com.commit451.drebin451.navigation.LocalAppNavigator
import com.commit451.drebin451.navigation.LoginRoute
import com.commit451.drebin451.share.ShareTarget
import com.commit451.drebin451.share.shareInstallActions
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException

internal sealed interface SharePreviewState {
    data object Loading : SharePreviewState
    data class Ready(val preview: AppSharePreview) : SharePreviewState
    data object Unavailable : SharePreviewState
    data object Failed : SharePreviewState
}

internal suspend fun loadSharePreview(
    shareId: String,
    load: suspend (String) -> AppSharePreview = Api::sharePreview,
): SharePreviewState = try {
    SharePreviewState.Ready(load(shareId))
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Throwable) {
    if ((failure as? HttpException)?.statusCode == HttpStatusCode.NotFound) {
        SharePreviewState.Unavailable
    } else {
        SharePreviewState.Failed
    }
}

@Composable
internal fun ShareLandingScreen(target: ShareTarget) {
    var state by remember(target) { mutableStateOf<SharePreviewState>(SharePreviewState.Loading) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(target, retry) {
        state = SharePreviewState.Loading
        state = loadSharePreview(target.shareId)
    }

    Column(
        Modifier.fillMaxSize().background(drebinGradientBrush()).safeContentPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        DrebinGradientCard(Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DrebinLogo(Modifier.size(32.dp), contentDescription = null)
                    Text("Drebin451", style = MaterialTheme.typography.titleLarge)
                }
                when (val result = state) {
                    SharePreviewState.Loading -> CircularProgressIndicator()
                    SharePreviewState.Unavailable -> Text(
                        "This link is no longer available. Ask the person who shared it for a new link."
                    )
                    SharePreviewState.Failed -> {
                        Text("Couldn’t load the shared project. Check your connection and try again.")
                        OutlinedButton(onClick = { retry++ }) { Text("Try again") }
                    }
                    is SharePreviewState.Ready -> ShareInvitation(target, result.preview)
                }
            }
        }
    }
}

@Composable
private fun ShareInvitation(target: ShareTarget, preview: AppSharePreview) {
    val navigator = LocalAppNavigator.current
    val install = remember(target) { shareInstallActions(target.path) }
    var saved by remember(target) { mutableStateOf<Boolean?>(null) }
    val action = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        AppIcon(if (preview.hasIcon) Api.shareIconUrl(target.shareId) else "", null, size = 64.dp)
        SelectionContainer(Modifier.weight(1f)) {
            Text(
                preview.label.ifBlank { "Shared project" }, style = MaterialTheme.typography.headlineMedium,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    val item = if (target is ShareTarget.Release) "release" else "project"
    Text("Sign in or create an account to view this shared $item in your browser or on Android.")
    Button(onClick = { navigator.push(LoginRoute()) }, modifier = action) {
        Text("Sign in on the web")
    }
    if (install != null) {
        OutlinedButton(onClick = { saved = install.download() }, modifier = action) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(20.dp))
            Text("Download Drebin451 APK", Modifier.padding(start = 8.dp))
        }
        if (saved != null) {
            Text(
                if (saved == true) "Install and open Drebin451 on this phone, then sign in. " +
                    "If the $item doesn’t open, return here and tap Open in Drebin451."
                else "After installing, reopen the original link on your Android device to continue.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        install.open?.let { open ->
            TextButton(onClick = open, modifier = action) { Text("Open in Drebin451") }
        }
    }
}
