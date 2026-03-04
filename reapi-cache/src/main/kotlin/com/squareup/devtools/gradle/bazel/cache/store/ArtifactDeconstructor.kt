package com.squareup.devtools.gradle.bazel.cache.store

import build.bazel.remote.execution.v2.ActionResult
import build.bazel.remote.execution.v2.Digest
import com.google.common.hash.Hashing
import com.google.common.io.ByteStreams
import com.squareup.devtools.gradle.bazel.cache.client.ReapiClient
import com.squareup.devtools.gradle.bazel.cache.model.DigestUtil
import com.squareup.devtools.gradle.bazel.cache.model.FileNodeInfo
import java.io.*
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.gradle.caching.BuildCacheEntryWriter

/**
 * Deconstructs a Gradle build artifact into individual files and uploads them to REAPI CAS.
 *
 * Streams archive from Gradle to minimize memory usage. Large files uploaded immediately via
 * ByteStream; small files batched for efficiency.
 */
class ArtifactDeconstructor(
    private val client: ReapiClient,
    private val treeBuilder: MerkleTreeBuilder = MerkleTreeBuilder(),
    private val bytestreamThreshold: Long = 2 * 1024 * 1024, // 2MB
    private val byteStreamClient:
        com.squareup.devtools.gradle.bazel.cache.client.ByteStreamClient? =
        null,
    private val maxGrpcMessageSize: Long = 4 * 1024 * 1024, // 4MB
) {

    companion object {
        /** Multiplier for max batch size relative to bytestreamThreshold. */
        private const val MAX_BATCH_SIZE_MULTIPLIER = 2
    }

    /**
     * Maximum batch size before uploading. Uses min of (2x threshold, maxGrpcMessageSize) to avoid
     * exceeding gRPC message limits.
     */
    private val maxBatchSize =
        minOf(bytestreamThreshold * MAX_BATCH_SIZE_MULTIPLIER, maxGrpcMessageSize)

    /**
     * Spools an InputStream to memory or disk based on size, computing digest incrementally.
     *
     * For files <= bytestreamThreshold: spools to memory For files > bytestreamThreshold: spools to
     * temp file
     */
    private fun spoolStream(inputStream: InputStream, expectedSize: Long): SpooledBlob {
        return if (expectedSize <= bytestreamThreshold) {
            spoolToMemory(inputStream, expectedSize)
        } else {
            spoolToDisk(inputStream, expectedSize)
        }
    }

    private fun spoolToMemory(inputStream: InputStream, expectedSize: Long): SpooledBlob {
        val hasher = Hashing.sha256().newHasher()
        val baos = ByteArrayOutputStream(expectedSize.toInt())
        val buffer = ByteArray(16 * 1024)
        var totalBytes = 0L

        val limitedStream = ByteStreams.limit(inputStream, expectedSize)

        var bytesRead = limitedStream.read(buffer)
        while (bytesRead != -1) {
            hasher.putBytes(buffer, 0, bytesRead)
            baos.write(buffer, 0, bytesRead)
            totalBytes += bytesRead
            bytesRead = limitedStream.read(buffer)
        }

        if (totalBytes != expectedSize) {
            throw IOException("Stream size mismatch: expected $expectedSize, got $totalBytes")
        }

        val finalBytes = baos.toByteArray()
        val hash = hasher.hash().toString()
        val digest = Digest.newBuilder().setHash(hash).setSizeBytes(totalBytes).build()

        return object : SpooledBlob {
            override val digest = digest

            override fun newInputStream(): InputStream = ByteArrayInputStream(finalBytes)

            override fun close() {}
        }
    }

    private fun spoolToDisk(inputStream: InputStream, expectedSize: Long): SpooledBlob {
        val tempFile = Files.createTempFile("reapi-spool-", ".tmp")
        val hasher = Hashing.sha256().newHasher()
        var totalBytes = 0L

        try {
            Files.newOutputStream(tempFile).use { fileOut ->
                val limitedStream = ByteStreams.limit(inputStream, expectedSize)
                val buffer = ByteArray(16 * 1024)

                var bytesRead = limitedStream.read(buffer)
                while (bytesRead != -1) {
                    hasher.putBytes(buffer, 0, bytesRead)
                    fileOut.write(buffer, 0, bytesRead)
                    totalBytes += bytesRead
                    bytesRead = limitedStream.read(buffer)
                }
            }

            if (totalBytes != expectedSize) {
                Files.deleteIfExists(tempFile)
                throw IOException("Stream size mismatch: expected $expectedSize, got $totalBytes")
            }

            val hash = hasher.hash().toString()
            val digest = Digest.newBuilder().setHash(hash).setSizeBytes(totalBytes).build()

            return object : SpooledBlob {
                override val digest = digest

                override fun newInputStream(): InputStream = Files.newInputStream(tempFile)

                override fun close() {
                    try {
                        Files.deleteIfExists(tempFile)
                    } catch (e: IOException) {
                        // Log but don't fail
                    }
                }
            }
        } catch (e: Exception) {
            Files.deleteIfExists(tempFile)
            throw e
        }
    }

    fun deconstructAndUpload(actionDigest: Digest, writer: BuildCacheEntryWriter) {
        val fileManifest = mutableListOf<FileNodeInfo>()
        val batchBuffer = mutableMapOf<Digest, ByteArray>()
        var batchSize = 0L

        // Stream archive from Gradle in background thread
        val pipedOut = PipedOutputStream()
        val pipedIn = PipedInputStream(pipedOut, 1024 * 1024) // 1MB buffer

        thread(name = "ArtifactDeconstructor-Stream") {
            try {
                writer.writeTo(pipedOut)
            } finally {
                pipedOut.close()
            }
        }

        // Extract and upload as we stream
        // Wrap in BufferedInputStream for mark/reset support
        val buffered = BufferedInputStream(pipedIn, 8192)
        val inputStream = if (isGzipped(buffered)) GZIPInputStream(buffered) else buffered
        TarArchiveInputStream(inputStream).use { tarIn ->
            var entry = tarIn.nextEntry

            while (entry != null) {
                if (entry.isDirectory) {
                    // Add directory entry (no blob to upload)
                    fileManifest.add(
                        FileNodeInfo(
                            path = entry.name,
                            digest = DigestUtil.createDigest("", 0),
                            isExecutable = false,
                            mode = entry.mode,
                        )
                    )
                } else {
                    val isExecutable = (entry.mode and 73) != 0 // 0o111

                    // Files >= bytestreamThreshold use ByteStream upload
                    if (entry.size >= bytestreamThreshold && byteStreamClient != null) {
                        flushBatch(batchBuffer)
                        batchSize = 0

                        // Spool to memory or disk based on size, computing digest
                        spoolStream(tarIn, entry.size).use { spooled ->
                            // Upload the spooled blob
                            byteStreamClient.uploadBlob(spooled)

                            // Add to manifest
                            fileManifest.add(
                                FileNodeInfo(
                                    path = entry.name,
                                    digest = spooled.digest,
                                    isExecutable = isExecutable,
                                    mode = entry.mode,
                                )
                            )
                        }
                    } else {
                        // IN-MEMORY PATH: Small file - read into memory and batch
                        val content = tarIn.readBytes()
                        val digest = DigestUtil.computeDigest(content)

                        // Add to manifest
                        fileManifest.add(
                            FileNodeInfo(
                                path = entry.name,
                                digest = digest,
                                isExecutable = isExecutable,
                                mode = entry.mode,
                            )
                        )

                        // Add to batch (deduplicated by digest)
                        if (!batchBuffer.containsKey(digest)) {
                            batchBuffer[digest] = content
                            batchSize += content.size

                            // Flush batch if it's getting large
                            if (batchSize >= maxBatchSize) {
                                flushBatch(batchBuffer)
                                batchSize = 0
                            }
                        }
                    }
                }

                entry = tarIn.nextEntry
            }
        }

        // Flush any remaining batched blobs
        flushBatch(batchBuffer)

        // Build Tree (manifest is small metadata)
        val tree = treeBuilder.buildTree(fileManifest)
        val treeBytes = tree.toByteArray()
        val treeDigest = DigestUtil.computeDigest(treeBytes)

        // Upload Tree blob
        client.batchUpdateBlobs(mapOf(treeDigest to treeBytes))

        // Store ActionResult (just points to Tree)
        val actionResult = buildActionResult(treeDigest)
        client.updateActionResult(actionDigest, actionResult)
    }

    /** Uploads a batch of blobs and clears the buffer. */
    private fun flushBatch(batchBuffer: MutableMap<Digest, ByteArray>) {
        if (batchBuffer.isNotEmpty()) {
            client.batchUpdateBlobs(batchBuffer.toMap())
            batchBuffer.clear()
        }
    }

    /** Checks if the input stream contains GZIP-compressed data. */
    private fun isGzipped(inputStream: InputStream): Boolean {
        inputStream.mark(2)
        val header = ByteArray(2)
        val bytesRead = inputStream.read(header)
        inputStream.reset()
        return bytesRead == 2 && header[0] == 0x1F.toByte() && header[1] == 0x8B.toByte()
    }

    /**
     * Builds an ActionResult that stores the Tree digest.
     *
     * We use output_directories with path="" to store the root Tree. This is the proper REAPI way
     * to represent a directory tree output.
     *
     * Validation happens via Tree digest - all file content is verified via digests in the Tree.
     */
    private fun buildActionResult(treeDigest: Digest): ActionResult {
        val builder = ActionResult.newBuilder()

        // Store tree as an output directory at root path
        builder.addOutputDirectories(
            build.bazel.remote.execution.v2.OutputDirectory.newBuilder()
                .setPath("") // Root path
                .setTreeDigest(treeDigest)
                .build()
        )

        return builder.build()
    }
}
