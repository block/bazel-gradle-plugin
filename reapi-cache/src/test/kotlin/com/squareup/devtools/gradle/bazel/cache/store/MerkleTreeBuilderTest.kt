package com.squareup.devtools.gradle.bazel.cache.store

import com.squareup.devtools.gradle.bazel.cache.model.DigestUtil
import com.squareup.devtools.gradle.bazel.cache.model.FileNodeInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MerkleTreeBuilderTest {

    private val builder = MerkleTreeBuilder()

    @Test
    fun `buildTree with single file in root`() {
        val files = listOf(FileNodeInfo("file.txt", DigestUtil.createDigest("abc123", 10), false))

        val tree = builder.buildTree(files)

        // Root should have one file
        assertEquals(1, tree.root.filesCount)
        assertEquals("file.txt", tree.root.getFiles(0).name)
        assertEquals("abc123", tree.root.getFiles(0).digest.hash)

        // No subdirectories
        assertEquals(0, tree.root.directoriesCount)
        assertEquals(0, tree.childrenCount)
    }

    @Test
    fun `buildTree with nested directory structure`() {
        val files =
            listOf(
                FileNodeInfo("root.txt", DigestUtil.createDigest("hash1", 10), false),
                FileNodeInfo("dir1/file1.txt", DigestUtil.createDigest("hash2", 20), false),
                FileNodeInfo("dir1/file2.txt", DigestUtil.createDigest("hash3", 30), false),
                FileNodeInfo("dir1/subdir/file3.txt", DigestUtil.createDigest("hash4", 40), false),
            )

        val tree = builder.buildTree(files)

        // Root should have all files sorted alphabetically (flat structure)
        assertEquals(4, tree.root.filesCount)
        assertEquals("dir1/file1.txt", tree.root.getFiles(0).name)
        assertEquals("dir1/file2.txt", tree.root.getFiles(1).name)
        assertEquals("dir1/subdir/file3.txt", tree.root.getFiles(2).name)
        assertEquals("root.txt", tree.root.getFiles(3).name)

        // No subdirectories (flat structure)
        assertEquals(0, tree.root.directoriesCount)
        assertEquals(0, tree.childrenCount)
    }

    @Test
    fun `buildTree sorts files alphabetically`() {
        val files =
            listOf(
                FileNodeInfo("z.txt", DigestUtil.createDigest("hash1", 10), false),
                FileNodeInfo("a.txt", DigestUtil.createDigest("hash2", 20), false),
                FileNodeInfo("m.txt", DigestUtil.createDigest("hash3", 30), false),
            )

        val tree = builder.buildTree(files)

        // Files should be sorted alphabetically (Gradle requirement)
        assertEquals(3, tree.root.filesCount)
        assertEquals("a.txt", tree.root.getFiles(0).name)
        assertEquals("m.txt", tree.root.getFiles(1).name)
        assertEquals("z.txt", tree.root.getFiles(2).name)
    }

    @Test
    fun `buildTree handles executable flag`() {
        val files =
            listOf(
                FileNodeInfo("script.sh", DigestUtil.createDigest("hash1", 10), true),
                FileNodeInfo("data.txt", DigestUtil.createDigest("hash2", 20), false),
            )

        val tree = builder.buildTree(files)

        // Check executable flags
        assertEquals(2, tree.root.filesCount)

        val dataFile = tree.root.filesList.find { it.name == "data.txt" }
        val scriptFile = tree.root.filesList.find { it.name == "script.sh" }

        assertEquals(false, dataFile?.isExecutable)
        assertEquals(true, scriptFile?.isExecutable)
    }

    @Test
    fun `buildTree with multiple nested levels`() {
        val files =
            listOf(FileNodeInfo("a/b/c/d/file.txt", DigestUtil.createDigest("hash1", 10), false))

        val tree = builder.buildTree(files)

        // Root should have one file with full path (flat structure)
        assertEquals(1, tree.root.filesCount)
        assertEquals("a/b/c/d/file.txt", tree.root.getFiles(0).name)

        // No subdirectories (flat structure)
        assertEquals(0, tree.root.directoriesCount)
        assertEquals(0, tree.childrenCount)
    }

    @Test
    fun `buildTree handles empty file list`() {
        val files = emptyList<FileNodeInfo>()

        val tree = builder.buildTree(files)

        // Root should be empty
        assertEquals(0, tree.root.filesCount)
        assertEquals(0, tree.root.directoriesCount)
        assertEquals(0, tree.childrenCount)
    }

    @Test
    fun `buildTree produces deterministic output`() {
        val files =
            listOf(
                FileNodeInfo("file1.txt", DigestUtil.createDigest("hash1", 10), false),
                FileNodeInfo("dir/file2.txt", DigestUtil.createDigest("hash2", 20), false),
            )

        val tree1 = builder.buildTree(files)
        val tree2 = builder.buildTree(files)

        // Trees should be identical
        assertEquals(tree1.root, tree2.root)
        assertEquals(tree1.childrenList, tree2.childrenList)
    }

    @Test
    fun `buildTree with file in subdirectory`() {
        val files =
            listOf(FileNodeInfo("dir/file.txt", DigestUtil.createDigest("hash1", 10), false))

        val tree = builder.buildTree(files)

        // Root should have one file with full path (flat structure)
        assertEquals(1, tree.root.filesCount)
        assertEquals("dir/file.txt", tree.root.getFiles(0).name)
        assertEquals("hash1", tree.root.getFiles(0).digest.hash)

        // No subdirectories (flat structure)
        assertEquals(0, tree.root.directoriesCount)
        assertEquals(0, tree.childrenCount)
    }
}
