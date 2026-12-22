package com.commit451.drebin451.ui

import com.commit451.drebin451.api.HttpException
import com.commit451.drebin451.model.AppSharePreview
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ShareLandingTest {
    @Test
    fun preview_uses_the_share_id_and_distinguishes_revocation_from_retryable_failure() = runTest {
        val preview = AppSharePreview("Example", hasIcon = true)
        assertEquals(SharePreviewState.Ready(preview), loadSharePreview("example") { id ->
            assertEquals("example", id)
            preview
        })
        assertEquals(SharePreviewState.Unavailable, loadSharePreview("old") {
            throw HttpException(HttpStatusCode.NotFound)
        })
        assertEquals(SharePreviewState.Failed, loadSharePreview("example") { error("offline") })
        assertFailsWith<CancellationException> {
            loadSharePreview("example") { throw CancellationException() }
        }
    }
}
