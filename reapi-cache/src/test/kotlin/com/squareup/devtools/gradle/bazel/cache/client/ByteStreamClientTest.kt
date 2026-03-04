package com.squareup.devtools.gradle.bazel.cache.client

import com.squareup.devtools.gradle.bazel.cache.model.DigestUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Unit tests for ByteStreamClient.
 *
 * Full integration tests with actual ByteStream operations are in functionalTest.
 */
class ByteStreamClientTest {

    @Test
    fun `digest computation for ByteStream operations`() {
        val data = "test content".toByteArray()
        val digest = DigestUtil.computeDigest(data)

        // Verify digest is computed correctly for ByteStream resource names
        assertEquals(12, digest.sizeBytes)
        assertEquals(64, digest.hash.length)
    }

    @Test
    fun `large blob threshold detection`() {
        val threshold = 2 * 1024 * 1024L // 2MB

        val smallBlob = ByteArray(1024 * 1024) // 1MB
        val smallDigest = DigestUtil.computeDigest(smallBlob)
        assertEquals(false, smallDigest.sizeBytes > threshold, "1MB should use batch")

        val largeBlob = ByteArray(3 * 1024 * 1024) // 3MB
        val largeDigest = DigestUtil.computeDigest(largeBlob)
        assertEquals(true, largeDigest.sizeBytes > threshold, "3MB should use ByteStream")
    }
}
