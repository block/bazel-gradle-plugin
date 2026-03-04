package com.squareup.devtools.gradle.bazel.cache.model

import build.bazel.remote.execution.v2.Digest

/**
 * Represents metadata for a single file in an archive.
 *
 * @property path Relative path within the archive (e.g., "dir/file.txt")
 * @property digest REAPI digest (SHA256 hash + size) of the file content
 * @property isExecutable Whether the file has executable permissions
 * @property mode Unix file mode/permissions from original TAR entry
 */
data class FileNodeInfo(
    val path: String,
    val digest: Digest,
    val isExecutable: Boolean = false,
    val mode: Int = 0x1A4, // Default: 0644
)
