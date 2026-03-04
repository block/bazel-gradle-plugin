package com.squareup.devtools.gradle.bazel.cache.store

import build.bazel.remote.execution.v2.ActionResult
import build.bazel.remote.execution.v2.Digest
import com.squareup.devtools.gradle.bazel.cache.client.ReapiClient
import com.squareup.devtools.gradle.bazel.cache.model.DigestUtil
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.gradle.caching.BuildCacheEntryWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Tests that FindMissingBlobs is called efficiently - once per store operation with all blobs. */
class FindMissingBlobsOptimizationTest {

    @Test
    fun `store calls findMissingBlobs once with all blobs including tree`() {
        val findMissingBlobsCalls = mutableListOf<List<Digest>>()
        val uploadedBlobs = mutableListOf<Map<Digest, ByteArray>>()

        // Create a spy client that wraps a mock and tracks findMissingBlobs calls
        val baseClient =
            object : ReapiClient {
                override fun getActionResult(actionDigest: Digest): ActionResult? = null

                override fun updateActionResult(actionDigest: Digest, result: ActionResult) {}

                override fun batchReadBlobs(digests: List<Digest>): Map<Digest, ByteArray> =
                    emptyMap()

                override fun batchUpdateBlobs(blobs: Map<Digest, ByteArray>) {
                    // Call findMissingBlobs like the real implementation does
                    val missing = findMissingBlobs(blobs.keys.toList())
                    val blobsToUpload = blobs.filterKeys { it in missing.toSet() }
                    if (blobsToUpload.isNotEmpty()) {
                        uploadedBlobs.add(blobsToUpload)
                    }
                }

                override fun findMissingBlobs(digests: List<Digest>): List<Digest> {
                    findMissingBlobsCalls.add(digests)
                    // Return all as missing so they get uploaded
                    return digests
                }

                override fun close() {}
            }

        val deconstructor = ArtifactDeconstructor(baseClient)

        // Create a simple TAR with 3 files
        val writer =
            object : BuildCacheEntryWriter {
                override fun writeTo(output: java.io.OutputStream) {
                    java.util.zip.GZIPOutputStream(output).use { gzip ->
                        TarArchiveOutputStream(gzip).use { tar ->
                            // Add 3 files
                            for (i in 1..3) {
                                val entry = TarArchiveEntry("file$i.txt")
                                val content = "content $i".toByteArray()
                                entry.size = content.size.toLong()
                                tar.putArchiveEntry(entry)
                                tar.write(content)
                                tar.closeArchiveEntry()
                            }
                        }
                    }
                }

                override fun getSize(): Long = 1024
            }

        // Execute store
        val actionDigest = DigestUtil.createDigest("test", 4)
        deconstructor.deconstructAndUpload(actionDigest, writer)

        // With streaming: findMissingBlobs called twice (once for file batch, once for tree)
        // Old behavior: called once with all blobs
        // New streaming behavior: called per batch
        assertEquals(
            2,
            findMissingBlobsCalls.size,
            "findMissingBlobs called twice: once for file batch, once for tree",
        )

        // Verify batches included all blobs (3 files + 1 tree = 4 total)
        val allDigestsQueried = findMissingBlobsCalls.flatten()
        assertEquals(
            4,
            allDigestsQueried.size,
            "Should query 3 file blobs + 1 tree blob across batches",
        )

        // Verify batchUpdateBlobs received all blobs (2 calls: file batch + tree)
        assertEquals(2, uploadedBlobs.size, "batchUpdateBlobs called twice with streaming")
        val totalBlobs = uploadedBlobs.sumOf { it.size }
        assertEquals(4, totalBlobs, "Should upload 3 file blobs + 1 tree blob total")
    }
}
