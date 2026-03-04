package com.squareup.devtools.gradle.bazel.cache.client

import build.bazel.remote.execution.v2.*
import com.google.protobuf.ByteString
import io.grpc.ManagedChannel
import io.grpc.ManagedChannelBuilder
import io.grpc.Metadata
import io.grpc.StatusRuntimeException
import io.grpc.stub.MetadataUtils
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking

/**
 * gRPC-based implementation of ReapiClient.
 *
 * @param endpoint REAPI server endpoint (e.g., "grpcs://cache.example.com:443")
 * @param instanceName Optional instance name for multi-tenant servers (defaults to "")
 * @param credentials Optional credentials for authentication
 * @param bytestreamThreshold Size threshold (bytes) for using ByteStream instead of batch
 *   operations (default: 2MB)
 * @param maxConcurrentRequests Maximum number of parallel gRPC requests (default: 6)
 */
class ReapiGrpcClient(
    endpoint: String,
    private val instanceName: String = "",
    credentials: ReapiCredentials = ReapiCredentials.EMPTY,
    internal val bytestreamThreshold: Long = 2 * 1024 * 1024, // 2MB (exposed for streaming)
    private val maxConcurrentRequests: Int = 6,
    private val maxGrpcMessageSize: Long = 4 * 1024 * 1024, // 4MB
) : ReapiClient {

    private val channel: ManagedChannel
    private val actionCacheStub: ActionCacheGrpc.ActionCacheBlockingStub
    private val casStub: ContentAddressableStorageGrpc.ContentAddressableStorageBlockingStub
    internal val byteStreamClient: ByteStreamClient // Exposed for streaming large files

    init {
        val uri = URI.create(endpoint)
        val useTls = uri.scheme == "grpcs"
        val host = uri.host ?: "localhost"
        val port = if (uri.port > 0) uri.port else (if (useTls) 443 else 80)

        // Configure retry policy for transient failures
        val serviceConfig =
            mapOf(
                "methodConfig" to
                    listOf(
                        mapOf(
                            "name" to
                                listOf(mapOf<String, String>()), // Apply to all services/methods
                            "retryPolicy" to
                                mapOf(
                                    "maxAttempts" to 3.0, // Must be Double
                                    "initialBackoff" to "0.5s",
                                    "maxBackoff" to "10s",
                                    "backoffMultiplier" to 2.0,
                                    "retryableStatusCodes" to
                                        listOf(
                                            "UNAVAILABLE",
                                            "DEADLINE_EXCEEDED",
                                            "RESOURCE_EXHAUSTED",
                                        ),
                                ),
                        )
                    )
            )

        // Build channel with TLS, retry support, and message size limits
        val channelBuilder =
            ManagedChannelBuilder.forAddress(host, port)
                .defaultServiceConfig(serviceConfig)
                .enableRetry()
                .maxInboundMessageSize(maxGrpcMessageSize.toInt())
                .also {
                    if (useTls) {
                        it.useTransportSecurity()
                    } else {
                        it.usePlaintext()
                    }
                }

        channel = channelBuilder.build()

        // Create stubs with credentials if provided
        val metadata = Metadata()
        credentials.headers.forEach { (name, value) ->
            metadata.put(Metadata.Key.of(name, Metadata.ASCII_STRING_MARSHALLER), value)
        }

        actionCacheStub =
            if (credentials.headers.isNotEmpty()) {
                ActionCacheGrpc.newBlockingStub(channel)
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata))
            } else {
                ActionCacheGrpc.newBlockingStub(channel)
            }

        casStub =
            if (credentials.headers.isNotEmpty()) {
                ContentAddressableStorageGrpc.newBlockingStub(channel)
                    .withInterceptors(MetadataUtils.newAttachHeadersInterceptor(metadata))
            } else {
                ContentAddressableStorageGrpc.newBlockingStub(channel)
            }

        byteStreamClient = ByteStreamClient(channel, instanceName)
    }

    override fun getActionResult(actionDigest: Digest): ActionResult? {
        return try {
            val request =
                GetActionResultRequest.newBuilder()
                    .setInstanceName(instanceName)
                    .setActionDigest(actionDigest)
                    .build()

            actionCacheStub.getActionResult(request)
        } catch (e: StatusRuntimeException) {
            // NOT_FOUND is expected when cache miss
            if (e.status.code == io.grpc.Status.Code.NOT_FOUND) {
                null
            } else {
                throw e
            }
        }
    }

    override fun updateActionResult(actionDigest: Digest, actionResult: ActionResult) {
        val request =
            UpdateActionResultRequest.newBuilder()
                .setInstanceName(instanceName)
                .setActionDigest(actionDigest)
                .setActionResult(actionResult)
                .build()

        actionCacheStub.updateActionResult(request)
    }

    override fun batchReadBlobs(digests: List<Digest>): Map<Digest, ByteArray> {
        if (digests.isEmpty()) return emptyMap()

        // Split into small and large blobs
        val (largeBlobs, smallBlobs) = digests.partition { it.sizeBytes > bytestreamThreshold }

        return runBlocking(Dispatchers.IO) {
            val result = mutableMapOf<Digest, ByteArray>()

            // Download small blobs in parallel batches
            if (smallBlobs.isNotEmpty()) {
                val batches = splitIntoBatches(smallBlobs)

                batches.chunked(maxConcurrentRequests).forEach { chunk ->
                    val batchResults =
                        chunk
                            .map { batch -> async { downloadBatch(batch) } }
                            .awaitAll() // Fail fast - any exception propagates immediately

                    batchResults.forEach { result.putAll(it) }
                }
            }

            // Download large blobs in parallel via ByteStream
            if (largeBlobs.isNotEmpty()) {
                largeBlobs.chunked(maxConcurrentRequests).forEach { chunk ->
                    val downloads =
                        chunk
                            .map { digest -> async { digest to byteStreamClient.read(digest) } }
                            .awaitAll() // Fail fast

                    downloads.forEach { (digest, data) -> result[digest] = data }
                }
            }

            result
        }
    }

    override fun batchUpdateBlobs(blobs: Map<Digest, ByteArray>) {
        if (blobs.isEmpty()) return

        // Find which blobs are missing first to avoid uploading duplicates
        val missingDigests = findMissingBlobs(blobs.keys.toList()).toSet()
        val blobsToUpload = blobs.filterKeys { it in missingDigests }

        if (blobsToUpload.isEmpty()) return

        // Split into small and large blobs
        val (largeBlobs, smallBlobs) =
            blobsToUpload.entries.partition { it.key.sizeBytes > bytestreamThreshold }

        runBlocking(Dispatchers.IO) {
            // Upload small blobs in parallel batches
            if (smallBlobs.isNotEmpty()) {
                val smallBlobsMap = smallBlobs.associate { it.key to it.value }
                val batches = splitIntoBatchesBySize(smallBlobsMap)

                batches.chunked(maxConcurrentRequests).forEach { chunk ->
                    chunk
                        .map { batch -> async { uploadBatch(batch) } }
                        .awaitAll() // Fail fast - any exception propagates immediately
                }
            }

            // Upload large blobs in parallel via ByteStream
            if (largeBlobs.isNotEmpty()) {
                largeBlobs.chunked(maxConcurrentRequests).forEach { chunk ->
                    chunk
                        .map { (digest, data) -> async { byteStreamClient.write(digest, data) } }
                        .awaitAll() // Fail fast
                }
            }
        }
    }

    override fun findMissingBlobs(digests: List<Digest>): List<Digest> {
        if (digests.isEmpty()) return emptyList()

        val request =
            FindMissingBlobsRequest.newBuilder()
                .setInstanceName(instanceName)
                .addAllBlobDigests(digests)
                .build()

        val response = casStub.findMissingBlobs(request)
        return response.missingBlobDigestsList
    }

    override fun close() {
        channel.shutdown()
        channel.awaitTermination(5, TimeUnit.SECONDS)
    }

    /** Splits digests into batches, ensuring each batch stays under the bytestream threshold. */
    private fun splitIntoBatches(digests: List<Digest>): List<List<Digest>> {
        val batches = mutableListOf<List<Digest>>()
        var currentBatch = mutableListOf<Digest>()
        var currentSize = 0L

        digests.forEach { digest ->
            if (currentSize + digest.sizeBytes > bytestreamThreshold && currentBatch.isNotEmpty()) {
                batches.add(currentBatch)
                currentBatch = mutableListOf()
                currentSize = 0L
            }
            currentBatch.add(digest)
            currentSize += digest.sizeBytes
        }

        if (currentBatch.isNotEmpty()) {
            batches.add(currentBatch)
        }

        return batches
    }

    /** Splits blob map into batches, ensuring each batch stays under the bytestream threshold. */
    private fun splitIntoBatchesBySize(
        blobs: Map<Digest, ByteArray>
    ): List<Map<Digest, ByteArray>> {
        val batches = mutableListOf<Map<Digest, ByteArray>>()
        var currentBatch = mutableMapOf<Digest, ByteArray>()
        var currentSize = 0L

        blobs.forEach { (digest, data) ->
            if (currentSize + data.size > bytestreamThreshold && currentBatch.isNotEmpty()) {
                batches.add(currentBatch)
                currentBatch = mutableMapOf()
                currentSize = 0L
            }
            currentBatch[digest] = data
            currentSize += data.size
        }

        if (currentBatch.isNotEmpty()) {
            batches.add(currentBatch)
        }

        return batches
    }

    /** Downloads a single batch of blobs. */
    private fun downloadBatch(digests: List<Digest>): Map<Digest, ByteArray> {
        val request =
            BatchReadBlobsRequest.newBuilder()
                .setInstanceName(instanceName)
                .addAllDigests(digests)
                .build()

        val response = casStub.batchReadBlobs(request)

        return response.responsesList
            .filter { it.status.code == 0 }
            .associate { it.digest to it.data.toByteArray() }
    }

    /** Uploads a single batch of blobs. */
    private fun uploadBatch(blobs: Map<Digest, ByteArray>) {
        val requestBuilder = BatchUpdateBlobsRequest.newBuilder().setInstanceName(instanceName)

        blobs.forEach { (digest, data) ->
            requestBuilder.addRequests(
                BatchUpdateBlobsRequest.Request.newBuilder()
                    .setDigest(digest)
                    .setData(ByteString.copyFrom(data))
                    .build()
            )
        }

        val response = casStub.batchUpdateBlobs(requestBuilder.build())

        // Check for failures - fail fast
        response.responsesList.forEach { resp ->
            if (resp.status.code != 0) {
                throw RuntimeException(
                    "Failed to upload blob ${resp.digest.hash}: ${resp.status.message}"
                )
            }
        }
    }
}
