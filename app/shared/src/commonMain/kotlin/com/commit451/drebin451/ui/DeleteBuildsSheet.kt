package com.commit451.drebin451.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.util.formatDateTime
import kotlin.coroutines.cancellation.CancellationException

/** The dialog and the delete request use the same snapshot, even if another build lands meanwhile. */
internal class BuildDeletionConfirmation(
    val versions: List<AppVersion>,
    val title: String = if (versions.size == 1) "Delete build?" else "Delete builds?",
    val description: String = if (versions.size == 1) {
        "This permanently deletes this build."
    } else {
        "This permanently deletes these ${versions.size} builds."
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeleteBuildsSheet(
    appName: String,
    loadOptions: suspend () -> BuildDeletionOptions,
    onSelect: (BuildDeletionConfirmation) -> Unit,
    onDismiss: () -> Unit,
    onUnavailable: (String) -> Unit,
) {
    var options by remember { mutableStateOf<BuildDeletionOptions?>(null) }
    LaunchedEffect(Unit) {
        val loaded = try {
            loadOptions()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            onUnavailable("Couldn't load all builds. Try again.")
            return@LaunchedEffect
        }
        if (loaded.all.isEmpty()) onUnavailable("No builds to delete.") else options = loaded
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Text(
                "Delete builds",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            val builds = options
            val latest = builds?.latest
            if (latest == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            } else {
                val colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                val allCount = buildCount(builds.all.size)
                ListItem(
                    supportingContent = { Text("Remove $allCount and keep the project.") },
                    colors = colors,
                    onClick = {
                        onSelect(
                            BuildDeletionConfirmation(
                                versions = builds.all,
                                title = "Delete all builds?",
                                description = "This permanently deletes $allCount from \"$appName\". " +
                                    "The project itself will stay.",
                            )
                        )
                    },
                ) { Text("Delete all") }
                val hasOtherBuilds = builds.allButLatest.isNotEmpty()
                val keep = releaseTitle(latest)
                ListItem(
                    enabled = hasOtherBuilds,
                    supportingContent = {
                        Text(if (hasOtherBuilds) "Keep $keep." else "There's only one build.")
                    },
                    colors = colors,
                    onClick = {
                        val count = buildCount(builds.allButLatest.size)
                        onSelect(
                            BuildDeletionConfirmation(
                                versions = builds.allButLatest,
                                title = "Delete all but the latest build?",
                                description = "This permanently deletes $count from \"$appName\". " +
                                    "Only $keep, uploaded ${formatDateTime(latest.createdAt)}, " +
                                    "will remain.",
                            )
                        )
                    },
                ) { Text("Delete all but latest") }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End).padding(end = 8.dp)) {
                Text("Cancel")
            }
        }
    }
}

private fun buildCount(count: Int) = if (count == 1) "1 build" else "$count builds"
