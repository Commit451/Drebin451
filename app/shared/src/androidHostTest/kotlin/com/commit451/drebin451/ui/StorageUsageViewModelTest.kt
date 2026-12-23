package com.commit451.drebin451.ui

import androidx.lifecycle.viewModelScope
import com.commit451.drebin451.model.StorageBreakdown
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class StorageUsageViewModelTest {
    @Test
    fun successfulRetryClearsPendingRefresh() = retryDuringRefresh(StorageBreakdown(usedBytes = 100))

    @Test
    fun failedRetryClearsPendingRefresh() = retryDuringRefresh(null)

    private fun retryDuringRefresh(retryResult: StorageBreakdown?) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        var fetch: suspend () -> StorageBreakdown = { error("Initial load failed") }
        val vm = StorageUsageViewModel { fetch() }
        try {
            assertEquals("Initial load failed", vm.state.value.message)
            vm.messageShown()

            val refresh = CompletableDeferred<StorageBreakdown>()
            fetch = { refresh.await() }
            vm.refresh()
            assertTrue(vm.state.value.refreshing)

            // The error screen still offers Try again while the refresh is in flight.
            fetch = { retryResult ?: error("Retry failed") }
            vm.load()
            refresh.complete(StorageBreakdown(usedBytes = 42))

            val state = vm.state.value
            assertFalse(state.refreshing)
            assertFalse(state.loading)
            assertEquals(retryResult, state.breakdown)
            assertEquals(if (retryResult == null) "Retry failed" else null, state.message)
        } finally {
            vm.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
