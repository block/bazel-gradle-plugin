package com.squareup.devtools.gradle.bazel.cache

import com.squareup.devtools.gradle.bazel.cache.load.ArtifactReconstructor
import com.squareup.devtools.gradle.bazel.cache.load.DeterministicArchiveWriter
import com.squareup.devtools.gradle.bazel.cache.load.MerkleTreeResolver
import com.squareup.devtools.gradle.bazel.cache.model.ActionDigestMapper
import com.squareup.devtools.gradle.bazel.cache.store.ArtifactDeconstructor
import com.squareup.devtools.gradle.bazel.cache.store.MerkleTreeBuilder
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.testing.GrpcCleanupRule
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.*
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.gradle.caching.BuildCacheEntryReader
import org.gradle.caching.BuildCacheEntryWriter
import org.junit.Rule
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Integration test for the full REAPI cache pipeline using an in-process gRPC server. */
class ReapiBuildCacheIntegrationTest {

    @get:Rule val grpcCleanup = GrpcCleanupRule()

    @Test
    fun `full round trip - store and load artifact`() {
        // Setup fake server
        val fakeServer = FakeReapiServer()
        val serverName = InProcessServerBuilder.generateName()

        // Register in-process server
        grpcCleanup.register(
            InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(fakeServer.casService)
                .addService(fakeServer.actionCacheService)
                .build()
                .start()
        )

        // Create client
        val channel =
            grpcCleanup.register(
                InProcessChannelBuilder.forName(serverName).directExecutor().build()
            )

        // Create a mock ReapiClient that uses our channel
        // We need to create the client differently since we have an in-process channel
        val client =
            object : com.squareup.devtools.gradle.bazel.cache.client.ReapiClient {
                private val casStub =
                    build.bazel.remote.execution.v2.ContentAddressableStorageGrpc.newBlockingStub(
                        channel
                    )
                private val actionCacheStub =
                    build.bazel.remote.execution.v2.ActionCacheGrpc.newBlockingStub(channel)

                override fun getActionResult(
                    actionDigest: build.bazel.remote.execution.v2.Digest
                ): build.bazel.remote.execution.v2.ActionResult? {
                    return try {
                        actionCacheStub.getActionResult(
                            build.bazel.remote.execution.v2.GetActionResultRequest.newBuilder()
                                .setActionDigest(actionDigest)
                                .build()
                        )
                    } catch (e: io.grpc.StatusRuntimeException) {
                        if (e.status.code == io.grpc.Status.Code.NOT_FOUND) null else throw e
                    }
                }

                override fun updateActionResult(
                    actionDigest: build.bazel.remote.execution.v2.Digest,
                    actionResult: build.bazel.remote.execution.v2.ActionResult,
                ) {
                    actionCacheStub.updateActionResult(
                        build.bazel.remote.execution.v2.UpdateActionResultRequest.newBuilder()
                            .setActionDigest(actionDigest)
                            .setActionResult(actionResult)
                            .build()
                    )
                }

                override fun batchReadBlobs(
                    digests: List<build.bazel.remote.execution.v2.Digest>
                ): Map<build.bazel.remote.execution.v2.Digest, ByteArray> {
                    if (digests.isEmpty()) return emptyMap()
                    val response =
                        casStub.batchReadBlobs(
                            build.bazel.remote.execution.v2.BatchReadBlobsRequest.newBuilder()
                                .addAllDigests(digests)
                                .build()
                        )
                    return response.responsesList
                        .filter { it.status.code == 0 }
                        .associate { it.digest to it.data.toByteArray() }
                }

                override fun batchUpdateBlobs(
                    blobs: Map<build.bazel.remote.execution.v2.Digest, ByteArray>
                ) {
                    if (blobs.isEmpty()) return
                    val requestBuilder =
                        build.bazel.remote.execution.v2.BatchUpdateBlobsRequest.newBuilder()
                    blobs.forEach { (digest, data) ->
                        requestBuilder.addRequests(
                            build.bazel.remote.execution.v2.BatchUpdateBlobsRequest.Request
                                .newBuilder()
                                .setDigest(digest)
                                .setData(com.google.protobuf.ByteString.copyFrom(data))
                                .build()
                        )
                    }
                    casStub.batchUpdateBlobs(requestBuilder.build())
                }

                override fun findMissingBlobs(
                    digests: List<build.bazel.remote.execution.v2.Digest>
                ): List<build.bazel.remote.execution.v2.Digest> {
                    if (digests.isEmpty()) return emptyList()
                    val response =
                        casStub.findMissingBlobs(
                            build.bazel.remote.execution.v2.FindMissingBlobsRequest.newBuilder()
                                .addAllBlobDigests(digests)
                                .build()
                        )
                    return response.missingBlobDigestsList
                }

                override fun close() {
                    // Channel managed by grpcCleanup
                }
            }

        // Create pipeline components
        val deconstructor = ArtifactDeconstructor(client, MerkleTreeBuilder())
        val reconstructor =
            ArtifactReconstructor(client, MerkleTreeResolver(), DeterministicArchiveWriter())

        // Create test artifact (TAR.GZ with some files)
        val testArchive = createTestArchive()

        // Create a build cache key
        val cacheKey = createMockBuildCacheKey("test-artifact-key")
        val actionDigest = ActionDigestMapper.toActionDigest(cacheKey)

        // Store the artifact
        val writer =
            object : BuildCacheEntryWriter {
                override fun writeTo(output: OutputStream) {
                    output.write(testArchive)
                }

                override fun getSize() = testArchive.size.toLong()
            }

        deconstructor.deconstructAndUpload(actionDigest, writer)

        // Verify data was uploaded
        assertTrue(fakeServer.casSize() > 0, "CAS should contain blobs")
        assertTrue(fakeServer.actionCacheSize() > 0, "ActionCache should contain results")
        assertTrue(fakeServer.containsActionResult(actionDigest.hash))

        // Load the artifact back
        val loadedArchive = ByteArrayOutputStream()
        val reader =
            object : BuildCacheEntryReader {
                override fun readFrom(input: java.io.InputStream) {
                    input.copyTo(loadedArchive)
                }
            }

        val loaded = reconstructor.reconstructAndDownload(actionDigest, reader)

        // Verify
        assertTrue(loaded, "Should have loaded from cache")

        // Verify the archives are identical
        val loadedBytes = loadedArchive.toByteArray()
        assertNotNull(loadedBytes)
        assertTrue(loadedBytes.isNotEmpty())

        // Verify contents by reading both TAR.GZ files
        val originalFiles = readTarGzContents(testArchive)
        val loadedFiles = readTarGzContents(loadedBytes)

        assertEquals(originalFiles.size, loadedFiles.size, "Should have same number of files")
        originalFiles.forEach { (name, content) ->
            assertTrue(loadedFiles.containsKey(name), "Should contain file: $name")
            assertEquals(
                String(content),
                String(loadedFiles[name]!!),
                "File content should match: $name",
            )
        }
    }

    @Test
    fun `cache miss returns false`() {
        val fakeServer = FakeReapiServer()
        val serverName = InProcessServerBuilder.generateName()

        grpcCleanup.register(
            InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(fakeServer.casService)
                .addService(fakeServer.actionCacheService)
                .build()
                .start()
        )

        val channel =
            grpcCleanup.register(
                InProcessChannelBuilder.forName(serverName).directExecutor().build()
            )

        val client = createTestClient(channel)
        val reconstructor =
            ArtifactReconstructor(client, MerkleTreeResolver(), DeterministicArchiveWriter())

        // Try to load a non-existent artifact
        val cacheKey = createMockBuildCacheKey("nonexistent-key")
        val actionDigest = ActionDigestMapper.toActionDigest(cacheKey)

        val output = ByteArrayOutputStream()
        val reader =
            object : BuildCacheEntryReader {
                override fun readFrom(input: java.io.InputStream) {
                    input.copyTo(output)
                }
            }

        val result = reconstructor.reconstructAndDownload(actionDigest, reader)

        // Should return false for cache miss
        assertFalse(result, "Should return false when artifact not found")
        assertTrue(output.toByteArray().isEmpty(), "Should not write any data on cache miss")
    }

    private fun createTestArchive(): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gzip ->
            TarArchiveOutputStream(gzip).use { tar ->
                // Add some test files
                addTarEntry(tar, "file1.txt", "Hello World")
                addTarEntry(tar, "dir/file2.txt", "Nested file content")
                addTarEntry(tar, "dir/subdir/file3.txt", "Deeply nested")
                addTarEntry(tar, "another.txt", "Another file")
            }
        }
        return baos.toByteArray()
    }

    private fun addTarEntry(tar: TarArchiveOutputStream, name: String, content: String) {
        val contentBytes = content.toByteArray()
        val entry = TarArchiveEntry(name)
        entry.size = contentBytes.size.toLong()
        entry.modTime = Date(0L) // Fixed timestamp
        entry.mode = 0x1A4 // 0644 in octal = 420 decimal
        tar.putArchiveEntry(entry)
        tar.write(contentBytes)
        tar.closeArchiveEntry()
    }

    private fun readTarGzContents(tarGzBytes: ByteArray): Map<String, ByteArray> {
        val contents = mutableMapOf<String, ByteArray>()
        TarArchiveInputStream(GZIPInputStream(ByteArrayInputStream(tarGzBytes))).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    contents[entry.name] = tar.readBytes()
                }
                entry = tar.nextEntry
            }
        }
        return contents
    }
}
