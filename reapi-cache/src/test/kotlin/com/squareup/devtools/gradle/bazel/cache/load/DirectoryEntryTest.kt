package com.squareup.devtools.gradle.bazel.cache.load

import com.squareup.devtools.gradle.bazel.cache.model.DigestUtil
import com.squareup.devtools.gradle.bazel.cache.model.FileNodeInfo
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DirectoryEntryTest {

    private val writer = DeterministicArchiveWriter()

    @Test
    fun `createArchiveStream preserves directory entries`() {
        val fileContent = "test".toByteArray()
        val fileDigest = DigestUtil.computeDigest(fileContent)

        // Create manifest with directory entry (empty digest) and file entry
        val fileManifest =
            listOf(
                FileNodeInfo(
                    "tree-output/",
                    DigestUtil.createDigest("", 0),
                    false,
                    0x1ED,
                ), // Directory
                FileNodeInfo("tree-output/file.txt", fileDigest, false),
            )

        val blobs = mapOf(fileDigest to fileContent)

        val archiveStream = writer.createArchiveStream(fileManifest) { blobs[it]!! }
        val tarGzBytes = archiveStream.readBytes()

        // Verify both directory and file are present
        val entries = mutableListOf<Pair<String, Boolean>>()
        TarArchiveInputStream(GZIPInputStream(tarGzBytes.inputStream())).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                entries.add(entry.name to entry.isDirectory)
                entry = tar.nextEntry
            }
        }

        assertEquals(2, entries.size)
        assertEquals("tree-output/" to true, entries[0], "First entry should be directory")
        assertEquals("tree-output/file.txt" to false, entries[1], "Second entry should be file")
    }

    @Test
    fun `directory entries have correct mode`() {
        val dirMode = 0x41ED // Directory flag + 0755
        val fileContent = "test".toByteArray()
        val fileDigest = DigestUtil.computeDigest(fileContent)

        val fileManifest =
            listOf(
                FileNodeInfo("tree-classes/", DigestUtil.createDigest("", 0), false, dirMode),
                FileNodeInfo("tree-classes/Foo.class", fileDigest, false, 0x81A4),
            )

        val blobs = mapOf(fileDigest to fileContent)

        val archiveStream = writer.createArchiveStream(fileManifest) { blobs[it]!! }
        val tarGzBytes = archiveStream.readBytes()

        // Verify directory has correct mode
        TarArchiveInputStream(GZIPInputStream(tarGzBytes.inputStream())).use { tar ->
            val dirEntry = tar.nextEntry
            assertTrue(dirEntry.isDirectory)
            assertEquals(dirMode, dirEntry.mode)

            val fileEntry = tar.nextEntry
            assertTrue(!fileEntry.isDirectory)
            assertEquals(0x81A4, fileEntry.mode)
        }
    }
}
