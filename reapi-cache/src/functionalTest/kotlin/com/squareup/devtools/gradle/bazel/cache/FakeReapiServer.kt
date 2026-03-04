package com.squareup.devtools.gradle.bazel.cache

import build.bazel.remote.execution.v2.*
import com.google.protobuf.ByteString
import io.grpc.Status
import io.grpc.stub.StreamObserver
import java.util.concurrent.ConcurrentHashMap

/**
 * Fake in-memory REAPI server for testing.
 *
 * Implements ContentAddressableStorage and ActionCache services.
 */
class FakeReapiServer {

    private val cas = ConcurrentHashMap<String, ByteString>()
    private val actionCache = ConcurrentHashMap<String, ActionResult>()

    /** ContentAddressableStorage service implementation. */
    val casService =
        object : ContentAddressableStorageGrpc.ContentAddressableStorageImplBase() {

            override fun findMissingBlobs(
                request: FindMissingBlobsRequest,
                responseObserver: StreamObserver<FindMissingBlobsResponse>,
            ) {
                val missing =
                    request.blobDigestsList.filter { digest -> !cas.containsKey(digest.hash) }

                responseObserver.onNext(
                    FindMissingBlobsResponse.newBuilder().addAllMissingBlobDigests(missing).build()
                )
                responseObserver.onCompleted()
            }

            override fun batchUpdateBlobs(
                request: BatchUpdateBlobsRequest,
                responseObserver: StreamObserver<BatchUpdateBlobsResponse>,
            ) {
                val responseBuilder = BatchUpdateBlobsResponse.newBuilder()

                request.requestsList.forEach { req ->
                    // Validate digest
                    if (req.digest.hash.isEmpty()) {
                        responseBuilder.addResponses(
                            BatchUpdateBlobsResponse.Response.newBuilder()
                                .setDigest(req.digest)
                                .setStatus(
                                    com.google.rpc.Status.newBuilder()
                                        .setCode(com.google.rpc.Code.INVALID_ARGUMENT_VALUE)
                                        .setMessage("Invalid zero-length SHA256 hash")
                                        .build()
                                )
                                .build()
                        )
                    } else {
                        cas[req.digest.hash] = req.data
                        responseBuilder.addResponses(
                            BatchUpdateBlobsResponse.Response.newBuilder()
                                .setDigest(req.digest)
                                .setStatus(
                                    com.google.rpc.Status.newBuilder()
                                        .setCode(com.google.rpc.Code.OK_VALUE)
                                        .build()
                                )
                                .build()
                        )
                    }
                }

                responseObserver.onNext(responseBuilder.build())
                responseObserver.onCompleted()
            }

            override fun batchReadBlobs(
                request: BatchReadBlobsRequest,
                responseObserver: StreamObserver<BatchReadBlobsResponse>,
            ) {
                val responseBuilder = BatchReadBlobsResponse.newBuilder()

                request.digestsList.forEach { digest ->
                    val data = cas[digest.hash]
                    if (data != null) {
                        responseBuilder.addResponses(
                            BatchReadBlobsResponse.Response.newBuilder()
                                .setDigest(digest)
                                .setData(data)
                                .setStatus(
                                    com.google.rpc.Status.newBuilder()
                                        .setCode(com.google.rpc.Code.OK_VALUE)
                                        .build()
                                )
                                .build()
                        )
                    }
                }

                responseObserver.onNext(responseBuilder.build())
                responseObserver.onCompleted()
            }
        }

    /** ActionCache service implementation. */
    val actionCacheService =
        object : ActionCacheGrpc.ActionCacheImplBase() {

            override fun getActionResult(
                request: GetActionResultRequest,
                responseObserver: StreamObserver<ActionResult>,
            ) {
                val result = actionCache[request.actionDigest.hash]

                if (result != null) {
                    responseObserver.onNext(result)
                    responseObserver.onCompleted()
                } else {
                    responseObserver.onError(
                        Status.NOT_FOUND.withDescription("ActionResult not found")
                            .asRuntimeException()
                    )
                }
            }

            override fun updateActionResult(
                request: UpdateActionResultRequest,
                responseObserver: StreamObserver<ActionResult>,
            ) {
                // Validate that the ActionResult doesn't have invalid digests
                val actionResult = request.actionResult

                // Check all digests in the ActionResult
                val hasInvalidDigest =
                    actionResult.outputDirectoriesList.any { dir ->
                        dir.treeDigest.hash.isEmpty()
                    } || actionResult.outputFilesList.any { file -> file.digest.hash.isEmpty() }

                if (hasInvalidDigest) {
                    responseObserver.onError(
                        Status.INVALID_ARGUMENT.withDescription("Invalid zero-length SHA256 hash")
                            .asRuntimeException()
                    )
                } else {
                    actionCache[request.actionDigest.hash] = actionResult
                    responseObserver.onNext(actionResult)
                    responseObserver.onCompleted()
                }
            }
        }

    /** Clears all stored data. */
    fun clear() {
        cas.clear()
        actionCache.clear()
    }

    /** Returns the number of blobs in CAS. */
    fun casSize() = cas.size

    /** Returns the number of ActionResults cached. */
    fun actionCacheSize() = actionCache.size

    /** Checks if a blob exists in CAS. */
    fun containsBlob(hash: String) = cas.containsKey(hash)

    /** Checks if an ActionResult exists in the cache. */
    fun containsActionResult(hash: String) = actionCache.containsKey(hash)
}
