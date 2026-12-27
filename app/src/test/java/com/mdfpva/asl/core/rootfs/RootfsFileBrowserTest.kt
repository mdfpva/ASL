package com.mdfpva.asl.core.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class RootfsFileBrowserTest {

    @Test
    fun `lists directories before files and reports symbolic links without following them`() {
        val root = Files.createTempDirectory("asl-browser-root").toFile()
        try {
            Files.createDirectories(root.toPath().resolve("etc"))
            Files.writeString(root.toPath().resolve("z-file.txt"), "hello")
            Files.writeString(root.toPath().resolve("etc/os-release"), "NAME=Test\n")
            Files.createSymbolicLink(root.toPath().resolve("outside-link"), root.toPath().resolve("etc"))

            val entries = RootfsFileBrowser(root).listDirectory("").getOrThrow()

            assertEquals(listOf("etc", "outside-link", "z-file.txt"), entries.map { it.name })
            assertEquals(RootfsEntryType.DIRECTORY, entries[0].type)
            assertEquals(RootfsEntryType.SYMBOLIC_LINK, entries[1].type)
            assertEquals(RootfsEntryType.FILE, entries[2].type)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `previews regular text files`() {
        val root = Files.createTempDirectory("asl-browser-preview").toFile()
        try {
            val expected = "NAME=Example Linux\nVERSION=1\n"
            Files.createDirectories(root.toPath().resolve("etc"))
            Files.writeString(root.toPath().resolve("etc/os-release"), expected)

            assertEquals(expected, RootfsFileBrowser(root).readText("etc/os-release").getOrThrow())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `rejects traversal absolute paths and symlink traversal`() {
        val root = Files.createTempDirectory("asl-browser-safe-root").toFile()
        val outside = Files.createTempDirectory("asl-browser-outside").toFile()
        try {
            Files.writeString(outside.toPath().resolve("secret.txt"), "private")
            Files.createSymbolicLink(root.toPath().resolve("escape"), outside.toPath())
            val browser = RootfsFileBrowser(root)

            assertTrue(browser.listDirectory("../").isFailure)
            assertTrue(browser.listDirectory(outside.absolutePath).isFailure)
            assertTrue(browser.listDirectory("escape").isFailure)
            assertTrue(browser.readText("escape/secret.txt").isFailure)
            assertFalse(browser.listDirectory("").getOrThrow().any { it.name == "secret.txt" })
        } finally {
            root.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun `does not preview binary or oversized files`() {
        val root = Files.createTempDirectory("asl-browser-limits").toFile()
        try {
            Files.write(root.toPath().resolve("binary.dat"), byteArrayOf(0, 1, 2))
            Files.writeString(root.toPath().resolve("large.txt"), "0123456789")
            val browser = RootfsFileBrowser(root, maxPreviewBytes = 5)

            assertTrue(browser.readText("binary.dat").isFailure)
            assertTrue(browser.readText("large.txt").isFailure)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `creates renames and deletes items under the rootfs`() {
        val root = Files.createTempDirectory("asl-browser-operations").toFile()
        try {
            val browser = RootfsFileBrowser(root)
            assertTrue(browser.createDirectory("", "new-folder").isSuccess)
            Files.writeString(root.toPath().resolve("new-folder/file.txt"), "contents")

            assertTrue(browser.rename("new-folder/file.txt", "renamed.txt").isSuccess)
            assertEquals(
                "contents",
                browser.readText("new-folder/renamed.txt").getOrThrow(),
            )
            assertTrue(browser.delete("new-folder").isSuccess)
            assertTrue(browser.listDirectory("").getOrThrow().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `refuses root deletion and path-like names`() {
        val root = Files.createTempDirectory("asl-browser-operation-safe").toFile()
        try {
            val browser = RootfsFileBrowser(root)
            assertTrue(browser.delete("").isFailure)
            assertTrue(browser.createDirectory("", "../outside").isFailure)
            assertTrue(browser.createDirectory("", "nested/name").isFailure)
        } finally {
            root.deleteRecursively()
        }
    }
}
