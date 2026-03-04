package com.squareup.devtools.gradle.bazel.cache.load

import build.bazel.remote.execution.v2.*
import com.squareup.devtools.gradle.bazel.cache.client.ReapiClient
import com.squareup.devtools.gradle.bazel.cache.model.DigestUtil
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.gradle.caching.BuildCacheEntryReader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ArtifactReconstructorTest {

    @Test
    fun `reconstructAndDownload fetches and reconstructs artifact`() {
        // Setup test data
        val fileContent1 = "file content 1".toByteArray()
        val fileContent2 = "file content 2".toByteArray()
        val digest1 = DigestUtil.computeDigest(fileContent1)
        val digest2 = DigestUtil.computeDigest(fileContent2)

        // Build Tree
        val tree =
            Tree.newBuilder()
                .setRoot(
                    Directory.newBuilder()
                        .addFiles(
                            FileNode.newBuilder()
                                .setName("file1.txt")
                                .setDigest(digest1)
                                .setIsExecutable(false)
                                .build()
                        )
                        .addFiles(
                            FileNode.newBuilder()
                                .setName("file2.txt")
                                .setDigest(digest2)
                                .setIsExecutable(false)
                                .build()
                        )
                        .build()
                )
                .build()

        val treeBytes = tree.toByteArray()
        val treeDigest = DigestUtil.computeDigest(treeBytes)

        // Build ActionResult
        val actionResult =
            ActionResult.newBuilder()
                .addOutputDirectories(
                    OutputDirectory.newBuilder().setPath("").setTreeDigest(treeDigest).build()
                )
                .build()

        val actionDigest = DigestUtil.computeDigest("test-action".toByteArray())

        // Mock client
        val mockClient =
            object : ReapiClient {
                override fun getActionResult(digest: Digest): ActionResult? {
                    return if (digest.hash == actionDigest.hash) actionResult else null
                }

                override fun updateActionResult(digest: Digest, result: ActionResult) {}

                override fun batchReadBlobs(digests: List<Digest>): Map<Digest, ByteArray> {
                    return digests.associate { digest ->
                        when (digest.hash) {
                            treeDigest.hash -> digest to treeBytes
                            digest1.hash -> digest to fileContent1
                            digest2.hash -> digest to fileContent2
                            else -> digest to ByteArray(0)
                        }
                    }
                }

                override fun batchUpdateBlobs(blobs: Map<Digest, ByteArray>) {}

                override fun findMissingBlobs(digests: List<Digest>) = emptyList<Digest>()

                override fun close() {}
            }

        val reconstructor =
            ArtifactReconstructor(mockClient, MerkleTreeResolver(), DeterministicArchiveWriter())

        // Reconstruct
        val output = ByteArrayOutputStream()
        val reader =
            object : BuildCacheEntryReader {
                override fun readFrom(input: InputStream) {
                    input.copyTo(output)
                }
            }

        val result = reconstructor.reconstructAndDownload(actionDigest, reader)

        // Verify
        assertTrue(result, "Should have successfully reconstructed")

        val archiveBytes = output.toByteArray()
        assertTrue(archiveBytes.isNotEmpty())

        // Verify TAR.GZ contents
        val tarContents = mutableMapOf<String, ByteArray>()
        TarArchiveInputStream(GZIPInputStream(ByteArrayInputStream(archiveBytes))).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    tarContents[entry.name] = tar.readBytes()
                }
                entry = tar.nextEntry
            }
        }

        assertEquals(2, tarContents.size)
        assertTrue(tarContents.containsKey("file1.txt"))
        assertTrue(tarContents.containsKey("file2.txt"))
        assertEquals("file content 1", String(tarContents["file1.txt"]!!))
        assertEquals("file content 2", String(tarContents["file2.txt"]!!))
    }

    @Test
    fun `reconstructAndDownload returns false on cache miss`() {
        val mockClient =
            object : ReapiClient {
                override fun getActionResult(digest: Digest) = null

                override fun updateActionResult(digest: Digest, result: ActionResult) {}

                override fun batchReadBlobs(digests: List<Digest>) = emptyMap<Digest, ByteArray>()

                override fun batchUpdateBlobs(blobs: Map<Digest, ByteArray>) {}

                override fun findMissingBlobs(digests: List<Digest>) = digests

                override fun close() {}
            }

        val reconstructor =
            ArtifactReconstructor(mockClient, MerkleTreeResolver(), DeterministicArchiveWriter())

        val actionDigest = DigestUtil.computeDigest("missing-action".toByteArray())
        val output = ByteArrayOutputStream()
        val reader =
            object : BuildCacheEntryReader {
                override fun readFrom(input: InputStream) {
                    input.copyTo(output)
                }
            }

        val result = reconstructor.reconstructAndDownload(actionDigest, reader)

        assertFalse(result, "Should return false on cache miss")
        assertTrue(output.toByteArray().isEmpty())
    }

    @Test
    fun `reconstructAndDownload handles nested directories`() {
        // Setup test data with nested structure
        val fileContent = "nested content".toByteArray()
        val digest = DigestUtil.computeDigest(fileContent)

        // Build flat Tree with full path (new design)
        val tree =
            Tree.newBuilder()
                .setRoot(
                    Directory.newBuilder()
                        .addFiles(
                            FileNode.newBuilder()
                                .setName("subdir/nested.txt") // Full path in flat structure
                                .setDigest(digest)
                                .build()
                        )
                        .build()
                )
                .build()

        val treeBytes = tree.toByteArray()
        val treeDigest = DigestUtil.computeDigest(treeBytes)

        val actionResult =
            ActionResult.newBuilder()
                .addOutputDirectories(
                    OutputDirectory.newBuilder().setPath("").setTreeDigest(treeDigest).build()
                )
                .build()

        val actionDigest = DigestUtil.computeDigest("nested-action".toByteArray())

        val mockClient =
            object : ReapiClient {
                override fun getActionResult(d: Digest) =
                    if (d.hash == actionDigest.hash) actionResult else null

                override fun updateActionResult(digest: Digest, result: ActionResult) {}

                override fun batchReadBlobs(digests: List<Digest>) =
                    digests.associate { d ->
                        when (d.hash) {
                            treeDigest.hash -> d to treeBytes
                            digest.hash -> d to fileContent
                            else -> d to ByteArray(0)
                        }
                    }

                override fun batchUpdateBlobs(blobs: Map<Digest, ByteArray>) {}

                override fun findMissingBlobs(digests: List<Digest>) = emptyList<Digest>()

                override fun close() {}
            }

        val reconstructor =
            ArtifactReconstructor(mockClient, MerkleTreeResolver(), DeterministicArchiveWriter())

        val output = ByteArrayOutputStream()
        val reader =
            object : BuildCacheEntryReader {
                override fun readFrom(input: InputStream) {
                    input.copyTo(output)
                }
            }

        val result = reconstructor.reconstructAndDownload(actionDigest, reader)

        assertTrue(result)

        // Verify nested file is present
        val tarContents = mutableMapOf<String, ByteArray>()
        TarArchiveInputStream(GZIPInputStream(ByteArrayInputStream(output.toByteArray()))).use { tar
            ->
            var entry = tar.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    tarContents[entry.name] = tar.readBytes()
                }
                entry = tar.nextEntry
            }
        }

        assertEquals(1, tarContents.size)
        assertTrue(tarContents.containsKey("subdir/nested.txt"))
        assertEquals("nested content", String(tarContents["subdir/nested.txt"]!!))
    }
}
