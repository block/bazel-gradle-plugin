package com.squareup.devtools.gradle.bazel.cache.store

import build.bazel.remote.execution.v2.Digest
import java.io.InputStream

/**
 * Represents a spooled blob whose digest is known and content is available as a rewindable
 * InputStream.
 *
 * The blob may be stored in memory or on disk depending on size. Implements AutoCloseable to ensure
 * resources (especially temp files) are cleaned up.
 */
interface SpooledBlob : AutoCloseable {
    val digest: Digest

    /** Returns a new stream to read the blob's content from the beginning. */
    fun newInputStream(): InputStream
}
