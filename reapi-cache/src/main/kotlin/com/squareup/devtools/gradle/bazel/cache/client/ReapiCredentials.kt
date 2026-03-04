package com.squareup.devtools.gradle.bazel.cache.client

/**
 * Configuration for static credentials to use with REAPI requests.
 *
 * Follows the pattern of Bazel credential helpers, where credentials are passed as HTTP headers.
 *
 * Common patterns:
 * - Authorization: Bearer <token>
 * - Authorization: Basic <base64>
 * - X-API-Key: <key>
 */
data class ReapiCredentials(
    /**
     * HTTP headers to include in all REAPI requests. Keys are header names, values are header
     * values.
     */
    val headers: Map<String, String> = emptyMap()
) {
    companion object {
        val EMPTY = ReapiCredentials()

        /** Creates credentials with a Bearer token. */
        fun bearer(token: String) =
            ReapiCredentials(headers = mapOf("Authorization" to "Bearer $token"))

        /** Creates credentials with a custom header. */
        fun customHeader(name: String, value: String) =
            ReapiCredentials(headers = mapOf(name to value))
    }
}
