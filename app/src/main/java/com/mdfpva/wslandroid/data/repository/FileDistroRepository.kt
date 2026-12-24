package com.mdfpva.wslandroid.data.repository

import android.util.Log
import com.mdfpva.wslandroid.core.rootfs.RootfsDownloader
import com.mdfpva.wslandroid.core.rootfs.RootfsExtractor
import com.mdfpva.wslandroid.core.rootfs.Sha256
import com.mdfpva.wslandroid.domain.model.Distro
import com.mdfpva.wslandroid.domain.model.InstallState
import com.mdfpva.wslandroid.domain.repository.DistroRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Implementação em sistema de ficheiros do [DistroRepository].
 *
 * Layout dentro de `filesDir`:
 *   downloads/<id>-<versao>.tar.gz   (temporário; apagado após instalar)
 *   distros/<id>/                    (rootfs extraído)
 *   meta/<id>.version                (marcador de instalação concluída)
 */
class FileDistroRepository(
    private val baseDir: File,
    private val downloader: RootfsDownloader = RootfsDownloader(),
    private val extractor: RootfsExtractor = RootfsExtractor(),
    private val sha256: (File) -> String = Sha256::ofFile,
) : DistroRepository {

    private val downloadsDir = File(baseDir, "downloads")
    private val distrosDir = File(baseDir, "distros")
    private val metaDir = File(baseDir, "meta")

    override fun rootfsDir(distro: Distro): File = File(distrosDir, distro.id)

    private fun versionFile(distro: Distro): File = File(metaDir, "${distro.id}.version")

    override fun isInstalled(distro: Distro): Boolean {
        val marker = versionFile(distro)
        if (!marker.exists() || marker.readText().trim() != distro.version) return false
        // Atenção: /bin/sh é um symlink ABSOLUTO -> /bin/busybox, que não
        // resolve a partir do sistema anfitrião (Android); por isso validamos
        // o busybox real e a versão do Alpine.
        val rootfs = rootfsDir(distro)
        return File(rootfs, "bin/busybox").exists() &&
            File(rootfs, "etc/alpine-release").exists()
    }

    override fun install(distro: Distro): Flow<InstallState> = flow {
        if (isInstalled(distro)) {
            emit(InstallState.Ready)
            return@flow
        }

        val archive = File(downloadsDir, distro.archiveFileName)
        val partial = File(downloadsDir, "${archive.name}.part")
        val rootfs = rootfsDir(distro)
        var extractionStarted = false

        try {
            downloadsDir.mkdirs()

            val cachedArchiveIsValid = archive.exists() &&
                sha256(archive).equals(distro.sha256, ignoreCase = true)
            if (!cachedArchiveIsValid) {
                archive.delete()
                partial.delete()
                downloader.download(distro.downloadUrl, partial).collect { progress ->
                    emit(InstallState.Downloading(progress.bytesRead, progress.totalBytes))
                }
                if (!partial.renameTo(archive)) {
                    throw IOException("Não foi possível finalizar o download do rootfs.")
                }
            }

            emit(InstallState.Verifying)
            val actualSha = sha256(archive)
            if (!actualSha.equals(distro.sha256, ignoreCase = true)) {
                archive.delete()
                emit(
                    InstallState.Error(
                        "A verificação SHA256 falhou. O ficheiro transferido está corrompido; tenta novamente.",
                    ),
                )
                return@flow
            }

            if (rootfs.exists()) rootfs.deleteRecursively()
            extractionStarted = true
            extractor.extract(archive, rootfs).collect { progress ->
                emit(InstallState.Extracting(progress))
            }
            extractor.prepareRootfs(rootfs)

            metaDir.mkdirs()
            versionFile(distro).writeText(distro.version)
            archive.delete()
            emit(InstallState.Ready)
        } catch (e: CancellationException) {
            partial.delete()
            if (extractionStarted) rootfs.deleteRecursively()
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao instalar ${distro.id}", e)
            partial.delete()
            if (extractionStarted) rootfs.deleteRecursively()
            emit(InstallState.Error(e.message ?: "Erro inesperado durante a instalação."))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun uninstall(distro: Distro): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            rootfsDir(distro).deleteRecursively()
            versionFile(distro).delete()
            Unit
        }
    }

    private companion object {
        const val TAG = "FileDistroRepository"
    }
}
