package com.retro.dr60

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpticalPixelProcessorTest {
    @Test
    fun lowLightBoostLiftsDarkValuesAndClampsBrightValues() {
        val dark = OpticalPixelProcessor.boostLuma(32)
        val middle = OpticalPixelProcessor.boostLuma(128)
        val bright = OpticalPixelProcessor.boostLuma(255)

        assertTrue("dark pixels should become easier to distinguish", dark > 32)
        assertTrue(middle > dark)
        assertEquals(255, bright)
        assertTrue(bright in 0..255)
    }

    @Test
    fun lowLightBoostIsMonotonicAndNeverExceedsByteRange() {
        val values = listOf(0, 16, 48, 96, 160, 220, 255)
            .map(OpticalPixelProcessor::boostLuma)

        assertEquals(values.sorted(), values)
        assertTrue(values.all { it in 0..255 })
    }

    @Test
    fun motionDifferenceDoesNotMarkTheFirstFrameOrSmallChanges() {
        assertEquals(0, OpticalPixelProcessor.motionIntensity(220, null))
        assertEquals(0, OpticalPixelProcessor.motionIntensity(114, 100, threshold = 14))
        assertEquals(0, OpticalPixelProcessor.motionIntensity(100, 113, threshold = 14))
    }

    @Test
    fun motionDifferenceStrengthGrowsWithActualPixelChange() {
        val small = OpticalPixelProcessor.motionIntensity(140, 100, threshold = 14)
        val large = OpticalPixelProcessor.motionIntensity(220, 100, threshold = 14)

        assertTrue(small > 0)
        assertTrue(large > small)
        assertEquals(255, OpticalPixelProcessor.motionIntensity(255, 0, threshold = 14))
    }
}
