package com.mdfpva.asl.data.repository

import android.util.Log
import com.mdfpva.asl.core.rootfs.RootfsDownloader
import com.mdfpva.asl.core.rootfs.RootfsExtractor
import com.mdfpva.asl.core.rootfs.Sha256
import com.mdfpva.asl.core.rootfs.deleteTree
import com.mdfpva.asl.core.proot.ProotExecutor
import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.InstallState
import com.mdfpva.asl.domain.repository.DistroRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.AtomicMoveNotSupportedException
import java.util.concurrent.ConcurrentHashMap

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
    private val locks = ConcurrentHashMap<String, Mutex>()
    private fun lock(distro: Distro) = locks.computeIfAbsent(distro.id) { Mutex() }

    override fun rootfsDir(distro: Distro): File = File(distrosDir, distro.id)

    private fun versionFile(distro: Distro): File = File(metaDir, "${distro.id}$VERSION_SUFFIX")

    override fun installedIds(): Set<String> = metaDir.listFiles()
        ?.filter { it.isFile && it.name.endsWith(VERSION_SUFFIX) }
        ?.map { it.name.removeSuffix(VERSION_SUFFIX) }
        ?.toSet()
        ?: emptySet()

    override fun isInstalled(distro: Distro): Boolean {
        val marker = versionFile(distro)
        // The marker records the original download, not the current catalog version.
        if (!Files.isRegularFile(marker.toPath(), NOFOLLOW_LINKS) || marker.length() == 0L) return false
        // Absolute rootfs symlinks (e.g. /bin/sh -> /bin/busybox or /bin/dash)
        // do NOT resolve from the host system (Android). Validate entries that
        // exist in every distro without following the link: `/bin/sh` and
        // `/etc/os-release`.
        val rootfs = rootfsDir(distro)
        return Files.isDirectory(rootfs.toPath(), NOFOLLOW_LINKS) &&
            entryExists(rootfs, "bin/sh") && entryExists(rootfs, "etc/os-release")
    }

    /** Accept regular files and guest links, including absolute links unresolved on Android. */
    private fun entryExists(rootfs: File, relativePath: String): Boolean {
        val path = File(rootfs, relativePath).toPath()
        return Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.isSymbolicLink(path)
    }

    override fun install(distro: Distro): Flow<InstallState> = flow {
        lock(distro).withLock { emitAll(installLocked(distro)) }
    }.catch { error ->
        if (error !is Exception || error is kotlinx.coroutines.CancellationException) throw error
        Log.e(TAG, "Failed to install ${distro.id}", error)
        emit(InstallState.Error(error.message ?: "Unexpected error during installation."))
    }.flowOn(Dispatchers.IO)

    private fun installLocked(distro: Distro): Flow<InstallState> = flow {
        if (isInstalled(distro)) {
            emit(InstallState.Ready)
            return@flow
        }

        val archive = File(downloadsDir, distro.archiveFileName)
        val partial = File(downloadsDir, "${archive.name}.part")
        val rootfs = rootfsDir(distro)
        if (!Files.notExists(rootfs.toPath(), NOFOLLOW_LINKS)) {
            emit(
                InstallState.Error(
                    "Cannot install over existing distro files. Copy important files elsewhere before deleting this distro.",
                    existingFiles = true,
                ),
            )
            return@flow
        }
        val staging = File(downloadsDir, "${distro.id}.installing")

        try {
            downloadsDir.mkdirs()
            if (Files.exists(staging.toPath(), NOFOLLOW_LINKS)) deleteTree(staging.toPath())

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
            if (!cachedArchiveIsValid && !sha256(archive).equals(distro.sha256, ignoreCase = true)) {
                archive.delete()
                emit(
                    InstallState.Error(
                        "SHA256 verification failed. The downloaded file is corrupted; please try again.",
                    ),
                )
                return@flow
            }

            extractor.extract(archive, staging).collect { progress ->
                emit(InstallState.Extracting(progress))
            }
            if (!entryExists(staging, "bin/sh") || !entryExists(staging, "etc/os-release")) {
                throw IOException("The extracted distribution is incomplete.")
            }
            extractor.prepareRootfs(staging, freshInstall = true)
            extractor.configureSshdDefaults(staging)

            val packageIndexWarning = prootExecutor?.let { executor ->
                emit(InstallState.RefreshingPackageIndexes)
                refreshPackageIndexes(executor, staging, distro)
            }

            currentCoroutineContext().ensureActive()
            distrosDir.mkdirs()
            metaDir.mkdirs()
            try {
                Files.move(staging.toPath(), rootfs.toPath(), ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(staging.toPath(), rootfs.toPath())
            }
            writeVersionMarker(distro)
            archive.delete()
            if (packageIndexWarning == null) {
                emit(InstallState.Ready)
            } else {
                emit(InstallState.ReadyWithWarning(packageIndexWarning))
            }
        } finally {
            partial.delete()
            if (Files.exists(staging.toPath(), NOFOLLOW_LINKS)) deleteTree(staging.toPath())
        }
    }

    override suspend fun ensurePrepared(distro: Distro): Result<Unit> = withContext(Dispatchers.IO) {
        lock(distro).withLock {
            try {
                if (isInstalled(distro)) extractor.prepareRootfs(rootfsDir(distro))
                Result.success(Unit)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }

    override suspend fun uninstall(distro: Distro): Result<Unit> = withContext(Dispatchers.IO) {
        lock(distro).withLock {
            try {
                val root = rootfsDir(distro).toPath()
                if (!Files.notExists(root, NOFOLLOW_LINKS)) deleteTree(root)
                Files.deleteIfExists(versionFile(distro).toPath())
                Result.success(Unit)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }

    private fun writeVersionMarker(distro: Distro) {
        val target = versionFile(distro)
        val temp = File.createTempFile(".${distro.id}-", ".tmp", metaDir)
        try {
            temp.writeText(distro.version)
            try {
                Files.move(temp.toPath(), target.toPath(), ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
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
            Log.w(TAG, "Package-index refresh for ${distro.id} exited with ${commandResult.exitCode}")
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
