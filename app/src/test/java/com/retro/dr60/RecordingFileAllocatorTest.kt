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

        ImaAdpcmWaveWriter(output, 24_000).use { writer ->
            writer.writeSamples(samples, samples.size)
            writer.finish()
        }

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
