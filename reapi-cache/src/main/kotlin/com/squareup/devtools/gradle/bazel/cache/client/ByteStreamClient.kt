package com.squareup.devtools.gradle.bazel.cache.client

import build.bazel.remote.execution.v2.Digest
import com.google.bytestream.ByteStreamGrpc
import com.google.bytestream.ByteStreamProto
import com.google.protobuf.ByteString
import com.squareup.devtools.gradle.bazel.cache.store.SpooledBlob
import io.grpc.ManagedChannel
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.*

/**
 * Client for ByteStream API operations (large blob upload/download).
 *
 * Used when blobs exceed the batch operation size limits (typically >2-4MB).
 */
class ByteStreamClient(private val channel: ManagedChannel, private val instanceName: String = "") {
    companion object {
        /** Chunk size for streaming operations (1MB). */
        private const val CHUNK_SIZE = 1024 * 1024
    }

    private val byteStreamStub = ByteStreamGrpc.newBlockingStub(channel)

    /** Uploads a SpooledBlob using ByteStream Write. */
    fun uploadBlob(blob: SpooledBlob) {
        val resourceName = buildWriteResourceName(UUID.randomUUID().toString(), blob.digest)

        val writeClient = ByteStreamGrpc.newStub(channel)
        val responseObserver =
            object : io.grpc.stub.StreamObserver<ByteStreamProto.WriteResponse> {
                override fun onNext(value: ByteStreamProto.WriteResponse) {}

                override fun onError(t: Throwable) {
                    throw RuntimeException("ByteStream write failed for ${blob.digest.hash}", t)
                }

                override fun onCompleted() {}
            }

        val requestObserver = writeClient.write(responseObserver)

        try {
            blob.newInputStream().use { dataStream ->
                val buffer = ByteArray(CHUNK_SIZE)
                var offset = 0L

                var bytesRead = dataStream.read(buffer)
                while (bytesRead != -1) {
                    val request =
                        ByteStreamProto.WriteRequest.newBuilder()
                            .setResourceName(resourceName)
                            .setWriteOffset(offset)
                            .setData(ByteString.copyFrom(buffer, 0, bytesRead))
                            .setFinishWrite(offset + bytesRead >= blob.digest.sizeBytes)
                            .build()

                    requestObserver.onNext(request)
                    offset += bytesRead
                    bytesRead = dataStream.read(buffer)
                }
            }

            requestObserver.onCompleted()
        } catch (e: Exception) {
            requestObserver.onError(e)
            throw e
        }
    }

    /** Uploads a blob using ByteStream Write. */
    fun write(digest: Digest, data: ByteArray) {
        val uuid = UUID.randomUUID().toString()
        val resourceName = buildWriteResourceName(uuid, digest)

        val writeClient = ByteStreamGrpc.newStub(channel)
        val responseObserver =
            object : io.grpc.stub.StreamObserver<ByteStreamProto.WriteResponse> {
                override fun onNext(value: ByteStreamProto.WriteResponse) {}

                override fun onError(t: Throwable) {
                    throw RuntimeException("ByteStream write failed for ${digest.hash}", t)
                }

                override fun onCompleted() {}
            }

        val requestObserver = writeClient.write(responseObserver)

        try {
            var offset = 0L
            val inputStream = data.inputStream()

            while (offset < data.size) {
                val chunkSize = minOf(CHUNK_SIZE, data.size - offset.toInt())
                val chunk = ByteArray(chunkSize)
                inputStream.read(chunk)

                val request =
                    ByteStreamProto.WriteRequest.newBuilder()
                        .setResourceName(resourceName)
                        .setWriteOffset(offset)
                        .setData(ByteString.copyFrom(chunk))
                        .setFinishWrite(offset + chunkSize >= data.size)
                        .build()

                requestObserver.onNext(request)
                offset += chunkSize
            }

            requestObserver.onCompleted()
        } catch (e: Exception) {
            requestObserver.onError(e)
            throw e
        }
    }

    /**
     * Uploads a blob from a file using ByteStream Write.
     *
     * Reads file in chunks for constant memory usage. Digest must already be computed.
     */
    fun writeFromFile(digest: Digest, filePath: Path) {
        val uuid = UUID.randomUUID().toString()
        val resourceName = buildWriteResourceName(uuid, digest)

        val writeClient = ByteStreamGrpc.newStub(channel)
        val responseObserver =
            object : io.grpc.stub.StreamObserver<ByteStreamProto.WriteResponse> {
                override fun onNext(value: ByteStreamProto.WriteResponse) {}

                override fun onError(t: Throwable) {
                    throw RuntimeException("ByteStream write failed for ${digest.hash}", t)
                }

                override fun onCompleted() {}
            }

        val requestObserver = writeClient.write(responseObserver)

        try {
            Files.newInputStream(filePath).use { inputStream ->
                var offset = 0L
                val buffer = ByteArray(CHUNK_SIZE)
                var bytesRead = inputStream.read(buffer)

                while (bytesRead > 0) {
                    val chunk = buffer.copyOf(bytesRead)
                    val request =
                        ByteStreamProto.WriteRequest.newBuilder()
                            .setResourceName(resourceName)
                            .setWriteOffset(offset)
                            .setData(ByteString.copyFrom(chunk))
                            .setFinishWrite(offset + bytesRead >= digest.sizeBytes)
                            .build()

                    requestObserver.onNext(request)
                    offset += bytesRead
                    bytesRead = inputStream.read(buffer)
                }
            }

            requestObserver.onCompleted()
        } catch (e: Exception) {
            requestObserver.onError(e)
            throw e
        }
    }

    /**
     * Downloads a blob using ByteStream Read.
     *
     * Collects chunks dynamically as they arrive, then combines into final array.
     */
    fun read(digest: Digest): ByteArray {
        val resourceName = buildReadResourceName(digest)

        val request =
            ByteStreamProto.ReadRequest.newBuilder()
                .setResourceName(resourceName)
                .setReadOffset(0)
                .setReadLimit(0) // 0 means read all
                .build()

        // Collect chunks as they arrive (don't pre-allocate full size)
        val chunks = mutableListOf<ByteArray>()
        var totalSize = 0

        val responseIterator = byteStreamStub.read(request)

        while (responseIterator.hasNext()) {
            val response = responseIterator.next()
            val chunk = response.data.toByteArray()
            chunks.add(chunk)
            totalSize += chunk.size
        }

        // Combine chunks into final array
        val output = ByteArray(totalSize)
        var offset = 0
        chunks.forEach { chunk ->
            chunk.copyInto(output, offset)
            offset += chunk.size
        }

        return output
    }

    /**
     * Downloads a blob using ByteStream Read, returning an InputStream for streaming.
     *
     * Streams data on-demand without materializing full blob in memory. Caller must consume and
     * close the returned stream.
     */
    fun readStream(digest: Digest): InputStream {
        val resourceName = buildReadResourceName(digest)

        val request =
            ByteStreamProto.ReadRequest.newBuilder()
                .setResourceName(resourceName)
                .setReadOffset(0)
                .setReadLimit(0) // 0 means read all
                .build()

        val responseIterator = byteStreamStub.read(request)

        // Return an InputStream that pulls chunks on-demand from the iterator
        return object : InputStream() {
            private var currentChunk: ByteArray? = null
            private var chunkOffset = 0

            override fun read(): Int {
                if (currentChunk == null || chunkOffset >= currentChunk!!.size) {
                    // Need next chunk
                    if (!responseIterator.hasNext()) {
                        return -1 // EOF
                    }
                    val response = responseIterator.next()
                    currentChunk = response.data.toByteArray()
                    chunkOffset = 0
                }

                return currentChunk!![chunkOffset++].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0

                // Check if we need a new chunk
                if (currentChunk == null || chunkOffset >= currentChunk!!.size) {
                    if (!responseIterator.hasNext()) {
                        return -1 // EOF
                    }
                    val response = responseIterator.next()
                    currentChunk = response.data.toByteArray()
                    chunkOffset = 0
                }

                // Copy from current chunk
                val bytesToCopy = minOf(len, currentChunk!!.size - chunkOffset)
                currentChunk!!.copyInto(b, off, chunkOffset, chunkOffset + bytesToCopy)
                chunkOffset += bytesToCopy

                return bytesToCopy
            }
        }
    }

    /**
     * Builds the resource name for ByteStream Write. Format:
     * {instance_name}/uploads/{uuid}/blobs/{hash}/{size}
     */
    private fun buildWriteResourceName(uuid: String, digest: Digest): String {
        val prefix = if (instanceName.isEmpty()) "" else "$instanceName/"
        return "${prefix}uploads/$uuid/blobs/${digest.hash}/${digest.sizeBytes}"
    }

    /**
     * Builds the resource name for ByteStream Read.
     *
     * Format: `{instance_name}/blobs/{hash}/{size}`
     */
    private fun buildReadResourceName(digest: Digest): String {
        val prefix = if (instanceName.isEmpty()) "" else "$instanceName/"
        return "${prefix}blobs/${digest.hash}/${digest.sizeBytes}"
    }
}
