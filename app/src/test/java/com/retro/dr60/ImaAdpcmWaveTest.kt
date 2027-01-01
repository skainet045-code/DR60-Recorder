package com.retro.dr60

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.sin

class ImaAdpcmWaveTest {
    @Test
    fun fiveSecondFilesKeepTheirDeclaredRateDurationAndBlockSize() {
        val root = Files.createTempDirectory("ghost-hunter-wav-").toFile()
        try {
            listOf(4_000, 6_000, 24_000).forEach { sampleRate ->
                val samples = ShortArray(sampleRate * 5) { index ->
                    (sin(2.0 * PI * 440.0 * index / sampleRate) * 10_000.0).toInt().toShort()
                }
                val file = File(root, "test-$sampleRate.wav")
                val writer = ImaAdpcmWaveWriter(file, sampleRate)
                writer.writeSamples(samples, samples.size)
                writer.finish()

                val metadata = ImaAdpcmWaveReader.readMetadata(file)
                assertEquals("metadata sample rate $sampleRate", sampleRate, metadata.sampleRate)
                assertEquals("metadata duration $sampleRate", samples.size, metadata.sampleCount)

                val decoded = ImaAdpcmWaveReader.decode(file)
                assertEquals("sample rate $sampleRate", sampleRate, decoded.sampleRate)
                assertEquals("sample count $sampleRate", samples.size, decoded.samples.size)

                val expectedBlocks = ceil(samples.size / 257.0).toLong()
                val expectedLength = 60L + expectedBlocks * 132L
                assertEquals("IMA ADPCM block size $sampleRate", expectedLength, file.length())
                assertEquals("RIFF size $sampleRate", expectedLength - 8L, readUInt32LE(file, 4))
                assertEquals("fact sample count $sampleRate", samples.size.toLong(), readUInt32LE(file, 48))
                assertEquals("data size $sampleRate", expectedLength - 60L, readUInt32LE(file, 56))
            }
            assertTrue(File(root, "test-24000.wav").length() > File(root, "test-6000.wav").length() * 3L)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun readUInt32LE(file: File, offset: Long): Long {
        java.io.RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            return (raf.readUnsignedByte().toLong()) or
                (raf.readUnsignedByte().toLong() shl 8) or
                (raf.readUnsignedByte().toLong() shl 16) or
                (raf.readUnsignedByte().toLong() shl 24)
        }
    }
}
