package com.shieldstream.tv.model

object DeviceProfile {
    private const val NOKIA_8010 = "Nokia_Streaming_Box_8010"
    private const val CONSTRAINED_RAM_BYTES = 2_600L * 1024 * 1024
    private const val HIGH_RAM_BYTES = 7_500L * 1024 * 1024

    fun isLowPowerBox(
        model: String,
        totalRamBytes: Long? = null,
        isLowRamDevice: Boolean = false,
    ): Boolean =
        isLowRamDevice ||
            model.replace(' ', '_').equals(NOKIA_8010, ignoreCase = true) ||
            (totalRamBytes != null && totalRamBytes in 1..CONSTRAINED_RAM_BYTES)

    fun lightweightUiDefault(
        model: String,
        totalRamBytes: Long? = null,
        isLowRamDevice: Boolean = false,
    ): Boolean = isLowPowerBox(model, totalRamBytes, isLowRamDevice)

    fun defaultBufferSeconds(
        model: String,
        totalRamBytes: Long? = null,
        isLowRamDevice: Boolean = false,
    ): Int = if (isLowPowerBox(model, totalRamBytes, isLowRamDevice)) 40 else 80

    fun imageMemoryCacheBytes(
        model: String,
        totalRamBytes: Long? = null,
        isLowRamDevice: Boolean = false,
    ): Int = when {
        isLowPowerBox(model, totalRamBytes, isLowRamDevice) -> 24 * 1024 * 1024
        totalRamBytes != null && totalRamBytes >= HIGH_RAM_BYTES -> 96 * 1024 * 1024
        else -> 64 * 1024 * 1024
    }

    fun imageDiskCacheBytes(
        model: String,
        totalRamBytes: Long? = null,
        isLowRamDevice: Boolean = false,
    ): Long =
        (if (isLowPowerBox(model, totalRamBytes, isLowRamDevice)) 150L else 512L) * 1024 * 1024
}
