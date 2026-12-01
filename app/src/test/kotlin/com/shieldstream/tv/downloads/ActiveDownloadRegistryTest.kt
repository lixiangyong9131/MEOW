package com.shieldstream.tv.downloads

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import okhttp3.Call
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveDownloadRegistryTest {

    @Test
    fun `cancelling id immediately cancels in-flight calls and resets on re-enqueue`() {
        val id = "tv:test:1:1"
        ActiveDownloadRegistry.clearCancelled(id)
        assertFalse(ActiveDownloadRegistry.isCancelled(id))

        val call = mockk<Call>(relaxed = true)
        ActiveDownloadRegistry.executeCall(id, call) {
            ActiveDownloadRegistry.markCancelled(id)
            assertTrue(ActiveDownloadRegistry.isCancelled(id))
            verify(exactly = 1) { call.cancel() }
        }

        val lateCall = mockk<Call>(relaxed = true)
        ActiveDownloadRegistry.executeCall(id, lateCall) {
            verify(exactly = 1) { lateCall.cancel() }
        }

        ActiveDownloadRegistry.clearCancelled(id)
        assertFalse(ActiveDownloadRegistry.isCancelled(id))
    }
}
