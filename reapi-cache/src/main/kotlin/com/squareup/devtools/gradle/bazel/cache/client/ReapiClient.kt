package com.squareup.devtools.gradle.bazel.cache.client

import build.bazel.remote.execution.v2.ActionResult
import build.bazel.remote.execution.v2.Digest
import java.io.Closeable

/**
 * Interface for interacting with a Bazel Remote Execution API (REAPI) server.
 *
 * Provides high-level operations for ActionCache and ContentAddressableStorage, abstracting away
 * gRPC details and retry logic.
 */
interface ReapiClient : Closeable {

    /**
     * Retrieves an ActionResult from the ActionCache.
     *
     * @param actionDigest The digest of the action to look up
     * @return The ActionResult if found, null otherwise
     */
    fun getActionResult(actionDigest: Digest): ActionResult?

    /**
     * Stores an ActionResult in the ActionCache.
     *
     * @param actionDigest The digest of the action
     * @param actionResult The result to store
     */
    fun updateActionResult(actionDigest: Digest, actionResult: ActionResult)

    /**
     * Reads multiple blobs from the CAS in a single batch operation.
     *
     * @param digests List of digests to fetch
     * @return Map of digest to blob content (missing blobs are omitted)
     */
    fun batchReadBlobs(digests: List<Digest>): Map<Digest, ByteArray>

    /**
     * Writes multiple blobs to the CAS in a single batch operation.
     *
     * Only uploads blobs that don't already exist in the CAS.
     *
     * @param blobs Map of digest to blob content
     */
    fun batchUpdateBlobs(blobs: Map<Digest, ByteArray>)

    /**
     * Finds which blobs from the given list are missing from the CAS.
     *
     * @param digests List of digests to check
     * @return List of digests that are not present in the CAS
     */
    fun findMissingBlobs(digests: List<Digest>): List<Digest>
}
