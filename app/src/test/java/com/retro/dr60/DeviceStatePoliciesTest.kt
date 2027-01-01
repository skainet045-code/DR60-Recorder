package com.retro.dr60

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class DeviceStatePoliciesTest {
    @Test
    fun savedRecordingIsSelectedOnlyForItsActiveFolder() {
        val root = Files.createTempDirectory("dr60-selection-").toFile()
        try {
            val folderA = root.resolve("A").apply { mkdirs() }
            val folderD = root.resolve("D").apply { mkdirs() }
            val fileA = folderA.resolve("DR60_001.wav").apply { writeBytes(byteArrayOf(1)) }
            val fileD = folderD.resolve("DR60_001.wav").apply { writeBytes(byteArrayOf(1)) }

            assertEquals(fileA, RecordingSelectionPolicy.selectSavedRecording(fileA, "A"))
            assertNull(RecordingSelectionPolicy.selectSavedRecording(fileD, "A"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun radarScanStateStartsAndStopsAndDetectsMagneticThreshold() {
        val state = RadarScanState()
        assertFalse(state.isScanning)
        state.start()
        assertTrue(state.isScanning)
        assertTrue(RadarDetectionPolicy.isAnomaly(12.10f))
        assertTrue(RadarDetectionPolicy.isAnomaly(4.5f))
        assertFalse(RadarDetectionPolicy.isAnomaly(4.49f))
        assertFalse(RadarDetectionPolicy.isAnomaly(Float.NaN))
        state.stop()
        assertFalse(state.isScanning)
    }

    @Test
    fun cameraOverlayTracksOnAndOffTransitions() {
        val off = "КАМЕРА ВЫКЛ."
        val activeFormat = "КАМЕРА ВКЛ. • %1\$s"
        assertEquals(off, CameraStatusPolicy.overlay(false, "RAW", off, activeFormat))
        assertEquals("КАМЕРА ВКЛ. • MOTION", CameraStatusPolicy.overlay(true, "MOTION", off, activeFormat))
    }
}
