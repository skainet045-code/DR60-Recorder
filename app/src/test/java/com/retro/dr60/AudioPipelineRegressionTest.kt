package com.retro.dr60

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.ceil

class AudioPipelineRegressionTest {
    @Test
    fun microphoneSentinelValuesArePresentedAsNotReported() {
        assertEquals("N/A (Not reported)", HardwareValueFormatter.formatDb(-Float.MAX_VALUE))
        assertEquals("N/A (Not reported)", HardwareValueFormatter.formatDb(Float.NEGATIVE_INFINITY))
        assertEquals("N/A (Not reported)", HardwareValueFormatter.formatDb(-1000f))
        assertEquals("N/A (Not reported)", HardwareValueFormatter.formatDb(Float.NaN))
        assertEquals("-42.5", HardwareValueFormatter.formatDb(-42.5f))
    }

    @Test
    fun dspProducesFiveSecondsAtTheSelectedOutputRateForEveryMode() {
        val modes = listOf(6000, 4000, 24000)
        modes.forEach { outputRate ->
            val dsp = Dr60Dsp(inputRate = 48000, outputRate = outputRate)
            val heterodyne = if (outputRate == 24000) WideSpectrumHeterodyne(48000) else null
            val input = ShortArray(1024) { (it % 200 - 100).toShort() }
            var produced = 0
            repeat(ceil(48000.0 * 5.0 / input.size).toInt()) { block ->
                val remaining = 48000 * 5 - block * input.size
                if (remaining > 0) {
                    val count = minOf(input.size, remaining)
                    val captureBlock = heterodyne?.process(input, count) ?: input
                    produced += dsp.process(captureBlock, count).size
                }
            }
            assertEquals("output rate $outputRate", outputRate * 5, produced)
        }
    }

    @Test
    fun wavHeaderAndFileLengthMatchFiveSecondSpLpAndWideRecordings() {
        val root = createTempDir(prefix = "gh-wav-regression-")
        try {
            listOf(6000, 4000, 24000).forEach { sampleRate ->
                val sampleCount = sampleRate * 5
                val file = File(root, "rate-$sampleRate.wav")
                ImaAdpcmWaveWriter(file, sampleRate).useWriter { writer ->
                    val block = ShortArray(1024) { (it % 300 - 150).toShort() }
                    var remaining = sampleCount
                    while (remaining > 0) {
                        val count = minOf(block.size, remaining)
                        writer.writeSamples(block, count)
                        remaining -= count
                    }
                }
                val blocks = ceil(sampleCount.toDouble() / 257.0).toLong()
                val expectedLength = 60L + blocks * 132L
                assertEquals("file length at $sampleRate Hz", expectedLength, file.length())
                RandomAccessFile(file, "r").use { raf ->
                    raf.seek(24)
                    assertEquals(sampleRate, readIntLE(raf))
                    raf.seek(48)
                    assertEquals(sampleCount, readIntLE(raf))
                    raf.seek(56)
                    assertEquals((expectedLength - 60L).toInt(), readIntLE(raf))
                }
                val decoded = ImaAdpcmWaveReader.decode(file)
                assertEquals(sampleRate, decoded.sampleRate)
                assertEquals(sampleCount, decoded.samples.size)
                assertTrue(decoded.samples.isNotEmpty())
            }
        } finally {
            root.deleteRecursively()
        }
    }

    private inline fun ImaAdpcmWaveWriter.useWriter(block: (ImaAdpcmWaveWriter) -> Unit) {
        try {
            block(this)
            finish()
        } finally {
            close()
        }
    }

    private fun readIntLE(raf: RandomAccessFile): Int {
        val b0 = raf.readUnsignedByte()
        val b1 = raf.readUnsignedByte()
        val b2 = raf.readUnsignedByte()
        val b3 = raf.readUnsignedByte()
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }
}
