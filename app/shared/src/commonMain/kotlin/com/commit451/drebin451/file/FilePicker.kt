package com.commit451.drebin451.file

import androidx.compose.runtime.Composable

/** Opens a single-file picker. Cancellation is silent; [onResult] owns the returned handle. */
@Composable
internal expect fun rememberFilePicker(
    iconsOnly: Boolean = false,
    onError: (String) -> Unit,
    onResult: (PickedFile) -> Unit,
): () -> Unit
