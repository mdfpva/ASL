package com.mdfpva.asl.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DistroCatalogTest {

    private val sha256Regex = Regex("^[0-9a-f]{64}$")

    @Test
    fun `catalog contains Alpine Ubuntu and Debian`() {
        val ids = DistroCatalog.all.map { it.id }
        assertEquals(listOf("alpine", "ubuntu", "debian"), ids)
        assertTrue(ids.size == ids.toSet().size)
    }

    @Test
    fun `all distributions have valid metadata`() {
        for (distro in DistroCatalog.all) {
            assertTrue("${distro.id}: URL must use HTTPS", distro.downloadUrl.startsWith("https://"))
            assertTrue("${distro.id}: invalid SHA256 (${distro.sha256})", sha256Regex.matches(distro.sha256))
            assertTrue("${distro.id}: invalid size", distro.approxDownloadBytes > 0)
            assertTrue(
                "${distro.id}: unsupported archive (${distro.archiveFileName})",
                distro.archiveFileName.endsWith(".tar.gz") || distro.archiveFileName.endsWith(".tar.xz"),
            )
            assertTrue("${distro.id}: archive name must contain the ID", distro.archiveFileName.startsWith(distro.id))
            assertTrue("${distro.id}: tagline is blank", distro.tagline.isNotBlank())
            assertTrue("${distro.id}: displayName is blank", distro.displayName.isNotBlank())
            assertTrue("${distro.id}: version is blank", distro.version.isNotBlank())
            assertTrue(
                "${distro.id}: duplicate archive names",
                DistroCatalog.all.count { it.archiveFileName == distro.archiveFileName } == 1,
            )
        }
    }

    @Test
    fun `byId finds distributions and returns null for unknown IDs`() {
        assertEquals(DistroCatalog.ubuntu, DistroCatalog.byId("ubuntu"))
        assertEquals(DistroCatalog.debian, DistroCatalog.byId("debian"))
        assertNotNull(DistroCatalog.byId("alpine"))
        assertNull(DistroCatalog.byId("arch"))
    }

    @Test
    fun `approximate size label is human-readable`() {
        assertEquals("~4 MB", DistroCatalog.alpine.approxDownloadLabel)
        assertEquals("~35 MB", DistroCatalog.ubuntu.approxDownloadLabel)
        assertEquals("~35 MB", DistroCatalog.debian.approxDownloadLabel)
    }
}
