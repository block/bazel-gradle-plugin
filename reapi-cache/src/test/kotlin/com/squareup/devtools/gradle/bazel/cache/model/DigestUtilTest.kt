package com.squareup.devtools.gradle.bazel.cache.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DigestUtilTest {

    @Test
    fun `computeDigest produces correct SHA256 hash`() {
        val input = "hello world".toByteArray()
        val digest = DigestUtil.computeDigest(input)

        // SHA256 of "hello world" is known
        assertEquals(
            "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9",
            digest.hash,
        )
        assertEquals(11, digest.sizeBytes)
    }

    @Test
    fun `computeDigest handles empty input`() {
        val input = ByteArray(0)
        val digest = DigestUtil.computeDigest(input)

        // SHA256 of empty string
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            digest.hash,
        )
        assertEquals(0, digest.sizeBytes)
    }

    @Test
    fun `digestToString formats correctly`() {
        val digest = DigestUtil.createDigest("abc123", 42)
        assertEquals("abc123/42", DigestUtil.digestToString(digest))
    }

    @Test
    fun `createDigest builds correct digest`() {
        val digest = DigestUtil.createDigest("deadbeef", 1024)
        assertEquals("deadbeef", digest.hash)
        assertEquals(1024, digest.sizeBytes)
    }

    @Test
    fun `computeDigest is deterministic`() {
        val input = "test data".toByteArray()
        val digest1 = DigestUtil.computeDigest(input)
        val digest2 = DigestUtil.computeDigest(input)

        assertEquals(digest1.hash, digest2.hash)
        assertEquals(digest1.sizeBytes, digest2.sizeBytes)
    }
}
