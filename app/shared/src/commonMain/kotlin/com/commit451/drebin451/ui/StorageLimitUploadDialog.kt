package com.commit451.drebin451.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.commit451.drebin451.api.HttpException
import io.ktor.http.HttpStatusCode

private const val UploadStorageLimitDialogMessage =
    "There isn't enough storage for these files. " +
            "Remove older releases or upgrade your plan, then try again."

internal fun uploadStorageLimitDialogMessage(t: Throwable): String? =
    if (t.paymentRequiredHttpException() != null) UploadStorageLimitDialogMessage else null

private fun Throwable.paymentRequiredHttpException(): HttpException? {
    var current: Throwable? = this
    while (current != null) {
        if (current is HttpException && current.statusCode == HttpStatusCode.PaymentRequired) {
            return current
        }
        current = current.cause?.takeIf { it !== current }
    }
    return null
}

@Composable
internal fun StorageLimitUploadDialog(
    message: String,
    onUpgrade: () -> Unit,
    onDismiss: () -> Unit,
) {
    DrebinAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Storage limit reached") },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onUpgrade) { Text("Upgrade storage") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Not now") }
        },
    )
}
