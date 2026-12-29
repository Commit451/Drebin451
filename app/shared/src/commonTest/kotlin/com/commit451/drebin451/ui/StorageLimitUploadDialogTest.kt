package com.commit451.drebin451.ui

import com.commit451.drebin451.api.HttpException
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StorageLimitUploadDialogTest {

    @Test
    fun uploadStorageLimitDialogMessage_returnsFriendlyMessageForPaymentRequiredUploadFailure() {
        val error = HttpException(
            statusCode = HttpStatusCode.PaymentRequired,
            message = "Storage limit exceeded, please update your plan to continue uploading",
        )

        assertEquals(
            "There isn't enough storage for these files. Remove older releases or upgrade your plan, then try again.",
            uploadStorageLimitDialogMessage(error),
        )
    }

    @Test
    fun uploadStorageLimitDialogMessage_returnsFriendlyMessageForWrappedPaymentRequiredUploadFailure() {
        val error = IllegalStateException(
            "Upload failed",
            HttpException(statusCode = HttpStatusCode.PaymentRequired),
        )

        assertEquals(
            "There isn't enough storage for these files. Remove older releases or upgrade your plan, then try again.",
            uploadStorageLimitDialogMessage(error),
        )
    }

    @Test
    fun uploadStorageLimitDialogMessage_ignoresOtherUploadFailures() {
        val error = HttpException(
            statusCode = HttpStatusCode.BadRequest,
            message = "Invalid filename",
        )

        assertNull(uploadStorageLimitDialogMessage(error))
    }
}
