package com.commit451.drebin451.file

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.commit451.drebin451.model.BuildFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberFilePicker(
    iconsOnly: Boolean,
    onError: (String) -> Unit,
    onResult: (List<PickedFile>) -> Unit,
): () -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val scope = rememberCoroutineScope()
    val result = rememberUpdatedState(onResult)
    val error = rememberUpdatedState(onError)

    fun receive(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size > BuildFiles.MAX_FILES) {
            error.value("Choose up to ${BuildFiles.MAX_FILES} files per release.")
            return
        }
        scope.launch {
            // Cloud-backed document providers may block even when reading just the metadata.
            val files = try {
                withContext(Dispatchers.IO) {
                    uris.map { uri -> ensureActive(); resolver.selectedFile(uri) }
                }
            } catch (_: Exception) {
                ensureActive()
                error.value("Couldn't open the selection. Try choosing the files again.")
                return@launch
            }
            initializeFileUpload(resolver)
            result.value(files)
        }
    }

    val picker: () -> Unit = if (iconsOnly) {
        val icon = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { receive(listOf(it)) }
        }
        ({ icon.launch(arrayOf("image/png", "image/jpeg")) })
    } else {
        val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::receive)
        ({ files.launch(arrayOf("*/*")) })
    }
    return {
        try {
            picker()
        } catch (_: Exception) {
            onError("Couldn't open the file picker.")
        }
    }
}

private fun ContentResolver.selectedFile(uri: Uri): PickedFile {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    var name: String? = null
    var size = -1L
    query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst()) {
            val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0) name = it.getString(nameIndex)
            val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
            if (sizeIndex >= 0 && !it.isNull(sizeIndex)) size = it.getLong(sizeIndex)
        }
    }
    // Unknown sizes use chunked upload. Don't read the document twice.
    val fileName = name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')
    return PickedFile(fileName.orEmpty(), size, uri.toString())
}
