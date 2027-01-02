package com.mdfpva.asl.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LegacyStorageMigrationTest {
    @Test
    fun `copies legacy files into shared without removing originals or instance storage`() {
        val source = Files.createTempDirectory("asl-legacy-source").toFile()
        val shared = Files.createTempDirectory("asl-shared-destination").toFile()
        File(source, "old.txt").writeText("preserve this")
        File(source, "nested").apply {
            mkdirs()
            resolve("inside.txt").writeText("nested file")
        }
        File(source, "instances/new-id").apply {
            mkdirs()
            resolve("private.txt").writeText("not legacy root data")
        }

        assertTrue(LegacyStorageMigration(source, shared).copy())

        val copied = File(shared, "Legacy ASL storage")
        assertEquals("preserve this", File(copied, "old.txt").readText())
        assertEquals("nested file", File(copied, "nested/inside.txt").readText())
        assertFalse(File(copied, "instances").exists())
        assertEquals("preserve this", File(source, "old.txt").readText())
    }

    @Test
    fun `preserves a conflicting shared file and records legacy copy separately`() {
        val source = Files.createTempDirectory("asl-legacy-conflict-source").toFile()
        val shared = Files.createTempDirectory("asl-legacy-conflict-shared").toFile()
        val destination = File(shared, "Legacy ASL storage").apply { mkdirs() }
        File(source, "notes.txt").writeText("from legacy")
        File(destination, "notes.txt").writeText("already shared")

        val migration = LegacyStorageMigration(source, shared)
        assertTrue(migration.copy())
        assertTrue(migration.copy())

        assertEquals("already shared", File(destination, "notes.txt").readText())
        assertEquals("from legacy", File(destination, "notes (legacy copy 1).txt").readText())
        assertFalse(File(destination, "notes (legacy copy 2).txt").exists())
    }
}
