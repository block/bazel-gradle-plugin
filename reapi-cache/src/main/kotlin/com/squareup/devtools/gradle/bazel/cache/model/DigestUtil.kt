package com.squareup.devtools.gradle.bazel.cache.model

import build.bazel.remote.execution.v2.Digest
import java.security.MessageDigest

/** Utility functions for computing and working with REAPI digests. */
object DigestUtil {
    /** Computes a SHA256 digest for the given byte array. */
    fun computeDigest(bytes: ByteArray): Digest {
        val sha256 = MessageDigest.getInstance("SHA-256")
        val hash = sha256.digest(bytes)
        return Digest.newBuilder()
            .setHash(hash.joinToString("") { "%02x".format(it) })
            .setSizeBytes(bytes.size.toLong())
            .build()
    }

    /** Converts a digest to a human-readable string. */
    fun digestToString(digest: Digest): String {
        return "${digest.hash}/${digest.sizeBytes}"
    }

    /** Creates a digest from hash and size. */
    fun createDigest(hash: String, sizeBytes: Long): Digest {
        return Digest.newBuilder().setHash(hash).setSizeBytes(sizeBytes).build()
    }
}
