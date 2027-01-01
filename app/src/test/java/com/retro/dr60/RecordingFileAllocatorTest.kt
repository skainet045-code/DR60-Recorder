package com.retro.dr60

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingFileAllocatorTest {
    @Rule
    @JvmField
    val temporaryFolder = TemporaryFolder()

    @Test
    fun allocatesSequentialNamesWithoutOverwritingExistingFiles() {
        val folder = temporaryFolder.newFolder("A")

        val first = RecordingFileAllocator.allocate(folder)
        first.writeText("keep")
        val second = RecordingFileAllocator.allocate(folder)

        assertEquals("DR60_001.wav", first.name)
        assertEquals("DR60_002.wav", second.name)
        assertEquals("keep", first.readText())
        assertTrue(second.exists())
        assertEquals(0L, second.length())
    }

    @Test
    fun foldersHaveIndependentNumberSequences() {
        val folderA = temporaryFolder.newFolder("A")
        val folderD = temporaryFolder.newFolder("D")

        val a = RecordingFileAllocator.allocate(folderA)
        val d = RecordingFileAllocator.allocate(folderD)

        assertEquals("DR60_001.wav", a.name)
        assertEquals("DR60_001.wav", d.name)
        assertTrue(a.canonicalPath != d.canonicalPath)
    }

    @Test
    fun writesFiveSecondsOfWideAudioWithCorrectRateAndRiffSampleCount() {
        val output = File(temporaryFolder.root, "wide-5s.wav")
        val samples = ShortArray(24_000 * 5) { index ->
            (12_000.0 * sin(2.0 * Math.PI * 440.0 * index / 24_000.0)).toInt().toShort()
        }

        val writer = ImaAdpcmWaveWriter(output, 24_000)
        writer.writeSamples(samples, samples.size)
        writer.finish()

        RandomAccessFile(output, "r").use { raf ->
            assertEquals("RIFF", readFourCc(raf))
            raf.seek(24L)
            assertEquals(24_000, readIntLE(raf))
            raf.seek(48L)
            assertEquals(120_000, readIntLE(raf))
            raf.seek(56L)
            assertEquals(output.length() - 60L, readIntLE(raf).toLong())
        }
        assertEquals(61_704L, output.length())
    }

    @Test
    fun adpcmFileSizeEstimateMatchesFiveSecondWideRecording() {
        assertEquals(120_000L, 24_000L * 5L)
        assertEquals(61_704L, WavAdpcmContract.estimatedFileBytes(120_000L))
        assertEquals(60L, WavAdpcmContract.estimatedFileBytes(0L))
    }

    @Test
    fun formatsUnknownMicrophoneSensitivitySentinels() {
        assertEquals(MicrophoneMetadataFormatter.UNKNOWN_TEXT, MicrophoneMetadataFormatter.formatDb(-Float.MAX_VALUE))
        assertEquals(MicrophoneMetadataFormatter.UNKNOWN_TEXT, MicrophoneMetadataFormatter.formatDb(-1000f))
        assertEquals(MicrophoneMetadataFormatter.UNKNOWN_TEXT, MicrophoneMetadataFormatter.formatDb(Float.NaN))
        assertEquals("12.5", MicrophoneMetadataFormatter.formatDb(12.5f))
    }

    @Test
    fun fiveSecondSpAndLpFilesUseTheirSelectedSampleRates() {
        assertWavContract(6_000, 30_000, 15_504L)
        assertWavContract(4_000, 20_000, 10_356L)
    }

    private fun assertWavContract(sampleRate: Int, sampleCount: Int, expectedBytes: Long) {
        val output = File(temporaryFolder.root, "rate-$sampleRate.wav")
        val writer = ImaAdpcmWaveWriter(output, sampleRate)
        writer.writeSamples(ShortArray(sampleCount), sampleCount)
        writer.finish()

        RandomAccessFile(output, "r").use { raf ->
            assertEquals("RIFF", readFourCc(raf))
            raf.seek(24L)
            assertEquals(sampleRate, readIntLE(raf))
            raf.seek(48L)
            assertEquals(sampleCount, readIntLE(raf))
        }
        assertEquals(expectedBytes, output.length())
    }

    @Test
    fun fiveSecondPcmInputConvertsToExactSpLpAndWideOutputSampleCounts() {
        assertDspOutputCount(48_000, 6_000, 240_000, 30_000)
        assertDspOutputCount(48_000, 4_000, 240_000, 20_000)
        assertDspOutputCount(48_000, 24_000, 240_000, 120_000)
    }

    private fun assertDspOutputCount(
        inputRate: Int,
        outputRate: Int,
        inputSampleCount: Int,
        expectedOutputSampleCount: Int
    ) {
        val dsp = Dr60Dsp(inputRate, outputRate, 11_200.0)
        val chunk = ShortArray(2_048)
        var remaining = inputSampleCount
        var outputCount = 0L
        while (remaining > 0) {
            val count = minOf(chunk.size, remaining)
            outputCount += dsp.process(chunk, count).size.toLong()
            remaining -= count
        }
        assertEquals(expectedOutputSampleCount.toLong(), outputCount)
    }

    private fun readFourCc(raf: RandomAccessFile): String {
        val bytes = ByteArray(4)
        raf.readFully(bytes)
        return String(bytes, Charsets.US_ASCII)
    }

    private fun readIntLE(raf: RandomAccessFile): Int {
        val b0 = raf.readUnsignedByte()
        val b1 = raf.readUnsignedByte()
        val b2 = raf.readUnsignedByte()
        val b3 = raf.readUnsignedByte()
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }
}
