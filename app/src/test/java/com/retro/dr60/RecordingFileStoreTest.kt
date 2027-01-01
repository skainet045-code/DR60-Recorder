package com.retro.dr60

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

// Regression coverage for per-folder and concurrent filename reservation.
class RecordingFileStoreTest {
    @Test
    fun foldersHaveIndependentSequencesAndNeverOverwrite() {
        val root = Files.createTempDirectory("ghost-hunter-folders-").toFile()
        try {
            val store = RecordingFileStore(root)
            val a1 = store.createNextFile("A")
            a1.writeText("folder A recording")
            val a2 = store.createNextFile("A")
            val c1 = store.createNextFile("C")
            val d1 = store.createNextFile("D")

            assertEquals("DR60_001.wav", a1.name)
            assertEquals("DR60_002.wav", a2.name)
            assertEquals("DR60_001.wav", d1.name)
            assertNotEquals(a1.absolutePath, d1.absolutePath)
            assertNotEquals(a1.absolutePath, c1.absolutePath)
            assertNotEquals(c1.absolutePath, d1.absolutePath)
            assertEquals("DR60_001.wav", c1.name)
            assertEquals("folder A recording", a1.readText())
            assertEquals(2, store.filesInFolder("A").size)
            assertEquals(1, store.filesInFolder("C").size)
            assertEquals(1, store.filesInFolder("D").size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun concurrentAllocationsReserveDistinctFiles() {
        val root = Files.createTempDirectory("ghost-hunter-concurrent-").toFile()
        try {
            val store = RecordingFileStore(root)
            val executor = Executors.newFixedThreadPool(8)
            val start = CountDownLatch(1)
            val results = Collections.synchronizedList(mutableListOf<File>())
            repeat(24) {
                executor.submit {
                    start.await()
                    results.add(RecordingFileStore(root).createNextFile("B"))
                }
            }
            start.countDown()
            executor.shutdown()
            while (!executor.isTerminated) Thread.sleep(5)
            assertEquals(24, results.map { it.absolutePath }.toSet().size)
            assertEquals(24, store.filesInFolder("B").size)
            assertTrue(results.all { it.exists() && it.length() == 0L })
        } finally {
            root.deleteRecursively()
        }
    }
}
