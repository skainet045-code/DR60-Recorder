package com.retro.dr60

import java.io.File
import java.util.Locale

/** Shared, JVM-testable policies used by the recorder UI. */
internal object RecordingSelectionPolicy {
    fun selectSavedRecording(savedFile: File, activeFolder: String): File? =
        savedFile.takeIf { it.parentFile?.name == activeFolder }
}

internal object RadarDetectionPolicy {
    const val THRESHOLD_UT = 4.5f

    fun isAnomaly(deviationUt: Float): Boolean =
        deviationUt.isFinite() && deviationUt >= THRESHOLD_UT
}

internal class RadarScanState {
    var isScanning: Boolean = false
        private set

    fun start() { isScanning = true }
    fun stop() { isScanning = false }
}

internal object CameraStatusPolicy {
    fun overlay(isCameraActive: Boolean, mode: String, offText: String, activeFormat: String): String =
        if (isCameraActive) String.format(Locale.ROOT, activeFormat, mode) else offText
}
