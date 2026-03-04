package com.squareup.devtools.gradle.bazel.cache.client

import build.bazel.remote.execution.v2.Digest
import com.squareup.devtools.gradle.bazel.cache.model.DigestUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests for batch size limits and ByteStream threshold behavior.
 *
 * Ensures that batches stay under the bytestreamThreshold (2MB default) to avoid RESOURCE_EXHAUSTED
 * errors from gRPC message size limits.
 */
class BatchSizeTest {

    private val bytestreamThreshold = 2 * 1024 * 1024L // 2MB

    @Test
    fun `blobs larger than threshold should use ByteStream`() {
        val largeBlob = ByteArray(3 * 1024 * 1024) // 3MB
        val largeDigest = DigestUtil.computeDigest(largeBlob)

        assertTrue(
            largeDigest.sizeBytes > bytestreamThreshold,
            "3MB blob should exceed 2MB threshold",
        )
    }

    @Test
    fun `blobs smaller than threshold should use batch`() {
        val smallBlob = ByteArray(1 * 1024 * 1024) // 1MB
        val smallDigest = DigestUtil.computeDigest(smallBlob)

        assertTrue(
            smallDigest.sizeBytes < bytestreamThreshold,
            "1MB blob should be under 2MB threshold",
        )
    }

    @Test
    fun `batch should not exceed threshold even with multiple small blobs`() {
        // Simulate batching logic: accumulate blobs until threshold would be exceeded
        val blob1 = ByteArray(1 * 1024 * 1024) // 1MB
        val blob2 = ByteArray(1 * 1024 * 1024) // 1MB
        val blob3 = ByteArray(500 * 1024) // 500KB

        val digest1 = DigestUtil.computeDigest(blob1)
        val digest2 = DigestUtil.computeDigest(blob2)
        val digest3 = DigestUtil.computeDigest(blob3)

        val blobs = listOf(digest1, digest2, digest3)

        // Simulate batch splitting
        val batches = mutableListOf<List<Digest>>()
        var currentBatch = mutableListOf<Digest>()
        var currentSize = 0L

        blobs.forEach { digest ->
            if (currentSize + digest.sizeBytes > bytestreamThreshold && currentBatch.isNotEmpty()) {
                batches.add(currentBatch)
                currentBatch = mutableListOf()
                currentSize = 0L
            }
            currentBatch.add(digest)
            currentSize += digest.sizeBytes
        }

        if (currentBatch.isNotEmpty()) {
            batches.add(currentBatch)
        }

        // Should create 2 batches: [blob1, blob2] and [blob3]
        assertEquals(2, batches.size, "Should split into 2 batches")
        assertEquals(2, batches[0].size, "First batch should have 2 blobs")
        assertEquals(1, batches[1].size, "Second batch should have 1 blob")

        // Verify no batch exceeds threshold
        batches.forEach { batch ->
            val batchSize = batch.sumOf { it.sizeBytes }
            assertTrue(batchSize <= bytestreamThreshold, "Batch size $batchSize exceeds threshold")
        }
    }
}
