package com.shieldstream.tv.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceProfileTest {
    @Test
    fun nokiaDefaultsToLightweightUiAndSmallerBuffer() {
        assertTrue(DeviceProfile.lightweightUiDefault("Nokia_Streaming_Box_8010"))
        assertTrue(DeviceProfile.lightweightUiDefault("Nokia Streaming Box 8010"))
        assertEquals(40, DeviceProfile.defaultBufferSeconds("Nokia_Streaming_Box_8010"))
        assertEquals(24 * 1024 * 1024, DeviceProfile.imageMemoryCacheBytes("Nokia Streaming Box 8010"))
        assertEquals(150L * 1024 * 1024, DeviceProfile.imageDiskCacheBytes("Nokia Streaming Box 8010"))
    }

    @Test
    fun otherDevicesKeepFullUiAndStandardBuffer() {
        assertFalse(DeviceProfile.lightweightUiDefault("SHIELD Android TV"))
        assertEquals(80, DeviceProfile.defaultBufferSeconds("SHIELD Android TV"))
        assertEquals(64 * 1024 * 1024, DeviceProfile.imageMemoryCacheBytes("SHIELD Android TV"))
        assertEquals(512L * 1024 * 1024, DeviceProfile.imageDiskCacheBytes("SHIELD Android TV"))
    }

    @Test
    fun lowRamGenericBoxesAndHighRamTabletsScaleAppropriately() {
        val generic2GbRam = 2_000L * 1024 * 1024
        assertTrue(DeviceProfile.lightweightUiDefault("Generic_S905Y4_Box", totalRamBytes = generic2GbRam))
        assertEquals(40, DeviceProfile.defaultBufferSeconds("Generic_S905Y4_Box", totalRamBytes = generic2GbRam))
        assertEquals(24 * 1024 * 1024, DeviceProfile.imageMemoryCacheBytes("Generic_S905Y4_Box", totalRamBytes = generic2GbRam))

        assertTrue(DeviceProfile.lightweightUiDefault("Unknown_TV", isLowRamDevice = true))

        val tablet8GbRam = 8_000L * 1024 * 1024
        assertFalse(DeviceProfile.lightweightUiDefault("Pixel Tablet", totalRamBytes = tablet8GbRam))
        assertEquals(96 * 1024 * 1024, DeviceProfile.imageMemoryCacheBytes("Pixel Tablet", totalRamBytes = tablet8GbRam))
    }
}
