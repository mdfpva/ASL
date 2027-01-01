package com.mdfpva.asl.data.repository

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoragePathTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun `private storage allows children but rejects siblings traversal and symlink escapes`() {
        val root = temp.newFolder("files")
        val other = temp.newFolder("files-other")
        val roots = listOf(root)
        val child = File(root, "a #1.txt")
        assertEquals(root.canonicalFile, checkedStoragePath(root, roots))
        assertEquals(child.canonicalFile, checkedStoragePath(child, roots))
        assertThrows(IOException::class.java) { checkedStoragePath(child, emptyList()) }
        assertThrows(IOException::class.java) { checkedStoragePath(other, roots) }
        assertThrows(IOException::class.java) { checkedStoragePath(File(root, "../files-other"), roots) }
        val link = Files.createSymbolicLink(File(root, "link").toPath(), other.toPath())
        assertThrows(IOException::class.java) { checkedStoragePath(link.resolve("outside").toFile(), roots) }
    }

    @Test
    fun `deletion validates link parent but preserves final link for no-follow removal`() {
        val root = temp.newFolder("delete-root")
        val outside = temp.newFolder("delete-outside")
        val target = File(outside, "keep").apply { writeText("keep") }
        val link = File(root, "link").toPath()
        Files.createSymbolicLink(link, target.toPath())
        assertEquals(link.toFile(), checkedStorageDeletionPath(link.toFile(), listOf(root)))
        org.junit.Assert.assertThrows(IOException::class.java) {
            checkedStorageDeletionPath(link.resolve("child").toFile(), listOf(root))
        }
        org.junit.Assert.assertEquals("keep", target.readText())
    }

    @Test
    fun `rename permits read-only file when parent allows it and never overwrites`() {
        val root = temp.newFolder("rename-root")
        val source = File(root, "read-only.txt").apply { writeText("contents") }
        assertTrue(source.setWritable(false, false))
        assertEquals(false, source.canWrite())

        renameSharedStorageItem(source, "renamed.txt")
        val renamed = File(root, "renamed.txt")
        assertEquals("contents", renamed.readText())
        val collision = File(root, "taken.txt").apply { writeText("keep") }
        assertThrows(IOException::class.java) {
            renameSharedStorageItem(renamed, "taken.txt")
        }
        assertEquals("contents", renamed.readText())
        assertEquals("keep", collision.readText())
    }
}
