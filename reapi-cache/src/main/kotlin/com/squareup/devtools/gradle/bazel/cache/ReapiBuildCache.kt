package com.squareup.devtools.gradle.bazel.cache

import org.gradle.caching.configuration.AbstractBuildCache

/**
 * Configuration for REAPI build cache.
 *
 * Usage in settings.gradle.kts:
 * ```
 * plugins {
 *     id("com.squareup.devtools.gradle.bazel")
 * }
 *
 * buildCache {
 *     remote<com.squareup.devtools.gradle.bazel.cache.ReapiBuildCache> {
 *         endpoint = "grpc://cache.example.com:9092"
 *         instanceName = ""  // optional
 *         isPush = true
 *     }
 * }
 * ```
 *
 * Authentication is configured via environment variables or system properties:
 * - Environment: BAZEL_CACHE_AUTH_HEADER or BAZEL_CACHE_TOKEN
 * - System properties: systemProp.bazelCacheAuthHeader or systemProp.bazelCacheToken in
 *   gradle.properties (outside version control)
 */
abstract class ReapiBuildCache : AbstractBuildCache() {

    /**
     * REAPI server endpoint. Supports:
     * - grpc://host:port (plaintext)
     * - grpcs://host:port (TLS)
     */
    var endpoint: String? = null

    /** Optional instance name for multi-tenant REAPI servers. Defaults to empty string. */
    var instanceName: String = ""

    /**
     * Path to file containing credentials (token or auth header). If set, overrides environment
     * variables and system properties. File should contain a single line with either a token or
     * full Authorization header value.
     */
    var credentialsFile: String? = null

    /**
     * Maximum gRPC message size in bytes. This limits batch operations and is used to calculate the
     * max batch size. Default: 4MB (typical gRPC default).
     */
    var maxGrpcMessageSize: Long = 4 * 1024 * 1024

    /**
     * Maximum number of concurrent gRPC requests for parallel operations. Higher values improve
     * performance with many small files but use more resources. Defaults to 6.
     */
    var maxConcurrentRequests: Int = 6
}
