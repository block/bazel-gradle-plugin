package com.squareup.devtools.gradle.bazel.cache

import build.bazel.remote.execution.v2.Digest
import com.squareup.devtools.gradle.bazel.cache.client.ReapiClient
import io.grpc.ManagedChannel
import org.gradle.caching.BuildCacheKey

/** Creates a ReapiClient wrapper for testing with in-process gRPC channels. */
fun createTestClient(channel: ManagedChannel): ReapiClient {
    return object : ReapiClient {
        private val casStub =
            build.bazel.remote.execution.v2.ContentAddressableStorageGrpc.newBlockingStub(channel)
        private val actionCacheStub =
            build.bazel.remote.execution.v2.ActionCacheGrpc.newBlockingStub(channel)

        override fun getActionResult(actionDigest: Digest) =
            try {
                actionCacheStub.getActionResult(
                    build.bazel.remote.execution.v2.GetActionResultRequest.newBuilder()
                        .setActionDigest(actionDigest)
                        .build()
                )
            } catch (e: io.grpc.StatusRuntimeException) {
                if (e.status.code == io.grpc.Status.Code.NOT_FOUND) null else throw e
            }

        override fun updateActionResult(
            actionDigest: Digest,
            actionResult: build.bazel.remote.execution.v2.ActionResult,
        ) {
            actionCacheStub.updateActionResult(
                build.bazel.remote.execution.v2.UpdateActionResultRequest.newBuilder()
                    .setActionDigest(actionDigest)
                    .setActionResult(actionResult)
                    .build()
            )
        }

        override fun batchReadBlobs(digests: List<Digest>) =
            if (digests.isEmpty()) emptyMap()
            else {
                val response =
                    casStub.batchReadBlobs(
                        build.bazel.remote.execution.v2.BatchReadBlobsRequest.newBuilder()
                            .addAllDigests(digests)
                            .build()
                    )
                response.responsesList
                    .filter { it.status.code == 0 }
                    .associate { it.digest to it.data.toByteArray() }
            }

        override fun batchUpdateBlobs(blobs: Map<Digest, ByteArray>) {
            if (blobs.isEmpty()) return
            val requestBuilder =
                build.bazel.remote.execution.v2.BatchUpdateBlobsRequest.newBuilder()
            blobs.forEach { (digest, data) ->
                requestBuilder.addRequests(
                    build.bazel.remote.execution.v2.BatchUpdateBlobsRequest.Request.newBuilder()
                        .setDigest(digest)
                        .setData(com.google.protobuf.ByteString.copyFrom(data))
                        .build()
                )
            }
            casStub.batchUpdateBlobs(requestBuilder.build())
        }

        override fun findMissingBlobs(digests: List<Digest>) =
            if (digests.isEmpty()) emptyList()
            else {
                val response =
                    casStub.findMissingBlobs(
                        build.bazel.remote.execution.v2.FindMissingBlobsRequest.newBuilder()
                            .addAllBlobDigests(digests)
                            .build()
                    )
                response.missingBlobDigestsList
            }

        override fun close() {}
    }
}

/** Creates a mock BuildCacheKey for testing. */
fun createMockBuildCacheKey(hash: String): BuildCacheKey {
    return object : BuildCacheKey {
        override fun getHashCode() = hash

        override fun toByteArray() = hash.toByteArray()
    }
}
