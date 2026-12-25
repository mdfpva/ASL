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
import java.nio.file.Files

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
    glibcCompatLibrary: (() -> ByteArray)? = null,
    private val extractor: RootfsExtractor = RootfsExtractor(compatLibrary = glibcCompatLibrary),
    private val sha256: (File) -> String = Sha256::ofFile,
) : DistroRepository {

    private val downloadsDir = File(baseDir, "downloads")
    private val distrosDir = File(baseDir, "distros")
    private val metaDir = File(baseDir, "meta")

    override fun rootfsDir(distro: Distro): File = File(distrosDir, distro.id)

    private fun versionFile(distro: Distro): File = File(metaDir, "${distro.id}$VERSION_SUFFIX")

    override fun installedIds(): Set<String> = metaDir.listFiles()
        ?.filter { it.isFile && it.name.endsWith(VERSION_SUFFIX) }
        ?.map { it.name.removeSuffix(VERSION_SUFFIX) }
        ?.toSet()
        ?: emptySet()

    override fun isInstalled(distro: Distro): Boolean {
        val marker = versionFile(distro)
        if (!marker.exists() || marker.readText().trim() != distro.version) return false
        // Os symlinks absolutos do rootfs (ex.: /bin/sh -> /bin/busybox ou
        // -> /bin/dash) NÃO resolvem a partir do sistema anfitrião (Android).
        // Por isso validamos entradas que existem em todas as distros sem seguir
        // o link: `/bin/sh` e `/etc/os-release`.
        val rootfs = rootfsDir(distro)
        return entryExists(rootfs, "bin/sh") && entryExists(rootfs, "etc/os-release")
    }

    /** True se o caminho existir no rootfs (regular, diretório ou symlink, mesmo pendente). */
    private fun entryExists(rootfs: File, relativePath: String): Boolean {
        val path = File(rootfs, relativePath).toPath()
        return Files.isRegularFile(path) || Files.isDirectory(path) || Files.isSymbolicLink(path)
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
                    throw IOException("Could not finish downloading the rootfs.")
                }
            }

            emit(InstallState.Verifying)
            val actualSha = sha256(archive)
            if (!actualSha.equals(distro.sha256, ignoreCase = true)) {
                archive.delete()
                emit(
                    InstallState.Error(
                        "SHA256 verification failed. The downloaded file is corrupted; please try again.",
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
            Log.e(TAG, "Failed to install ${distro.id}", e)
            partial.delete()
            if (extractionStarted) rootfs.deleteRecursively()
            emit(InstallState.Error(e.message ?: "Unexpected error during installation."))
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun ensurePrepared(distro: Distro): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (isInstalled(distro)) {
                extractor.prepareRootfs(rootfsDir(distro))
            }
            Unit
        }
    }

    override suspend fun uninstall(distro: Distro): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            rootfsDir(distro).deleteRecursively()
            versionFile(distro).delete()
            Unit
        }
    }

    private companion object {
        const val TAG = "FileDistroRepository"
        const val VERSION_SUFFIX = ".version"
    }
}
