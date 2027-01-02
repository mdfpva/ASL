package com.mdfpva.asl.data.repository

import android.util.Log
import com.mdfpva.asl.core.rootfs.RootfsDownloader
import com.mdfpva.asl.core.rootfs.RootfsExtractor
import com.mdfpva.asl.core.rootfs.Sha256
import com.mdfpva.asl.core.rootfs.deleteTree
import com.mdfpva.asl.core.proot.ProotExecutor
import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroCatalog
import com.mdfpva.asl.domain.model.InstallState
import com.mdfpva.asl.domain.model.DistroInstance
import com.mdfpva.asl.domain.model.asDistro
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
import java.util.Locale
import java.util.Properties
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Filesystem-backed implementation of [DistroRepository].
 *
 * Layout inside `filesDir`:
 *   downloads/<instance-id>-<archive-name> (temporary; deleted after install)
 *   distros/<instance-id>/                 (extracted rootfs)
 *   meta/<instance-id>.version             (installation-complete marker)
 *   meta/<instance-id>.instance            (definition ID and display name)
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
    private val instanceLock = Any()
    private fun lock(distro: Distro) = locks.computeIfAbsent(distro.id) { Mutex() }

    override fun instances(): List<DistroInstance> = synchronized(instanceLock) {
        registeredInstances().values.map { instance ->
            val definition = DistroCatalog.byId(instance.definitionId)
            instance.copy(
                installed = definition != null && isInstalled(
                    definition.copy(id = instance.id, displayName = instance.name),
                ),
            )
        }.sortedWith(
            compareBy<DistroInstance> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id },
        )
    }

    /**
     * Reads metadata and records known legacy installations without walking
     * every rootfs. Callers resolving one ID (for navigation/runtime setup) use
     * this path so app startup does not scale with the number of large distros.
     */
    private fun registeredInstances(): LinkedHashMap<String, DistroInstance> {
        metaDir.mkdirs()
        val persisted = readInstances().associateByTo(linkedMapOf()) { it.id }

        // Existing releases used the catalog ID as both the distro type and
        // installation ID. Register those installations in place: do not
        // rename their directories or touch their rootfs contents.
        installedIds().forEach { legacyId ->
            if (legacyId !in persisted) {
                DistroCatalog.byId(legacyId)?.let { definition ->
                    val legacy = DistroInstance(
                        id = legacyId,
                        definitionId = definition.id,
                        name = definition.displayName,
                        installed = true,
                    )
                    writeInstance(legacy)
                    persisted[legacy.id] = legacy
                }
            }
        }
        return persisted
    }

    override fun createInstance(definitionId: String, name: String): Result<DistroInstance> =
        synchronized(instanceLock) {
            runCatching {
                val definition = DistroCatalog.byId(definitionId)
                    ?: throw IOException("Unknown Linux distribution.")
                val normalizedName = validateInstanceName(name)
                val current = registeredInstances().values
                if (current.any {
                        it.definitionId == definition.id &&
                            it.name.lowercase(Locale.ROOT) == normalizedName.lowercase(Locale.ROOT)
                    }
                ) {
                    throw IOException("An instance with this name already exists.")
                }
                val instance = DistroInstance(
                    id = "${definition.id}-${UUID.randomUUID()}",
                    definitionId = definition.id,
                    name = normalizedName,
                    installed = false,
                )
                writeInstance(instance)
                instance
            }
        }

    override fun renameInstance(instanceId: String, name: String): Result<DistroInstance> =
        synchronized(instanceLock) {
            runCatching {
                val normalizedName = validateInstanceName(name)
                val current = registeredInstances().values
                val instance = current.firstOrNull { it.id == instanceId }
                    ?: throw IOException("Linux installation not found.")
                if (current.any {
                        it.id != instance.id &&
                            it.definitionId == instance.definitionId &&
                            it.name.lowercase(Locale.ROOT) == normalizedName.lowercase(Locale.ROOT)
                    }
                ) {
                    throw IOException("An instance with this name already exists.")
                }
                instance.copy(
                    name = normalizedName,
                    installed = DistroCatalog.byId(instance.definitionId)?.let { definition ->
                        isInstalled(definition.copy(id = instance.id, displayName = normalizedName))
                    } ?: false,
                ).also(::writeInstance)
            }
        }

    override fun distroForInstance(instanceId: String): Distro? = synchronized(instanceLock) {
        registeredInstances()[instanceId]?.let { instance ->
            DistroCatalog.byId(instance.definitionId)?.let(instance::asDistro)
        }
    }

    override fun installedDistros(): List<Distro> =
        instances().asSequence()
            .filter { it.installed }
            .mapNotNull { instance ->
                DistroCatalog.byId(instance.definitionId)?.let(instance::asDistro)
            }
            .toList()

    override fun deleteInstance(instanceId: String): Result<Unit> = synchronized(instanceLock) {
        runCatching {
            val instance = registeredInstances()[instanceId]
                ?: throw IOException("Linux installation not found.")
            val definition = DistroCatalog.byId(instance.definitionId)
                ?: throw IOException("Unknown Linux distribution.")
            val distro = instance.asDistro(definition)
            if (!Files.notExists(rootfsDir(distro).toPath(), NOFOLLOW_LINKS)) {
                throw IOException("Remove the Linux root filesystem before deleting its instance.")
            }
            Files.deleteIfExists(File(metaDir, "${instance.id}$INSTANCE_SUFFIX").toPath())
            Unit
        }
    }

    private fun readInstances(): List<DistroInstance> =
        metaDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(INSTANCE_SUFFIX) }
            ?.mapNotNull { file ->
                runCatching {
                    val properties = Properties()
                    file.inputStream().use(properties::load)
                    val id = properties.getProperty("id") ?: return@runCatching null
                    val definitionId = properties.getProperty("definitionId")
                        ?: return@runCatching null
                    val name = properties.getProperty("name") ?: return@runCatching null
                    if (!isSafeInstanceId(id) || file.name != "$id$INSTANCE_SUFFIX") {
                        return@runCatching null
                    }
                    if (DistroCatalog.byId(definitionId) == null) return@runCatching null
                    DistroInstance(
                        id = id,
                        definitionId = definitionId,
                        name = validateInstanceName(name),
                        installed = false,
                    )
                }.getOrNull()
            }
            ?: emptyList()

    private fun writeInstance(instance: DistroInstance) {
        require(isSafeInstanceId(instance.id)) { "Invalid Linux installation ID." }
        val properties = Properties().apply {
            setProperty("id", instance.id)
            setProperty("definitionId", instance.definitionId)
            setProperty("name", validateInstanceName(instance.name))
        }
        metaDir.mkdirs()
        val target = File(metaDir, "${instance.id}$INSTANCE_SUFFIX")
        val temp = File.createTempFile(".${instance.id}-", ".tmp", metaDir)
        try {
            temp.outputStream().use { properties.store(it, "ASL Linux installation") }
            try {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } finally {
            temp.delete()
        }
    }

    private fun validateInstanceName(name: String): String {
        val normalized = name.trim()
        if (normalized.isEmpty() || normalized.length > MAX_INSTANCE_NAME_LENGTH) {
            throw IOException("Name must contain 1–$MAX_INSTANCE_NAME_LENGTH characters.")
        }
        if (normalized.any(Char::isISOControl)) {
            throw IOException("Name cannot contain control characters.")
        }
        return normalized
    }

    private fun isSafeInstanceId(id: String): Boolean =
        id.isNotBlank() &&
            id != "." &&
            id != ".." &&
            id.matches(Regex("[A-Za-z0-9._-]{1,120}"))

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

            val archive = rootfsArchiveFile(downloadsDir, distro)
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
        val command = packageIndexRefreshCommand(distro.definitionId)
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
        const val INSTANCE_SUFFIX = ".instance"
        const val MAX_INSTANCE_NAME_LENGTH = 48
        const val PACKAGE_INDEX_TIMEOUT_MS = 5 * 60 * 1000L
        const val MAX_WARNING_DETAILS_LENGTH = 500
    }
}

internal fun packageIndexRefreshCommand(distroId: String): String? = when (distroId) {
    "debian", "ubuntu" -> "DEBIAN_FRONTEND=noninteractive apt-get update"
    "alpine" -> "apk update"
    else -> null
}

/** Separate archive/cache paths prevent concurrent same-family installs colliding. */
internal fun rootfsArchiveFile(downloadsDir: File, distro: Distro): File =
    File(downloadsDir, "${distro.id}-${distro.archiveFileName}")
