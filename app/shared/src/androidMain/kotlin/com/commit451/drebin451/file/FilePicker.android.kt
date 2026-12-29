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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun rememberFilePicker(
    iconsOnly: Boolean,
    onError: (String) -> Unit,
    onResult: (PickedFile) -> Unit,
): () -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val scope = rememberCoroutineScope()
    val result = rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            // Cloud-backed document providers may block even when reading just the metadata.
            val file = try {
                withContext(Dispatchers.IO) { resolver.selectedFile(uri) }
            } catch (_: Exception) {
                ensureActive()
                onError("Couldn't open that file. Try choosing it again.")
                return@launch
            }
            initializeFileUpload(resolver)
            result.value(file)
        }
    }
    return {
        try {
            launcher.launch(if (iconsOnly) arrayOf("image/png", "image/jpeg") else arrayOf("*/*"))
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
    // Unknown sizes use chunked upload. Don't read the document twice or guess an APK extension.
    val fileName = name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')
    return PickedFile(fileName.orEmpty(), size, uri.toString())
}
