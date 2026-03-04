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
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.*
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.gradle.caching.BuildCacheEntryReader
import org.gradle.caching.BuildCacheEntryWriter
import org.junit.Rule
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * CRITICAL TEST: Verifies that archives are reconstructed byte-for-byte identical.
 *
 * This is essential to prevent cache poisoning. If the reconstructed TAR.GZ differs from the
 * original in any way (file order, timestamps, compression), downstream tasks will see a "changed"
 * input and re-execute unnecessarily.
 */
class RoundTripIdentityTest {

    @get:Rule val grpcCleanup = GrpcCleanupRule()

    @Test
    fun `reconstructed TAR_GZ is byte-identical to original - simple case`() {
        val original =
            createDeterministicTarGz("file1.txt" to "content 1", "file2.txt" to "content 2")

        val reconstructed = roundTrip(original)

        assertByteIdentical(original, reconstructed)
    }

    @Test
    fun `reconstructed TAR_GZ is byte-identical to original - with nested directories`() {
        val original =
            createDeterministicTarGz(
                "root.txt" to "root content",
                "dir1/file1.txt" to "dir1 content",
                "dir1/subdir/nested.txt" to "nested content",
                "dir2/file2.txt" to "dir2 content",
            )

        val reconstructed = roundTrip(original)

        assertByteIdentical(original, reconstructed)
    }

    @Test
    fun `reconstructed TAR_GZ is byte-identical to original - with many files`() {
        val files = (1..20).map { i -> "file$i.txt" to "content $i" }.toTypedArray()

        val original = createDeterministicTarGz(*files)
        val reconstructed = roundTrip(original)

        assertByteIdentical(original, reconstructed)
    }

    @Test
    fun `reconstructed TAR_GZ is byte-identical to original - unsorted input`() {
        // Create files in non-alphabetical order to test sorting
        val original =
            createDeterministicTarGz(
                "z-last.txt" to "z",
                "a-first.txt" to "a",
                "m-middle.txt" to "m",
                "dir/z.txt" to "dir z",
                "dir/a.txt" to "dir a",
            )

        val reconstructed = roundTrip(original)

        assertByteIdentical(original, reconstructed)
    }

    @Test
    fun `reconstructed TAR_GZ has identical SHA256 hash`() {
        val original = createDeterministicTarGz("test.txt" to "test content")

        val reconstructed = roundTrip(original)

        val hash1 = sha256(original)
        val hash2 = sha256(reconstructed)

        assertEquals(hash1, hash2, "SHA256 hashes must match exactly")
    }

    @Test
    fun `empty archive round trips correctly`() {
        val original = createDeterministicTarGz()
        val reconstructed = roundTrip(original)

        assertByteIdentical(original, reconstructed)
    }

    @Test
    fun `archives with duplicate content are byte-identical`() {
        // Multiple files with same content (tests deduplication doesn't affect output)
        val sameContent = "duplicate content"
        val original =
            createDeterministicTarGz(
                "file1.txt" to sameContent,
                "file2.txt" to sameContent,
                "dir/file3.txt" to sameContent,
            )

        val reconstructed = roundTrip(original)

        assertByteIdentical(original, reconstructed)
    }

    /** Performs a full round trip: store artifact -> load artifact */
    private fun roundTrip(originalTarGz: ByteArray): ByteArray {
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
        val deconstructor = ArtifactDeconstructor(client, MerkleTreeBuilder())
        val reconstructor =
            ArtifactReconstructor(client, MerkleTreeResolver(), DeterministicArchiveWriter())

        val cacheKey = createMockBuildCacheKey("test-key")
        val actionDigest = ActionDigestMapper.toActionDigest(cacheKey)

        // Store
        val writer =
            object : BuildCacheEntryWriter {
                override fun writeTo(output: OutputStream) {
                    output.write(originalTarGz)
                }

                override fun getSize() = originalTarGz.size.toLong()
            }

        deconstructor.deconstructAndUpload(actionDigest, writer)

        // Load
        val loadedArchive = ByteArrayOutputStream()
        val reader =
            object : BuildCacheEntryReader {
                override fun readFrom(input: InputStream) {
                    input.copyTo(loadedArchive)
                }
            }

        val loaded = reconstructor.reconstructAndDownload(actionDigest, reader)
        assertTrue(loaded, "Should have loaded from cache")

        return loadedArchive.toByteArray()
    }

    /** Creates a deterministic TAR.GZ (same format as DeterministicArchiveWriter produces). */
    private fun createDeterministicTarGz(vararg files: Pair<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gzip ->
            TarArchiveOutputStream(gzip).use { tar ->
                // Sort files alphabetically (same as DeterministicArchiveWriter)
                files
                    .sortedBy { it.first }
                    .forEach { (name, content) ->
                        val contentBytes = content.toByteArray()
                        val entry = TarArchiveEntry(name)
                        entry.size = contentBytes.size.toLong()
                        entry.modTime = Date(0L) // Unix epoch - same as DeterministicArchiveWriter
                        entry.mode = 0x1A4 // 0644 in octal = 420 decimal - same as
                        // DeterministicArchiveWriter
                        tar.putArchiveEntry(entry)
                        tar.write(contentBytes)
                        tar.closeArchiveEntry()
                    }
            }
        }
        return baos.toByteArray()
    }

    private fun assertByteIdentical(expected: ByteArray, actual: ByteArray) {
        assertEquals(expected.size, actual.size, "Archive sizes must match")
        assertArrayEquals(expected, actual, "Archives must be byte-for-byte identical")
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
