package com.mdfpva.wslandroid.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DistroCatalogTest {

    private val sha256Regex = Regex("^[0-9a-f]{64}$")

    @Test
    fun `catalogo tem Alpine Ubuntu e Debian`() {
        val ids = DistroCatalog.all.map { it.id }
        assertEquals(listOf("alpine", "ubuntu", "debian"), ids)
        assertTrue(ids.size == ids.toSet().size)
    }

    @Test
    fun `todas as distros tem metadados validos`() {
        for (distro in DistroCatalog.all) {
            assertTrue("${distro.id}: URL deve ser https", distro.downloadUrl.startsWith("https://"))
            assertTrue("${distro.id}: sha256 invalido (${distro.sha256})", sha256Regex.matches(distro.sha256))
            assertTrue("${distro.id}: tamanho invalido", distro.approxDownloadBytes > 0)
            assertTrue(
                "${distro.id}: arquivo nao suportado (${distro.archiveFileName})",
                distro.archiveFileName.endsWith(".tar.gz") || distro.archiveFileName.endsWith(".tar.xz"),
            )
            assertTrue("${distro.id}: nome de arquivo deve conter o id", distro.archiveFileName.startsWith(distro.id))
            assertTrue("${distro.id}: tagline vazia", distro.tagline.isNotBlank())
            assertTrue("${distro.id}: displayName vazio", distro.displayName.isNotBlank())
            assertTrue("${distro.id}: version vazia", distro.version.isNotBlank())
            assertTrue(
                "${distro.id}: nomes de ficheiro duplicados",
                DistroCatalog.all.count { it.archiveFileName == distro.archiveFileName } == 1,
            )
        }
    }

    @Test
    fun `byId encontra distros e devolve null para desconhecidas`() {
        assertEquals(DistroCatalog.ubuntu, DistroCatalog.byId("ubuntu"))
        assertEquals(DistroCatalog.debian, DistroCatalog.byId("debian"))
        assertNotNull(DistroCatalog.byId("alpine"))
        assertNull(DistroCatalog.byId("arch"))
    }

    @Test
    fun `rotulo de tamanho aproximado e legivel`() {
        assertEquals("~4 MB", DistroCatalog.alpine.approxDownloadLabel)
        assertEquals("~35 MB", DistroCatalog.ubuntu.approxDownloadLabel)
        assertEquals("~35 MB", DistroCatalog.debian.approxDownloadLabel)
    }
}
