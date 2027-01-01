package com.retro.dr60

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SonarRadarMathTest {
    @Test
    fun normalizeBearingWrapsValuesIntoCompassRange() {
        assertEquals(1f, SonarRadarMath.normalizeBearing(361f), 0.001f)
        assertEquals(359f, SonarRadarMath.normalizeBearing(-1f), 0.001f)
    }

    @Test
    fun sweepDetectsBlipsAcrossZeroDegreeBoundary() {
        assertTrue(SonarRadarMath.isSweepOverBlip(359f, 1f, 4f))
        assertTrue(SonarRadarMath.isSweepOverBlip(1f, 359f, 4f))
    }

    @Test
    fun sweepDoesNotDetectBlipsOutsideAngularWindow() {
        assertFalse(SonarRadarMath.isSweepOverBlip(90f, 110f, 5f))
    }

    @Test
    fun contactRadiusScalesWithStrengthAndStaysInsideOuterRing() {
        val weak = SonarRadarMath.radiusForStrength(5f, 100f)
        val stronger = SonarRadarMath.radiusForStrength(10f, 100f)
        val maximum = SonarRadarMath.radiusForStrength(100f, 100f)

        assertEquals(20f, weak, 0.001f)
        assertTrue(stronger > weak)
        assertEquals(88f, maximum, 0.001f)
        assertEquals(0f, SonarRadarMath.radiusForStrength(0f, 100f), 0.001f)
    }
    @Test
    fun onlyConfirmedAnomaliesAtFiveMicroteslaCreateRadarContacts() {
        assertTrue(SonarRadarMath.shouldCreateBlip(active = true, deviation = 5f, hasBearing = true))
        assertFalse(SonarRadarMath.shouldCreateBlip(active = true, deviation = 4.99f, hasBearing = true))
        assertFalse(SonarRadarMath.shouldCreateBlip(active = false, deviation = 12f, hasBearing = true))
        assertFalse(SonarRadarMath.shouldCreateBlip(active = true, deviation = 12f, hasBearing = false))
    }

}
