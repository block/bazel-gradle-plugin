package com.squareup.devtools.gradle.bazel.cache.load

import build.bazel.remote.execution.v2.Tree
import com.squareup.devtools.gradle.bazel.cache.model.FileNodeInfo

/**
 * Resolves a REAPI Tree structure into a flat list of files.
 *
 * Files are already sorted alphabetically in the Tree structure (Gradle requirement).
 */
class MerkleTreeResolver {

    fun resolveTree(tree: Tree): List<FileNodeInfo> {
        return tree.root.filesList.map { fileNode ->
            FileNodeInfo(
                path = fileNode.name,
                digest = fileNode.digest,
                isExecutable = fileNode.isExecutable,
            )
        }
    }
}
