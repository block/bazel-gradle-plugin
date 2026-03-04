package com.squareup.devtools.gradle.bazel.cache

import com.squareup.devtools.gradle.bazel.cache.client.ReapiClient
import com.squareup.devtools.gradle.bazel.cache.load.ArtifactReconstructor
import com.squareup.devtools.gradle.bazel.cache.model.ActionDigestMapper
import com.squareup.devtools.gradle.bazel.cache.store.ArtifactDeconstructor
import org.gradle.caching.BuildCacheEntryReader
import org.gradle.caching.BuildCacheEntryWriter
import org.gradle.caching.BuildCacheKey
import org.gradle.caching.BuildCacheService

/**
 * Gradle BuildCacheService implementation backed by REAPI.
 *
 * This is the main entry point for Gradle's build cache operations.
 */
class ReapiBuildCacheService(
    private val client: ReapiClient,
    private val deconstructor: ArtifactDeconstructor,
    private val reconstructor: ArtifactReconstructor,
) : BuildCacheService {

    private val logger = org.slf4j.LoggerFactory.getLogger(ReapiBuildCacheService::class.java)

    override fun load(key: BuildCacheKey, reader: BuildCacheEntryReader): Boolean {
        val actionDigest = ActionDigestMapper.toActionDigest(key)

        return try {
            logger.debug("Attempting to load from REAPI cache: actionDigest={}", actionDigest.hash)
            val result = reconstructor.reconstructAndDownload(actionDigest, reader)
            if (result) {
                logger.debug("Cache HIT for actionDigest={}", actionDigest.hash)
            } else {
                logger.debug("Cache MISS for actionDigest={}", actionDigest.hash)
            }
            result
        } catch (e: Exception) {
            logger.warn("Failed to load from REAPI cache: {}", e.message)
            logger.debug("REAPI cache load exception", e)
            false
        }
    }

    override fun store(key: BuildCacheKey, writer: BuildCacheEntryWriter) {
        val actionDigest = ActionDigestMapper.toActionDigest(key)

        try {
            logger.debug("Storing to REAPI cache: actionDigest={}", actionDigest.hash)
            deconstructor.deconstructAndUpload(actionDigest, writer)
            logger.debug("Successfully stored to REAPI cache: actionDigest={}", actionDigest.hash)
        } catch (e: Exception) {
            logger.warn("Failed to store to REAPI cache: {}", e.message)
            logger.debug("REAPI cache store exception", e)
        }
    }

    override fun close() {
        client.close()
    }
}
