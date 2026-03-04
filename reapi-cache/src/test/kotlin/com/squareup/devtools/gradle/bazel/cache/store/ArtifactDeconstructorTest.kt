package com.squareup.devtools.gradle.bazel.cache.store

import build.bazel.remote.execution.v2.ActionResult
import build.bazel.remote.execution.v2.Digest
import com.squareup.devtools.gradle.bazel.cache.client.ReapiClient
import com.squareup.devtools.gradle.bazel.cache.model.DigestUtil
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.*
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.gradle.caching.BuildCacheEntryWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ArtifactDeconstructorTest {

    @Test
    fun `deconstructAndUpload extracts files and uploads to CAS`() {
        val uploadedBlobs = mutableMapOf<Digest, ByteArray>()
        var uploadedActionResult: ActionResult? = null
        var uploadedActionDigest: Digest? = null

        val mockClient =
            object : ReapiClient {
                override fun getActionResult(actionDigest: Digest) = null

                override fun updateActionResult(actionDigest: Digest, actionResult: ActionResult) {
                    uploadedActionDigest = actionDigest
                    uploadedActionResult = actionResult
                }

                override fun batchReadBlobs(digests: List<Digest>) = emptyMap<Digest, ByteArray>()

                override fun batchUpdateBlobs(blobs: Map<Digest, ByteArray>) {
                    uploadedBlobs.putAll(blobs)
                }

                override fun findMissingBlobs(digests: List<Digest>) = digests

                override fun close() {}
            }

        val deconstructor = ArtifactDeconstructor(mockClient, MerkleTreeBuilder())

        // Create test TAR.GZ
        val tarGzBytes = createTestTarGz("file1.txt" to "content1", "dir/file2.txt" to "content2")

        val writer =
            object : BuildCacheEntryWriter {
                override fun writeTo(output: OutputStream) {
                    output.write(tarGzBytes)
                }

                override fun getSize() = tarGzBytes.size.toLong()
            }

        val actionDigest = DigestUtil.computeDigest("test-action".toByteArray())

        // Execute
        deconstructor.deconstructAndUpload(actionDigest, writer)

        // Verify blobs were uploaded
        assertTrue(uploadedBlobs.isNotEmpty(), "Should have uploaded blobs")

        // Should have uploaded file blobs + tree blob
        assertTrue(uploadedBlobs.size >= 2, "Should have at least 2 blobs (files)")

        // Verify ActionResult was uploaded
        assertEquals(actionDigest, uploadedActionDigest)
        val actionResult = uploadedActionResult!!

        // Should have one output directory with tree digest
        assertEquals(1, actionResult.outputDirectoriesCount)
        val outputDir = actionResult.getOutputDirectories(0)
        assertEquals("", outputDir.path)
        assertTrue(outputDir.treeDigest.hash.isNotEmpty())
    }

    @Test
    fun `deconstructAndUpload handles empty archive`() {
        val uploadedBlobs = mutableMapOf<Digest, ByteArray>()

        val mockClient =
            object : ReapiClient {
                override fun getActionResult(actionDigest: Digest) = null

                override fun updateActionResult(actionDigest: Digest, actionResult: ActionResult) {}

                override fun batchReadBlobs(digests: List<Digest>) = emptyMap<Digest, ByteArray>()

                override fun batchUpdateBlobs(blobs: Map<Digest, ByteArray>) {
                    uploadedBlobs.putAll(blobs)
                }

                override fun findMissingBlobs(digests: List<Digest>) = digests

                override fun close() {}
            }

        val deconstructor = ArtifactDeconstructor(mockClient, MerkleTreeBuilder())

        // Create empty TAR.GZ
        val tarGzBytes = createTestTarGz()

        val writer =
            object : BuildCacheEntryWriter {
                override fun writeTo(output: OutputStream) {
                    output.write(tarGzBytes)
                }

                override fun getSize() = tarGzBytes.size.toLong()
            }

        val actionDigest = DigestUtil.computeDigest("empty-action".toByteArray())

        // Execute - should not fail
        deconstructor.deconstructAndUpload(actionDigest, writer)

        // Should have uploaded tree blob even if no files
        assertTrue(uploadedBlobs.isNotEmpty())
    }

    @Test
    fun `deconstructAndUpload deduplicates identical file content`() {
        val uploadedBlobs = mutableMapOf<Digest, ByteArray>()

        val mockClient =
            object : ReapiClient {
                override fun getActionResult(actionDigest: Digest) = null

                override fun updateActionResult(actionDigest: Digest, actionResult: ActionResult) {}

                override fun batchReadBlobs(digests: List<Digest>) = emptyMap<Digest, ByteArray>()

                override fun batchUpdateBlobs(blobs: Map<Digest, ByteArray>) {
                    uploadedBlobs.putAll(blobs)
                }

                override fun findMissingBlobs(digests: List<Digest>) = digests

                override fun close() {}
            }

        val deconstructor = ArtifactDeconstructor(mockClient, MerkleTreeBuilder())

        // Create TAR.GZ with duplicate content
        val sameContent = "same content"
        val tarGzBytes =
            createTestTarGz(
                "file1.txt" to sameContent,
                "file2.txt" to sameContent,
                "dir/file3.txt" to sameContent,
            )

        val writer =
            object : BuildCacheEntryWriter {
                override fun writeTo(output: OutputStream) {
                    output.write(tarGzBytes)
                }

                override fun getSize() = tarGzBytes.size.toLong()
            }

        val actionDigest = DigestUtil.computeDigest("dedup-action".toByteArray())

        // Execute
        deconstructor.deconstructAndUpload(actionDigest, writer)

        // Count how many blobs have the content digest
        val contentDigest = DigestUtil.computeDigest(sameContent.toByteArray())
        val contentBlobs = uploadedBlobs.filterKeys { it.hash == contentDigest.hash }

        // Should only upload once
        assertEquals(1, contentBlobs.size, "Duplicate content should be deduplicated")
    }

    private fun createTestTarGz(vararg files: Pair<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gzip ->
            TarArchiveOutputStream(gzip).use { tar ->
                files.forEach { (name, content) ->
                    val contentBytes = content.toByteArray()
                    val entry = TarArchiveEntry(name)
                    entry.size = contentBytes.size.toLong()
                    entry.modTime = Date(0L)
                    tar.putArchiveEntry(entry)
                    tar.write(contentBytes)
                    tar.closeArchiveEntry()
                }
            }
        }
        return baos.toByteArray()
    }
}
