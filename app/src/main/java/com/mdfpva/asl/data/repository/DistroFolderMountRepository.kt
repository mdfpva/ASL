package com.mdfpva.asl.data.repository

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Build
import android.os.storage.StorageManager
import com.mdfpva.asl.R
import com.mdfpva.asl.domain.repository.DistroRepository
import java.io.File
import java.io.IOException

data class DistroFolderMount(
    val distroId: String,
    val hostDirectory: String,
    val guestDirectory: String,
)

/**
 * Persistent PRoot bind mounts from Android shared-storage folders into a
 * distro. SAF content URIs are intentionally unsupported: PRoot requires a
 * real host path, which SAF does not provide.
 */
class DistroFolderMountRepository(
    context: Context,
    private val distros: DistroRepository,
) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val allFilesAccessSupported =
        context.applicationContext.resources.getBoolean(R.bool.feature_all_files_access)

    @Synchronized
    fun all(): List<DistroFolderMount> = if (!allFilesAccessSupported) emptyList() else preferences.all.mapNotNull { (key, value) ->
        val distroId = key.substringBefore('|', "")
        val guestPath = key.substringAfter('|', "")
        val hostPath = value as? String ?: return@mapNotNull null
        if (distroId.isBlank() || guestPath.isBlank()) return@mapNotNull null
        DistroFolderMount(distroId, hostPath, guestPath)
    }.sortedWith(compareBy(DistroFolderMount::distroId, DistroFolderMount::guestDirectory))

    fun forDistro(distroId: String): List<DistroFolderMount> =
        all().filter { it.distroId == distroId }

    @Synchronized
    fun add(distroId: String, androidUri: String, guestPath: String): Result<DistroFolderMount> = runCatching {
        val distro = distros.distroForInstance(distroId)
            ?: throw IOException("Unknown Linux installation.")
        if (!distros.isInstalled(distro)) throw IOException("Install this distribution before linking a folder.")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !Environment.isExternalStorageManager()) {
            throw IOException("Enable shared-storage access before creating a live folder link.")
        }
        val source = File(Uri.parse(androidUri).path ?: "").canonicalFile
        val roots = sharedStorageRoots().map { it.canonicalFile }
        if (!source.isDirectory || !source.canRead() || !source.canWrite() || source.absolutePath.contains(':') ||
            roots.none { source == it || source.toPath().startsWith(it.toPath()) }
        ) {
            throw IOException("Choose a writable folder in Android shared storage.")
        }

        val normalizedGuest = normalizeGuestPath(guestPath)
        val root = distros.rootfsDir(distro).canonicalFile
        var target = root
        normalizedGuest.removePrefix("/").split('/').filter { it.isNotEmpty() }.forEach { segment ->
            target = File(target, segment)
            if (java.nio.file.Files.isSymbolicLink(target.toPath())) {
                throw IOException("The Linux mount point cannot pass through a symbolic link.")
            }
        }
        val canonicalTarget = target.canonicalFile
        if (canonicalTarget != root && !canonicalTarget.toPath().startsWith(root.toPath())) {
            throw IOException("The Linux mount point is outside the distribution.")
        }
        if (canonicalTarget.exists() && !canonicalTarget.isDirectory) {
            throw IOException("The Linux mount point exists but is not a directory.")
        }
        if (canonicalTarget.isDirectory && canonicalTarget.list()?.isNotEmpty() == true) {
            throw IOException("Choose an empty Linux folder so the mount does not hide existing distro files.")
        }
        if (!canonicalTarget.exists() && !canonicalTarget.mkdirs()) {
            throw IOException("Could not create the Linux mount-point directory.")
        }

        val mount = DistroFolderMount(distroId, source.absolutePath, normalizedGuest)
        val key = "$distroId|$normalizedGuest"
        preferences.edit().putString(key, source.absolutePath).apply()
        mount
    }

    @Synchronized
    fun remove(mount: DistroFolderMount) {
        preferences.edit().remove("${mount.distroId}|${mount.guestDirectory}").apply()
    }

    @Synchronized
    fun removeForDistro(distroId: String) {
        val editor = preferences.edit()
        preferences.all.keys
            .filter { it.startsWith("$distroId|") }
            .forEach(editor::remove)
        editor.apply()
    }

    private fun normalizeGuestPath(path: String): String {
        if (!path.startsWith('/') || path.contains('\u0000') || path.contains(':') || path.contains('|')) {
            throw IOException("Enter an absolute Linux folder path such as /mnt/shared.")
        }
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.any { it == "." || it == ".." }) throw IOException("Relative path segments are not allowed.")
        val normalized = "/" + segments.joinToString("/")
        if (normalized == "/") throw IOException("The Linux root directory cannot be replaced.")
        if (normalized in RESERVED_PATHS || RESERVED_PATHS.any { normalized.startsWith("$it/") } ||
            normalized in RESERVED_EXACT_PATHS
        ) {
            throw IOException("That Linux system directory cannot be used as a mount point.")
        }
        return normalized
    }

    private fun sharedStorageRoots(): List<File> {
        val primary = Environment.getExternalStorageDirectory()
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            preferencesStorageManager().storageVolumes.mapNotNull { volume ->
                runCatching { volume.directory }.getOrNull()
            }
        } else listOf(primary)
        return (volumes + primary).filter { it.isDirectory }
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
    }

    private fun preferencesStorageManager(): StorageManager =
        storageManager ?: throw IOException("Android storage service is unavailable.")

    private val storageManager: StorageManager? by lazy {
        contextForStorage.getSystemService(StorageManager::class.java)
    }

    private val contextForStorage = context.applicationContext

    companion object {
        private const val PREFERENCES = "distro_folder_mounts"
        private val RESERVED_PATHS = setOf("/dev", "/proc", "/sys")
        private val RESERVED_EXACT_PATHS =
            setOf("/bin", "/boot", "/etc", "/lib", "/lib64", "/root", "/run", "/sbin", "/usr", "/var")
    }
}
