package com.commit451.drebin451.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.commit451.drebin451.file.FileDownloader
import com.commit451.drebin451.file.download
import com.commit451.drebin451.model.AppVersion
import com.commit451.drebin451.model.ReleaseFile

@Composable
internal fun FileLabel(name: String, sizeBytes: Long, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(name, style = MaterialTheme.typography.bodyMedium)
        Text(
            if (sizeBytes < 0) "Size unknown" else formatSize(sizeBytes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Same actions in project history and at a direct release link. Only detail can remove a file. */
@Composable
internal fun ReleaseFiles(
    release: AppVersion,
    downloader: FileDownloader,
    editing: Boolean = false,
    onRemove: ((ReleaseFile) -> Unit)? = null,
) {
    val active = downloader.active
    val enabled = !editing && active == null
    val archive = release.download()
    OutlinedButton(
        onClick = { if (active == archive) downloader.cancel() else downloader.start(archive) },
        enabled = active == archive || enabled,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (active == archive) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text("Cancel download", Modifier.padding(start = 8.dp))
        } else {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Download all (ZIP)", Modifier.padding(start = 8.dp))
        }
    }
    release.files.forEachIndexed { index, file ->
        if (index > 0) HorizontalDivider()
        val download = release.download(file)
        val install = downloader.installAction(download)
        ReleaseFileRow(file, wrapActions = install != null && active != download) {
            if (active == download) {
                TextButton(onClick = downloader::cancel) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Cancel", Modifier.padding(start = 6.dp))
                }
            } else {
                TextButton(
                    onClick = { downloader.start(download) },
                    enabled = enabled,
                    modifier = Modifier.semantics { contentDescription = "${downloader.actionLabel} ${file.fileName}" },
                ) {
                    Text(downloader.actionLabel)
                }
                if (install != null) {
                    Button(
                        onClick = install,
                        enabled = enabled,
                        modifier = Modifier.semantics { contentDescription = "Install ${file.fileName}" },
                    ) { Text("Install") }
                }
            }
            if (onRemove != null && release.files.size > 1) {
                IconButton(onClick = { onRemove(file) }, enabled = enabled) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove ${file.fileName}")
                }
            }
        }
    }
}

@Composable
private fun ReleaseFileRow(file: ReleaseFile, wrapActions: Boolean, actions: @Composable RowScope.() -> Unit) {
    val modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    val spacing = Arrangement.spacedBy(4.dp)
    if (wrapActions) {
        // Move the buttons together below long filenames instead of squeezing the name on phones.
        FlowRow(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            FileLabel(file.fileName, file.fileSizeBytes)
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = spacing, verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    } else {
        Row(modifier, horizontalArrangement = spacing, verticalAlignment = Alignment.CenterVertically) {
            FileLabel(file.fileName, file.fileSizeBytes, Modifier.weight(1f))
            actions()
        }
    }
}
