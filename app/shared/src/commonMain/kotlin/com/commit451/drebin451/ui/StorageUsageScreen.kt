package com.commit451.drebin451.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.commit451.drebin451.model.AppStorageUsage
import com.commit451.drebin451.model.StorageBreakdown
import com.commit451.drebin451.model.accountedBytes
import com.commit451.drebin451.model.hasCounterMismatch
import com.commit451.drebin451.navigation.AppDetailRoute
import com.commit451.drebin451.navigation.LocalAppNavigator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StorageUsageScreen() {
    val navigator = LocalAppNavigator.current
    val vm: StorageUsageViewModel = viewModel { StorageUsageViewModel() }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            vm.messageShown()
        }
    }

    DrebinGradientScaffold(
        topBar = {
            TopAppBar(
                title = { AppBarTitleText("Storage usage") },
                navigationIcon = {
                    IconButton(onClick = { navigator.pop() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { vm.refresh() },
                        enabled = !state.loading && !state.refreshing,
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh storage usage")
                    }
                },
                colors = DrebinTopAppBarColors(),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val horizontalMargin = ContentLayout.horizontalMargin(maxWidth)
            if (state.loading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            } else {
                val breakdown = state.breakdown
                AppPullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = { vm.refresh() },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (breakdown == null) {
                        LoadFailed(onRetry = { vm.load() })
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                horizontal = horizontalMargin,
                                vertical = 16.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item(key = "summary") {
                                StorageSummaryCard(breakdown)
                            }
                            val showShares = !breakdown.hasCounterMismatch()
                            if (!showShares) {
                                item(key = "counter-mismatch") {
                                    CounterMismatchCard(breakdown)
                                }
                            }
                            if (breakdown.apps.isEmpty() && breakdown.unaccountedBytes <= 0) {
                                item(key = "empty") {
                                    EmptyStorage()
                                }
                            } else {
                                if (breakdown.apps.isNotEmpty()) {
                                    item(key = "apps-header") {
                                        SectionHeader("Apps")
                                    }
                                    items(
                                        breakdown.apps,
                                        key = { usage -> usage.app.id },
                                    ) { usage ->
                                        AppUsageCard(
                                            usage = usage,
                                            usedBytes = breakdown.usedBytes,
                                            showShare = showShares,
                                            onClick = { navigator.push(AppDetailRoute(usage.app)) },
                                        )
                                    }
                                }
                                if (breakdown.unaccountedBytes > 0) {
                                    item(key = "unaccounted") {
                                        UnaccountedUsageCard(breakdown.unaccountedBytes)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageSummaryCard(breakdown: StorageBreakdown) {
    val progress = storageFraction(breakdown.usedBytes, breakdown.limitBytes)
    val remainingBytes = (breakdown.limitBytes - breakdown.usedBytes).coerceAtLeast(0)
    DrebinGradientCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "${formatSize(breakdown.usedBytes)} of ${formatSize(breakdown.limitBytes)} used",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "${formatSize(remainingBytes)} remaining",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CounterMismatchCard(breakdown: StorageBreakdown) {
    DrebinGradientCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Usage totals don't match", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Your apps add up to ${formatSize(breakdown.accountedBytes())}, but your account total is " +
                    "${formatSize(breakdown.usedBytes)}. Percentages are hidden until the figures agree.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun AppUsageCard(
    usage: AppStorageUsage,
    usedBytes: Long,
    showShare: Boolean,
    onClick: () -> Unit,
) {
    val label = usage.app.label.ifBlank { usage.app.applicationId }
    val details = buildList {
        add(versionCountLabel(usage.versionCount))
        if (usage.appMissing) add("App record missing")
        if (showShare) add("${storagePercent(usage.bytes, usedBytes)}% of usage")
    }.joinToString(" • ")
    val progress = storageFraction(usage.bytes, usedBytes)
    DrebinGradientCard(
        modifier = Modifier.fillMaxWidth(),
        // Rows without a parent app document have no detail screen to open.
        onClick = if (usage.appMissing) null else onClick,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(
                    imageUrl = usage.app.imageUrl,
                    contentDescription = null,
                    size = 40.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    formatSize(usage.bytes),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            if (showShare) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun UnaccountedUsageCard(bytes: Long) {
    DrebinGradientCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Other usage", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Counted toward your quota but not tied to a current app",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(formatSize(bytes), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun EmptyStorage() {
    DrebinGradientCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("No uploads yet", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Uploaded APKs will show up here with their storage usage.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LoadFailed(onRetry: () -> Unit) {
    // Scrollable so the pull-to-refresh gesture still registers on error.
    Box(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Couldn't load storage usage", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onRetry) { Text("Try again") }
        }
    }
}
