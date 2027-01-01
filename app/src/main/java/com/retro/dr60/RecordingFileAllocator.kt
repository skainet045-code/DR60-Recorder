package com.retro.dr60

import java.io.File

/**
 * Allocates recording names without replacing existing data.
 * The O_EXCL-style createNewFile call is the reservation point and is atomic.
 */
internal object RecordingFileAllocator {
    fun allocate(directory: File): File {
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Cannot create recording folder: $directory")
        }
        if (!directory.isDirectory) {
            throw IllegalStateException("Recording path is not a directory: $directory")
        }

        val pattern = Regex("^DR60_([0-9]+)[.]wav$", RegexOption.IGNORE_CASE)
        var highest = directory.listFiles()
            ?.asSequence()
            ?.filter { it.isFile }
            ?.mapNotNull { pattern.matchEntire(it.name)?.groupValues?.getOrNull(1)?.toIntOrNull() }
            ?.maxOrNull() ?: 0

        while (highest < Int.MAX_VALUE) {
            highest++
            val candidate = File(directory, "DR60_" + highest.toString().padStart(3, '0') + ".wav")
            if (candidate.createNewFile()) return candidate
            // Another writer may have reserved this number after listFiles().
        }
        throw IllegalStateException("Recording number space exhausted in $directory")
    }
}

internal object WavAdpcmContract {
    const val HEADER_BYTES = 60L
    const val BLOCK_ALIGN = 132L
    const val SAMPLES_PER_BLOCK = 257L

    fun estimatedFileBytes(sampleCount: Long): Long {
        require(sampleCount >= 0L) { "sampleCount must not be negative" }
        if (sampleCount == 0L) return HEADER_BYTES
        val blocks = (sampleCount + SAMPLES_PER_BLOCK - 1L) / SAMPLES_PER_BLOCK
        return HEADER_BYTES + blocks * BLOCK_ALIGN
    }
}

internal object MicrophoneMetadataFormatter {
    const val UNKNOWN_TEXT = "Unknown / Not reported by hardware"

    fun formatDb(value: Float): String {
        if (!value.isFinite() || value <= -1000f || value >= Float.MAX_VALUE) return UNKNOWN_TEXT
        return String.format(java.util.Locale.US, "%.1f", value)
    }
}
