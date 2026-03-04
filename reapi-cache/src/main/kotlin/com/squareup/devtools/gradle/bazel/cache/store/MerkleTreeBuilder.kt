package com.squareup.devtools.gradle.bazel.cache.store

import build.bazel.remote.execution.v2.Directory
import build.bazel.remote.execution.v2.FileNode
import build.bazel.remote.execution.v2.Tree
import com.squareup.devtools.gradle.bazel.cache.model.FileNodeInfo

/**
 * Builds a REAPI Tree structure from a flat list of files.
 *
 * Stores files in alphabetically sorted order (Gradle requirement) with full paths in a flat root
 * Directory.
 */
class MerkleTreeBuilder {

    fun buildTree(files: List<FileNodeInfo>): Tree {
        val directoryBuilder = Directory.newBuilder()

        // Gradle requires METADATA first, then remaining files alphabetically
        val sorted =
            files.sortedWith(compareBy<FileNodeInfo> { if (it.path == "METADATA") "" else it.path })
        sorted.forEach { file ->
            directoryBuilder.addFiles(
                FileNode.newBuilder()
                    .setName(file.path)
                    .setDigest(file.digest)
                    .setIsExecutable(file.isExecutable)
                    .build()
            )
        }

        return Tree.newBuilder().setRoot(directoryBuilder.build()).build()
    }
}
