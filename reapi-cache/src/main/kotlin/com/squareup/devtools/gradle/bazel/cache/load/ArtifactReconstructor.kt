package com.squareup.devtools.gradle.bazel.cache.load

import build.bazel.remote.execution.v2.Digest
import build.bazel.remote.execution.v2.Tree
import com.squareup.devtools.gradle.bazel.cache.client.ReapiClient
import org.gradle.caching.BuildCacheEntryReader

/**
 * Reconstructs a Gradle build artifact from REAPI CAS using streaming to minimize memory usage.
 *
 * Fetches blobs on-demand during TAR reconstruction - only one file in memory at a time. Small
 * files are batch-downloaded for efficiency; large files fetched individually as needed.
 */
class ArtifactReconstructor(
    private val client: ReapiClient,
    private val treeResolver: MerkleTreeResolver = MerkleTreeResolver(),
    private val archiveWriter: DeterministicArchiveWriter = DeterministicArchiveWriter(),
    private val bytestreamThreshold: Long = 2 * 1024 * 1024, // 2MB
    private val byteStreamClient:
        com.squareup.devtools.gradle.bazel.cache.client.ByteStreamClient? =
        null,
) {

    fun reconstructAndDownload(actionDigest: Digest, reader: BuildCacheEntryReader): Boolean {
        val actionResult = client.getActionResult(actionDigest) ?: return false

        if (actionResult.outputDirectoriesCount == 0) {
            throw IllegalStateException("ActionResult has no output directories")
        }

        val treeDigest = actionResult.getOutputDirectories(0).treeDigest
        if (treeDigest.hash.isEmpty()) {
            throw IllegalStateException("ActionResult missing Tree digest")
        }

        val treeBlobs = client.batchReadBlobs(listOf(treeDigest))
        val treeBytes =
            treeBlobs[treeDigest]
                ?: throw IllegalStateException("Tree blob not found: ${treeDigest.hash}")

        val tree = Tree.parseFrom(treeBytes)

        val fileManifest = treeResolver.resolveTree(tree)

        // Batch-download small files for efficiency, fetch large files on-demand
        val fileDigests = fileManifest.map { it.digest }.filter { it.hash.isNotEmpty() }.distinct()
        val (largeDigests, smallDigests) =
            fileDigests.partition { it.sizeBytes >= bytestreamThreshold }

        // Pre-fetch all small files in one batch
        val smallBlobsCache =
            if (smallDigests.isNotEmpty()) {
                client.batchReadBlobs(smallDigests)
            } else {
                emptyMap()
            }

        // Blob fetcher: use cache for small files, stream large files on-demand
        val blobFetcher: (Digest) -> Any = { digest ->
            smallBlobsCache[digest]
                ?: if (byteStreamClient != null && digest.sizeBytes >= bytestreamThreshold) {
                    byteStreamClient.readStream(digest)
                } else {
                    client.batchReadBlobs(listOf(digest))[digest]
                        ?: throw IllegalStateException("Blob not found in CAS: ${digest.hash}")
                }
        }

        val archiveStream = archiveWriter.createArchiveStream(fileManifest, blobFetcher)
        reader.readFrom(archiveStream)

        return true
    }
}
