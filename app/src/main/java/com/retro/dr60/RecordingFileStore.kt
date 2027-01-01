package com.retro.dr60

import java.io.File
import java.util.Locale

/**
 * Private-app recording storage. Each letter folder owns an independent
 * sequence, and createNewFile() reserves every name atomically.
 */
internal class RecordingFileStore(private val root: File) {

    fun folderDirectory(folder: String): File {
        require(folder in VALID_FOLDERS) { "Unsupported recording folder: $folder" }
        val directory = File(root, folder)
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
            throw IllegalStateException("Cannot create recording folder: $directory")
        }
        check(directory.isDirectory) { "Recording path is not a directory: $directory" }
        return directory
    }

    fun filesInFolder(folder: String): List<File> =
        folderDirectory(folder).listFiles()
            ?.filter { it.isFile && it.extension.equals("wav", ignoreCase = true) }
            ?.sortedBy { fileNumber(it.name) }
            ?: emptyList()

    @Synchronized
    fun createNextFile(folder: String): File {
        val directory = folderDirectory(folder)
        var next = (filesInFolder(folder).maxOfOrNull { fileNumber(it.name) } ?: 0) + 1
        while (next <= Int.MAX_VALUE) {
            val candidate = File(directory, "DR60_" + String.format(Locale.US, "%03d", next) + ".wav")
            if (candidate.createNewFile()) return candidate
            next++
        }
        throw IllegalStateException("Recording file sequence exhausted in folder $folder")
    }

    private fun fileNumber(name: String): Int =
        Regex("_(\\d+)").find(name)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    private companion object {
        val VALID_FOLDERS = setOf("A", "B", "C", "D")
    }
}
