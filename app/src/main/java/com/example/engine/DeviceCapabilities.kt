package com.example.engine

import android.os.Build

/**
 * Runtime hardware and OS capability probe.
 * Never assumes vendor-specific E-Ink support without explicit runtime verification (Phase 2).
 */
data class DeviceCapabilities(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val apiLevel: Int,
    val isRobolectric: Boolean,
    val supportsFrontBuffer: Boolean,
    val isBigmeDevice: Boolean,
    val isSamsungDevice: Boolean
) {
    companion object {
        fun detect(): DeviceCapabilities {
            val manufacturer = Build.MANUFACTURER ?: "unknown"
            val brand = Build.BRAND ?: "unknown"
            val model = Build.MODEL ?: "unknown"
            val fingerprint = Build.FINGERPRINT ?: ""
            val isRobolectric = fingerprint.equals("robolectric", ignoreCase = true)
            val apiLevel = Build.VERSION.SDK_INT
            val supportsFrontBuffer = apiLevel >= Build.VERSION_CODES.Q && !isRobolectric
            val isBigme = manufacturer.contains("bigme", ignoreCase = true) ||
                brand.contains("bigme", ignoreCase = true)
            val isSamsung = manufacturer.contains("samsung", ignoreCase = true) ||
                brand.contains("samsung", ignoreCase = true)

            return DeviceCapabilities(
                manufacturer = manufacturer,
                brand = brand,
                model = model,
                apiLevel = apiLevel,
                isRobolectric = isRobolectric,
                supportsFrontBuffer = supportsFrontBuffer,
                isBigmeDevice = isBigme,
                isSamsungDevice = isSamsung
            )
        }
    }
}
