package com.squareup.devtools.gradle.bazel.cache.load

import com.squareup.devtools.gradle.bazel.cache.model.DigestUtil
import com.squareup.devtools.gradle.bazel.cache.model.FileNodeInfo
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DeterministicArchiveWriterTest {

    private val writer = DeterministicArchiveWriter()

    @Test
    fun `createArchiveStream produces valid TAR_GZ`() {
        val content1 = "Hello World".toByteArray()
        val digest1 = DigestUtil.computeDigest(content1)

        val fileManifest = listOf(FileNodeInfo("file1.txt", digest1, false))
        val blobs = mapOf(digest1 to content1)

        val archiveStream = writer.createArchiveStream(fileManifest) { blobs[it]!! }
        val tarGzBytes = archiveStream.readBytes()

        // Verify it's a valid TAR.GZ by reading it back
        val entries = mutableListOf<Pair<String, ByteArray>>()
        TarArchiveInputStream(GZIPInputStream(tarGzBytes.inputStream())).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                entries.add(entry.name to tar.readBytes())
                entry = tar.nextEntry
            }
        }

        assertEquals(1, entries.size)
        assertEquals("file1.txt", entries[0].first)
        assertArrayEquals(content1, entries[0].second)
    }

    @Test
    fun `createArchiveStream is deterministic - same input produces identical output`() {
        val content1 = "file 1 content".toByteArray()
        val content2 = "file 2 content".toByteArray()
        val digest1 = DigestUtil.computeDigest(content1)
        val digest2 = DigestUtil.computeDigest(content2)

        val fileManifest =
            listOf(
                FileNodeInfo("dir/file1.txt", digest1, false),
                FileNodeInfo("file2.txt", digest2, false),
            )
        val blobs = mapOf(digest1 to content1, digest2 to content2)

        // Create archive twice
        val archive1 = writer.createArchiveStream(fileManifest) { blobs[it]!! }.readBytes()
        val archive2 = writer.createArchiveStream(fileManifest) { blobs[it]!! }.readBytes()

        // Must be byte-identical
        assertArrayEquals(archive1, archive2)
    }

    @Test
    fun `createArchiveStream produces same hash for same content`() {
        val content = "test content".toByteArray()
        val digest = DigestUtil.computeDigest(content)

        val fileManifest = listOf(FileNodeInfo("test.txt", digest, false))
        val blobs = mapOf(digest to content)

        // Create archive twice and compute SHA256
        val archive1 = writer.createArchiveStream(fileManifest) { blobs[it]!! }.readBytes()
        val archive2 = writer.createArchiveStream(fileManifest) { blobs[it]!! }.readBytes()

        val hash1 = sha256(archive1)
        val hash2 = sha256(archive2)

        assertEquals(hash1, hash2)
    }

    @Test
    fun `createArchiveStream sorts alphabetically`() {
        // Create files in non-alphabetical order
        val files = listOf("METADATA", "tree-output/z.txt", "tree-output/a.txt")
        val fileManifest =
            files.map { name ->
                val content = "content of $name".toByteArray()
                FileNodeInfo(name, DigestUtil.computeDigest(content), false)
            }

        val blobs = fileManifest.associate { it.digest to "content of ${it.path}".toByteArray() }

        val archiveStream = writer.createArchiveStream(fileManifest) { blobs[it]!! }
        val tarGzBytes = archiveStream.readBytes()

        // Read back and check order is alphabetically sorted
        val entryNames = mutableListOf<String>()
        TarArchiveInputStream(GZIPInputStream(tarGzBytes.inputStream())).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                entryNames.add(entry.name)
                entry = tar.nextEntry
            }
        }

        // Should be sorted alphabetically (METADATA first, then tree-* sorted)
        assertEquals(listOf("METADATA", "tree-output/a.txt", "tree-output/z.txt"), entryNames)
    }

    @Test
    fun `createArchiveStream uses fixed timestamp`() {
        val content = "test".toByteArray()
        val digest = DigestUtil.computeDigest(content)

        val fileManifest = listOf(FileNodeInfo("test.txt", digest, false))
        val blobs = mapOf(digest to content)

        val archiveStream = writer.createArchiveStream(fileManifest) { blobs[it]!! }
        val tarGzBytes = archiveStream.readBytes()

        // Check timestamp
        TarArchiveInputStream(GZIPInputStream(tarGzBytes.inputStream())).use { tar ->
            val entry = tar.nextEntry

            // Should be Unix epoch (1970-01-01)
            assertEquals(0L, entry.modTime.time)
        }
    }

    @Test
    fun `createArchiveStream handles multiple files`() {
        val files =
            (1..5).map { i ->
                val content = "content $i".toByteArray()
                FileNodeInfo("file$i.txt", DigestUtil.computeDigest(content), false)
            }

        val blobs =
            files.associate {
                it.digest to
                    "content ${it.path.removePrefix("file").removeSuffix(".txt")}".toByteArray()
            }

        val archiveStream = writer.createArchiveStream(files) { blobs[it]!! }
        val tarGzBytes = archiveStream.readBytes()

        // Verify all files are present
        val entryNames = mutableListOf<String>()
        TarArchiveInputStream(GZIPInputStream(tarGzBytes.inputStream())).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                entryNames.add(entry.name)
                entry = tar.nextEntry
            }
        }

        assertEquals(5, entryNames.size)
        assertTrue(
            entryNames.containsAll(
                listOf("file1.txt", "file2.txt", "file3.txt", "file4.txt", "file5.txt")
            )
        )
    }

    @Test
    fun `createArchiveStream handles nested directories`() {
        val content = "test".toByteArray()
        val digest = DigestUtil.computeDigest(content)

        val fileManifest =
            listOf(
                FileNodeInfo("a/b/c/deep.txt", digest, false),
                FileNodeInfo("root.txt", digest, false),
            )

        val blobs = mapOf(digest to content)

        val archiveStream = writer.createArchiveStream(fileManifest) { blobs[it]!! }
        val tarGzBytes = archiveStream.readBytes()

        // Verify both files are present
        val entryNames = mutableListOf<String>()
        TarArchiveInputStream(GZIPInputStream(tarGzBytes.inputStream())).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                entryNames.add(entry.name)
                entry = tar.nextEntry
            }
        }

        assertTrue(entryNames.contains("a/b/c/deep.txt"))
        assertTrue(entryNames.contains("root.txt"))
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
