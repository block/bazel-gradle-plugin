package com.squareup.devtools.gradle.bazel.cache.model

import org.gradle.caching.BuildCacheKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ActionDigestMapperTest {

    @Test
    fun `toActionDigest is deterministic for same key`() {
        val key = createBuildCacheKey("abc123")
        val digest1 = ActionDigestMapper.toActionDigest(key)
        val digest2 = ActionDigestMapper.toActionDigest(key)

        assertEquals(digest1.hash, digest2.hash)
        assertEquals(digest1.sizeBytes, digest2.sizeBytes)
    }

    @Test
    fun `toActionDigest produces different hashes for different keys`() {
        val key1 = createBuildCacheKey("abc123")
        val key2 = createBuildCacheKey("def456")

        val digest1 = ActionDigestMapper.toActionDigest(key1)
        val digest2 = ActionDigestMapper.toActionDigest(key2)

        assertNotEquals(digest1.hash, digest2.hash)
    }

    @Test
    fun `toActionDigest produces valid SHA256 hash format`() {
        val key = createBuildCacheKey("test")
        val digest = ActionDigestMapper.toActionDigest(key)

        // SHA256 hash should be 64 hex characters
        assertEquals(64, digest.hash.length)
        // Should only contain hex characters
        assert(digest.hash.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun `toActionDigest sets size to input length`() {
        val key = createBuildCacheKey("test")
        val digest = ActionDigestMapper.toActionDigest(key)

        // Size should be length of "gradle-build-cache:test:v1"
        val expectedInput = "gradle-build-cache:test:v1"
        assertEquals(expectedInput.toByteArray(Charsets.UTF_8).size.toLong(), digest.sizeBytes)
        assertTrue(digest.sizeBytes > 0, "Size should be non-zero")
    }

    private fun createBuildCacheKey(hash: String): BuildCacheKey {
        return object : BuildCacheKey {
            override fun getHashCode(): String = hash

            override fun toByteArray(): ByteArray = hash.toByteArray()
        }
    }
}
