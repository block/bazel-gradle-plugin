package com.squareup.devtools.gradle.bazel.cache

import com.squareup.devtools.gradle.bazel.cache.client.ReapiCredentials
import com.squareup.devtools.gradle.bazel.cache.client.ReapiGrpcClient
import com.squareup.devtools.gradle.bazel.cache.load.ArtifactReconstructor
import com.squareup.devtools.gradle.bazel.cache.load.DeterministicArchiveWriter
import com.squareup.devtools.gradle.bazel.cache.load.MerkleTreeResolver
import com.squareup.devtools.gradle.bazel.cache.store.ArtifactDeconstructor
import com.squareup.devtools.gradle.bazel.cache.store.MerkleTreeBuilder
import org.gradle.caching.BuildCacheService
import org.gradle.caching.BuildCacheServiceFactory

/**
 * Factory for creating ReapiBuildCacheService instances.
 *
 * This is invoked by Gradle when the cache is configured.
 */
class ReapiBuildCacheServiceFactory : BuildCacheServiceFactory<ReapiBuildCache> {

    override fun createBuildCacheService(
        config: ReapiBuildCache,
        describer: BuildCacheServiceFactory.Describer,
    ): BuildCacheService {
        // Validate configuration
        val endpoint =
            config.endpoint
                ?: throw IllegalArgumentException("REAPI cache endpoint must be configured")

        describer
            .type("REAPI")
            .config("endpoint", endpoint)
            .config("instanceName", config.instanceName)

        val credentials = buildCredentials(config.credentialsFile)

        val client =
            ReapiGrpcClient(
                endpoint = endpoint,
                instanceName = config.instanceName,
                credentials = credentials,
                maxConcurrentRequests = config.maxConcurrentRequests,
                maxGrpcMessageSize = config.maxGrpcMessageSize,
            )

        val treeBuilder = MerkleTreeBuilder()
        val treeResolver = MerkleTreeResolver()
        val archiveWriter = DeterministicArchiveWriter()

        val deconstructor =
            ArtifactDeconstructor(
                client,
                treeBuilder,
                client.bytestreamThreshold,
                client.byteStreamClient,
                config.maxGrpcMessageSize,
            )
        val reconstructor =
            ArtifactReconstructor(
                client,
                treeResolver,
                archiveWriter,
                client.bytestreamThreshold,
                client.byteStreamClient,
            )

        return ReapiBuildCacheService(client, deconstructor, reconstructor)
    }

    /**
     * Builds credentials from environment variables, system properties, or file.
     *
     * Priority order (env vars take precedence to allow CI override):
     * 1. BAZEL_CACHE_AUTH_HEADER env var (full header value)
     * 2. BAZEL_CACHE_TOKEN env var (auto-prefixed with "Bearer ")
     * 3. bazelCacheAuthHeader system property
     * 4. bazelCacheToken system property
     * 5. credentialsFile (if configured)
     * 6. No credentials
     */
    private fun buildCredentials(credentialsFile: String?): ReapiCredentials {
        // Check environment variables first (highest priority for CI)
        System.getenv("BAZEL_CACHE_AUTH_HEADER")?.let {
            return ReapiCredentials(headers = mapOf("Authorization" to it))
        }

        System.getenv("BAZEL_CACHE_TOKEN")?.let {
            return ReapiCredentials.bearer(it)
        }

        // Check system properties
        System.getProperty("bazelCacheAuthHeader")?.let {
            return ReapiCredentials(headers = mapOf("Authorization" to it))
        }

        System.getProperty("bazelCacheToken")?.let {
            return ReapiCredentials.bearer(it)
        }

        // Check credentials file last (can be overridden by env vars)
        if (credentialsFile != null) {
            val file = java.io.File(credentialsFile)
            if (file.exists() && file.canRead()) {
                val content = file.readText().trim()
                if (content.isNotEmpty()) {
                    return if (content.contains(":") || content.startsWith("Bearer ")) {
                        ReapiCredentials(headers = mapOf("Authorization" to content))
                    } else {
                        ReapiCredentials.bearer(content)
                    }
                }
            }
        }

        return ReapiCredentials.EMPTY
    }
}
