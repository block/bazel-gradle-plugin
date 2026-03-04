package com.squareup.devtools.gradle.bazel.cache.load

import build.bazel.remote.execution.v2.Digest
import com.squareup.devtools.gradle.bazel.cache.model.FileNodeInfo
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlin.concurrent.thread
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters

/** Writes a deterministic TAR.GZ archive from file metadata and content. */
class DeterministicArchiveWriter {

    companion object {
        /**
         * Unix epoch timestamp (0 = 1970-01-01 00:00:00). Used for TAR entry modification times.
         */
        private const val FIXED_TIMESTAMP_MS = 0L
    }

    fun createArchiveStream(
        fileManifest: List<FileNodeInfo>,
        blobFetcher: (Digest) -> Any, // Returns ByteArray or InputStream
    ): InputStream {
        val pipedOut = PipedOutputStream()
        val pipedIn = PipedInputStream(pipedOut, 8192 * 1024) // 8MB buffer

        // Create TAR.GZ in background thread
        thread(name = "DeterministicArchiveWriter") {
            try {
                // Use GzipCompressorOutputStream to control GZIP parameters for determinism
                val gzipParams = GzipParameters()
                gzipParams.modificationTime = 0 // No timestamp in GZIP header

                GzipCompressorOutputStream(pipedOut, gzipParams).use { gzipOut ->
                    TarArchiveOutputStream(gzipOut).use { tarOut ->
                        val logger =
                            org.slf4j.LoggerFactory.getLogger(
                                DeterministicArchiveWriter::class.java
                            )
                        // Gradle requires METADATA first, then remaining files alphabetically
                        val sorted =
                            fileManifest.sortedWith(
                                compareBy<FileNodeInfo> {
                                    if (it.path == "METADATA") "" else it.path
                                }
                            )
                        sorted.forEach { file ->
                            logger.debug("Writing TAR entry: {}", file.path)

                            // Handle directory entries (empty digest)
                            if (file.digest.hash.isEmpty() || file.digest.sizeBytes == 0L) {
                                // Directory entry
                                val entry =
                                    TarArchiveEntry(file.path, TarArchiveEntry.LF_DIR.toByte())
                                entry.modTime = java.util.Date(FIXED_TIMESTAMP_MS)
                                entry.mode = file.mode
                                tarOut.putArchiveEntry(entry)
                                tarOut.closeArchiveEntry()
                            } else {
                                // File entry - fetch blob on-demand
                                val blob = blobFetcher(file.digest)

                                val entry = TarArchiveEntry(file.path)
                                entry.modTime = java.util.Date(FIXED_TIMESTAMP_MS)
                                entry.size = file.digest.sizeBytes
                                entry.mode = file.mode

                                tarOut.putArchiveEntry(entry)

                                when (blob) {
                                    is ByteArray -> tarOut.write(blob)
                                    is InputStream ->
                                        blob.use { it.copyTo(tarOut, bufferSize = 8192) }

                                    else ->
                                        throw IllegalStateException(
                                            "Blob fetcher returned unsupported type: ${blob::class}"
                                        )
                                }

                                tarOut.closeArchiveEntry()
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                // If consumer closes stream early, IOException is expected
                if (e !is java.io.IOException) {
                    throw e
                }
            }
        }

        return pipedIn
    }
}
