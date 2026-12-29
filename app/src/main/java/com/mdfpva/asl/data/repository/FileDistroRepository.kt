package com.mdfpva.asl.data.repository

import android.util.Log
import com.mdfpva.asl.core.rootfs.RootfsDownloader
import com.mdfpva.asl.core.rootfs.RootfsExtractor
import com.mdfpva.asl.core.rootfs.Sha256
import com.mdfpva.asl.core.proot.ProotExecutor
import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.InstallState
import com.mdfpva.asl.domain.repository.DistroRepository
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
 * Filesystem-backed implementation of [DistroRepository].
 *
 * Layout inside `filesDir`:
 *   downloads/<id>-<version>.tar.gz (temporary; deleted after installation)
 *   distros/<id>/                   (extracted rootfs)
 *   meta/<id>.version               (installation-complete marker)
 */
class FileDistroRepository(
    private val baseDir: File,
    private val downloader: RootfsDownloader = RootfsDownloader(),
    glibcCompatLibrary: (() -> ByteArray)? = null,
    apkCompatLibrary: (() -> ByteArray)? = null,
    private val extractor: RootfsExtractor = RootfsExtractor(
        compatLibrary = glibcCompatLibrary,
        apkCompatLibrary = apkCompatLibrary,
    ),
    private val sha256: (File) -> String = Sha256::ofFile,
    private val prootExecutor: ProotExecutor? = null,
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
        // Absolute rootfs symlinks (e.g. /bin/sh -> /bin/busybox or /bin/dash)
        // do NOT resolve from the host system (Android). Validate entries that
        // exist in every distro without following the link: `/bin/sh` and
        // `/etc/os-release`.
        val rootfs = rootfsDir(distro)
        return entryExists(rootfs, "bin/sh") && entryExists(rootfs, "etc/os-release")
    }

    /** True if the path exists in the rootfs (file, directory, or even dangling symlink). */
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
            extractor.configureSshdDefaults(rootfs)

            val packageIndexWarning = prootExecutor?.let { executor ->
                emit(InstallState.RefreshingPackageIndexes)
                refreshPackageIndexes(executor, rootfs, distro)
            }

            metaDir.mkdirs()
            versionFile(distro).writeText(distro.version)
            archive.delete()
            if (packageIndexWarning == null) {
                emit(InstallState.Ready)
            } else {
                emit(InstallState.ReadyWithWarning(packageIndexWarning))
            }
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

    private suspend fun refreshPackageIndexes(
        executor: ProotExecutor,
        rootfs: File,
        distro: Distro,
    ): String? {
        val command = packageIndexRefreshCommand(distro.id)
            ?: return "Automatic package-index refresh is not configured for this distro."
        val result = executor.run(rootfs, command, PACKAGE_INDEX_TIMEOUT_MS)
        val commandResult = result.getOrElse { error ->
            Log.w(TAG, "Could not refresh ${distro.id} package indexes.", error)
            return packageIndexWarning(command, error.message)
        }
        if (commandResult.exitCode != 0) {
            val details = listOf(commandResult.stderr, commandResult.stdout)
                .firstOrNull { it.isNotBlank() }
                ?.trim()
                ?.take(MAX_WARNING_DETAILS_LENGTH)
            Log.w(
                TAG,
                "Package-index refresh for ${distro.id} exited with ${commandResult.exitCode}: $details",
            )
            return packageIndexWarning(command, details)
        }
        return null
    }

    private fun packageIndexWarning(command: String, details: String?): String =
        buildString {
            append("The distro was installed, but package indexes could not be refreshed. ")
            append("Run `$command` in its terminal before installing packages.")
            if (!details.isNullOrBlank()) append("\n$details")
        }

    private companion object {
        const val TAG = "FileDistroRepository"
        const val VERSION_SUFFIX = ".version"
        const val PACKAGE_INDEX_TIMEOUT_MS = 5 * 60 * 1000L
        const val MAX_WARNING_DETAILS_LENGTH = 500
    }
}

internal fun packageIndexRefreshCommand(distroId: String): String? = when (distroId) {
    "debian", "ubuntu" -> "DEBIAN_FRONTEND=noninteractive apt-get update"
    "alpine" -> "apk update"
    else -> null
}
