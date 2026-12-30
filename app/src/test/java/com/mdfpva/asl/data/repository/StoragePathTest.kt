package com.mdfpva.asl.data.repository

import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
}
