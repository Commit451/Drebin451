package com.commit451.drebin451.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

private const val MinTextContrast = 4.5f

@Composable
internal fun DrebinAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // TextButton and text fields read their own colors from the theme, not the dialog's content color.
    MaterialTheme(colorScheme = remember(scheme) { scheme.dialogColorScheme() }) {
        AlertDialog(
            onDismissRequest = onDismissRequest,
            title = title,
            text = text,
            confirmButton = confirmButton,
            dismissButton = dismissButton,
        )
    }
}

internal fun ColorScheme.dialogColorScheme(): ColorScheme {
    // Move the tinted dialog surface away from the body text first, leaving room for the accent.
    val container = surfaceContainerHigh.ensureContrast(onSurfaceVariant, MinTextContrast)
    return copy(
        surfaceContainerHigh = container,
        onSurface = onSurface.ensureContrast(container, MinTextContrast),
        primary = primary.ensureContrast(container, MinTextContrast),
        error = error.ensureContrast(container, MinTextContrast),
    )
}
