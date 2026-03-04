package com.squareup.devtools.gradle.bazel.cache.model

import build.bazel.remote.execution.v2.Digest
import java.security.MessageDigest
import org.gradle.caching.BuildCacheKey

/**
 * Maps Gradle BuildCacheKey to REAPI ActionDigest.
 *
 * This provides a stable, deterministic mapping that allows us to use Gradle's cache keys as
 * lookups in the REAPI ActionCache.
 *
 * The mapping includes a version salt to allow invalidation if the mapping strategy changes in the
 * future.
 */
object ActionDigestMapper {
    private const val VERSION = "v1"
    private const val NAMESPACE = "gradle-build-cache"

    /**
     * Converts a Gradle BuildCacheKey into an REAPI ActionDigest.
     *
     * The hash is computed from: namespace:key:version The size is set to the length of the input
     * string (non-zero) to satisfy bazel-remote's validation that rejects zero-sized digests with
     * non-canonical hashes.
     */
    fun toActionDigest(buildCacheKey: BuildCacheKey): Digest {
        // Use the hex string representation of the cache key
        val keyHash = buildCacheKey.hashCode
        val input = "$NAMESPACE:$keyHash:$VERSION"
        val inputBytes = input.toByteArray(Charsets.UTF_8)
        val sha256 = MessageDigest.getInstance("SHA-256")
        val hash = sha256.digest(inputBytes)

        return Digest.newBuilder()
            .setHash(hash.joinToString("") { "%02x".format(it) })
            .setSizeBytes(inputBytes.size.toLong()) // Non-zero size to pass validation
            .build()
    }
}
