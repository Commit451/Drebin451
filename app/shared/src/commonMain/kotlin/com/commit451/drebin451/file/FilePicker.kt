package com.commit451.drebin451.file

import androidx.compose.runtime.Composable

/** Pick one icon or any number of release files. [onResult] owns the nonempty selection. */
@Composable
internal expect fun rememberFilePicker(
    iconsOnly: Boolean = false,
    onError: (String) -> Unit,
    onResult: (List<PickedFile>) -> Unit,
): () -> Unit
