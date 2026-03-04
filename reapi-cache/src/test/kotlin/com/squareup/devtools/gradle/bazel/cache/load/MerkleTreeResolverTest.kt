package com.squareup.devtools.gradle.bazel.cache.load

import com.squareup.devtools.gradle.bazel.cache.model.DigestUtil
import com.squareup.devtools.gradle.bazel.cache.model.FileNodeInfo
import com.squareup.devtools.gradle.bazel.cache.store.MerkleTreeBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MerkleTreeResolverTest {

    private val builder = MerkleTreeBuilder()
    private val resolver = MerkleTreeResolver()

    @Test
    fun `resolveTree with single file in root`() {
        val originalFiles =
            listOf(FileNodeInfo("file.txt", DigestUtil.createDigest("abc123", 10), false))

        val tree = builder.buildTree(originalFiles)
        val resolvedFiles = resolver.resolveTree(tree)

        assertEquals(1, resolvedFiles.size)
        assertEquals("file.txt", resolvedFiles[0].path)
        assertEquals("abc123", resolvedFiles[0].digest.hash)
        assertEquals(10, resolvedFiles[0].digest.sizeBytes)
    }

    @Test
    fun `resolveTree is inverse of buildTree`() {
        val originalFiles =
            listOf(
                FileNodeInfo("root.txt", DigestUtil.createDigest("hash1", 10), false),
                FileNodeInfo("dir1/file1.txt", DigestUtil.createDigest("hash2", 20), false),
                FileNodeInfo("dir1/file2.txt", DigestUtil.createDigest("hash3", 30), false),
                FileNodeInfo("dir1/subdir/file3.txt", DigestUtil.createDigest("hash4", 40), true),
            )

        val tree = builder.buildTree(originalFiles)
        val resolvedFiles = resolver.resolveTree(tree)

        // Should have same number of files
        assertEquals(originalFiles.size, resolvedFiles.size)

        // Files should be sorted alphabetically
        val sortedOriginal = originalFiles.sortedBy { it.path }
        sortedOriginal.zip(resolvedFiles).forEach { (original, resolved) ->
            assertEquals(original.path, resolved.path)
            assertEquals(original.digest.hash, resolved.digest.hash)
            assertEquals(original.digest.sizeBytes, resolved.digest.sizeBytes)
            assertEquals(original.isExecutable, resolved.isExecutable)
        }
    }

    @Test
    fun `resolveTree returns alphabetically sorted files`() {
        val originalFiles =
            listOf(
                FileNodeInfo("z.txt", DigestUtil.createDigest("hash1", 10), false),
                FileNodeInfo("a.txt", DigestUtil.createDigest("hash2", 20), false),
                FileNodeInfo("m.txt", DigestUtil.createDigest("hash3", 30), false),
            )

        val tree = builder.buildTree(originalFiles)
        val resolvedFiles = resolver.resolveTree(tree)

        // Should be sorted alphabetically (Gradle requirement)
        assertEquals("a.txt", resolvedFiles[0].path)
        assertEquals("m.txt", resolvedFiles[1].path)
        assertEquals("z.txt", resolvedFiles[2].path)
    }

    @Test
    fun `resolveTree handles nested directories`() {
        val originalFiles =
            listOf(
                FileNodeInfo("a/b/c/deep.txt", DigestUtil.createDigest("hash1", 100), false),
                FileNodeInfo("a/b/mid.txt", DigestUtil.createDigest("hash2", 200), false),
                FileNodeInfo("a/top.txt", DigestUtil.createDigest("hash3", 300), false),
            )

        val tree = builder.buildTree(originalFiles)
        val resolvedFiles = resolver.resolveTree(tree)

        assertEquals(3, resolvedFiles.size)
        assertTrue(resolvedFiles.any { it.path == "a/b/c/deep.txt" })
        assertTrue(resolvedFiles.any { it.path == "a/b/mid.txt" })
        assertTrue(resolvedFiles.any { it.path == "a/top.txt" })
    }

    @Test
    fun `resolveTree handles empty tree`() {
        val originalFiles = emptyList<FileNodeInfo>()

        val tree = builder.buildTree(originalFiles)
        val resolvedFiles = resolver.resolveTree(tree)

        assertEquals(0, resolvedFiles.size)
    }

    @Test
    fun `resolveTree preserves executable flag`() {
        val originalFiles =
            listOf(
                FileNodeInfo("script.sh", DigestUtil.createDigest("hash1", 10), true),
                FileNodeInfo("data.txt", DigestUtil.createDigest("hash2", 20), false),
            )

        val tree = builder.buildTree(originalFiles)
        val resolvedFiles = resolver.resolveTree(tree)

        val script = resolvedFiles.find { it.path == "script.sh" }
        val data = resolvedFiles.find { it.path == "data.txt" }

        assertEquals(true, script?.isExecutable)
        assertEquals(false, data?.isExecutable)
    }

    @Test
    fun `resolveTree with many files at different levels`() {
        val originalFiles =
            listOf(
                FileNodeInfo("root1.txt", DigestUtil.createDigest("h1", 1), false),
                FileNodeInfo("root2.txt", DigestUtil.createDigest("h2", 2), false),
                FileNodeInfo("dir1/a.txt", DigestUtil.createDigest("h3", 3), false),
                FileNodeInfo("dir1/b.txt", DigestUtil.createDigest("h4", 4), false),
                FileNodeInfo("dir2/c.txt", DigestUtil.createDigest("h5", 5), false),
                FileNodeInfo("dir2/sub/d.txt", DigestUtil.createDigest("h6", 6), false),
            )

        val tree = builder.buildTree(originalFiles)
        val resolvedFiles = resolver.resolveTree(tree)

        assertEquals(6, resolvedFiles.size)
        // Should be sorted alphabetically
        assertEquals(
            originalFiles.sortedBy { it.path }.map { it.path },
            resolvedFiles.map { it.path },
        )
    }
}
