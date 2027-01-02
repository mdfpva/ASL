package com.mdfpva.asl.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Build
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.database.Cursor
import androidx.documentfile.provider.DocumentFile
import com.mdfpva.asl.R
import com.mdfpva.asl.core.rootfs.deleteTree
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets

data class PhoneStorageRoot(
    val uri: String,
    val name: String,
    val isAppStorage: Boolean = false,
    val isSharedByAllDistros: Boolean = false,
)

data class PhoneStorageEntry(
    val uri: String,
    val name: String,
    val isDirectory: Boolean,
    val isFile: Boolean,
    val sizeBytes: Long,
    val canLink: Boolean = false,
)

/**
 * Access to explicitly selected SAF folders and, only when Android's
 * all-files special access is granted, shared storage through ordinary files.
 */
class PhoneStorageRepository(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val allFilesAccessSupported =
        appContext.resources.getBoolean(R.bool.feature_all_files_access)
    val sharedDirectory: File = File(appContext.filesDir, "shared")
    private val legacyStorageDirectory: File
        get() = appContext.getExternalFilesDir(null) ?: File(appContext.filesDir, "android_storage")

    fun grantedRoots(): List<PhoneStorageRoot> {
        val legacyCopied = copyLegacyStorageIntoShared()
        return storedUris()
            .mapNotNull { uriString -> rootInfo(uriString) }
            .sortedBy { it.name.lowercase() }
            .let { roots ->
            val shared = if (sharedDirectory.isDirectory || sharedDirectory.mkdirs()) {
                PhoneStorageRoot(
                    uri = sharedStorageUri(sharedDirectory),
                    name = "ASL Shared · all Linux installations",
                    isSharedByAllDistros = true,
                )
            } else {
                null
            }
            val appStorage = if (legacyCopied) null else PhoneStorageRoot(
                uri = sharedStorageUri(legacyStorageDirectory),
                name = "Legacy ASL storage · existing data",
                isAppStorage = true,
            )
            val androidRoots = if (hasAllFilesAccess()) {
                sharedStorageRoots().map { directory ->
                    PhoneStorageRoot(sharedStorageUri(directory), sharedStorageName(directory))
                }
            } else {
                emptyList()
            }
            listOfNotNull(shared, appStorage) + androidRoots + roots
        }
    }

    /**
     * Copies the old shared app-private storage into ASL Shared exactly once.
     * The old directory is intentionally retained for existing distro mounts.
     */
    private fun copyLegacyStorageIntoShared(): Boolean {
        if (preferences.getBoolean(KEY_LEGACY_SHARED_MIGRATED, false)) return true
        val copied = LegacyStorageMigration(legacyStorageDirectory, sharedDirectory).copy()
        if (!copied) return false
        return preferences.edit().putBoolean(KEY_LEGACY_SHARED_MIGRATED, true).commit()
    }

    fun addTree(uri: Uri): Result<PhoneStorageRoot> = runCatching {
        val root = DocumentFile.fromTreeUri(appContext, uri)
            ?: throw IOException("Android could not open the selected folder.")
        if (!root.isDirectory || !root.canRead()) {
            throw IOException("The selected folder is not readable.")
        }

        resolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        val uris = storedUris().toMutableSet().apply { add(uri.toString()) }
        preferences.edit().putStringSet(KEY_GRANTED_URIS, uris).apply()
        PhoneStorageRoot(uri.toString(), root.name ?: "Shared folder")
    }

    fun removeTree(uriString: String) {
        val uri = Uri.parse(uriString)
        try {
            resolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
            // The grant may already have been revoked by Android.
        }
        val uris = storedUris().toMutableSet().apply { remove(uriString) }
        preferences.edit().putStringSet(KEY_GRANTED_URIS, uris).apply()
    }

    fun list(uriString: String): Result<List<PhoneStorageEntry>> = runCatching {
        if (uriString.startsWith(FILE_URI_PREFIX)) {
            val directory = file(uriString)
            if (!directory.isDirectory || !directory.canRead()) {
                throw IOException("This shared-storage folder is not readable.")
            }
            val linkAllowed = hasAllFilesAccess()
            return@runCatching directory.listFiles().orEmpty().map { child ->
                PhoneStorageEntry(
                    sharedStorageUri(child),
                    child.name,
                    child.isDirectory,
                    child.isFile,
                    if (child.isFile) child.length() else 0L,
                    canLink = linkAllowed && child.isDirectory,
                )
            }.sortedWith(compareBy<PhoneStorageEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
        }
        val directory = document(uriString)
        if (!directory.isDirectory || !directory.canRead()) {
            throw IOException("This Android folder is not readable.")
        }
        listSafChildren(uriString)
    }

    fun readText(uriString: String): Result<String> = runCatching {
        if (uriString.startsWith(FILE_URI_PREFIX)) {
            val target = file(uriString)
            if (!target.isFile || !target.canRead()) throw IOException("This item is not a readable file.")
            if (target.length() > MAX_PREVIEW_BYTES) throw IOException("File is too large to preview (maximum 256 KiB).")
            val bytes = target.readBytes()
            if (bytes.any { it == 0.toByte() }) throw IOException("This file appears to be binary.")
            return@runCatching String(bytes, StandardCharsets.UTF_8)
        }
        val file = document(uriString)
        if (!file.isFile || !file.canRead()) {
            throw IOException("This Android item is not a readable file.")
        }
        val bytes = resolver.openInputStream(file.uri)?.use(::readBounded)
            ?: throw IOException("Android could not open this file.")
        if (bytes.any { it == 0.toByte() }) {
            throw IOException("This file appears to be binary and cannot be previewed as text.")
        }
        String(bytes, StandardCharsets.UTF_8)
    }

    fun createDirectory(parentUri: String, name: String): Result<Unit> = runCatching {
        validateName(name)
        if (parentUri.startsWith(FILE_URI_PREFIX)) {
            val parent = file(parentUri)
            if (!parent.isDirectory || !parent.canWrite()) throw IOException("Shared-storage folder is not writable.")
            if (!File(parent, name).mkdir()) throw IOException("Could not create the folder.")
            return@runCatching
        }
        val parent = document(parentUri)
        if (!parent.isDirectory || !parent.canWrite()) {
            throw IOException("Android does not allow writing to this folder.")
        }
        if (listSafChildren(parentUri).any { it.name == name }) {
            throw IOException("An item with that name already exists.")
        }
        if (DocumentsContract.createDocument(
                resolver,
                safDocumentUri(parentUri),
                DocumentsContract.Document.MIME_TYPE_DIR,
                name,
            ) == null
        ) {
            throw IOException("Android could not create the folder.")
        }
    }

    fun rename(uriString: String, newName: String): Result<Unit> = runCatching {
        validateName(newName)
        if (uriString.startsWith(FILE_URI_PREFIX)) {
            val item = deletionFile(uriString)
            if (isRoot(item)) throw IOException("Cannot rename a storage root.")
            renameSharedStorageItem(item, newName)
            return@runCatching
        }
        val item = document(uriString)
        if (item.name == newName) return@runCatching
        val renamedUri = DocumentsContract.renameDocument(
            resolver,
            safDocumentUri(uriString),
            newName,
        )
        if (renamedUri == null) {
            throw IOException("Android's folder provider does not support renaming this item.")
        }
    }

    fun delete(uriString: String): Result<Unit> = runCatching {
        if (uriString.startsWith(FILE_URI_PREFIX)) {
            val item = deletionFile(uriString)
            if (isRoot(item)) {
                throw IOException("Could not delete this shared-storage item.")
            }
            deleteTree(item.toPath())
            return@runCatching
        }
        val item = document(uriString)
        if (!item.canWrite()) throw IOException("Android does not allow deleting this item.")
        if (!item.delete()) throw IOException("Android could not delete this item.")
    }

    fun rootInfo(uriString: String): PhoneStorageRoot? = runCatching {
        if (uriString.startsWith(FILE_URI_PREFIX)) {
            val root = file(uriString)
            if (!root.isDirectory || !root.canRead()) return@runCatching null
            if (root == sharedDirectory.canonicalFile) {
                return@runCatching PhoneStorageRoot(
                    uriString,
                    "ASL Shared · all Linux installations",
                    isSharedByAllDistros = true,
                )
            }
            if (root == legacyStorageDirectory.canonicalFile) {
                return@runCatching PhoneStorageRoot(
                    uriString,
                    "Legacy ASL storage · existing data",
                    isAppStorage = true,
                )
            }
            return@runCatching PhoneStorageRoot(uriString, sharedStorageName(root))
        }
        val uri = Uri.parse(uriString)
        val root = runCatching { DocumentFile.fromTreeUri(appContext, uri) }.getOrNull()
            ?: return@runCatching null
        if (!root.exists() || !root.isDirectory || !root.canRead()) return@runCatching null
        PhoneStorageRoot(uriString, root.name ?: "Shared folder")
    }.getOrNull()

    private fun document(uriString: String): DocumentFile {
        val uri = Uri.parse(uriString)
        return (if (DocumentsContract.isTreeUri(uri)) {
            DocumentFile.fromSingleUri(appContext, safDocumentUri(uriString))
        } else {
            DocumentFile.fromSingleUri(appContext, uri)
        }) ?: throw IOException("Android could not open this item.")
    }

    private fun safDocumentUri(uriString: String): Uri {
        val uri = Uri.parse(uriString)
        if (!DocumentsContract.isTreeUri(uri)) return uri
        val id = if (uri.pathSegments.contains("document")) {
            DocumentsContract.getDocumentId(uri)
        } else {
            DocumentsContract.getTreeDocumentId(uri)
        }
        return DocumentsContract.buildDocumentUriUsingTree(uri, id)
    }

    private fun listSafChildren(uriString: String): List<PhoneStorageEntry> {
        val uri = Uri.parse(uriString)
        if (!DocumentsContract.isTreeUri(uri)) {
            throw IOException("Android did not grant access to list this folder.")
        }
        val parentId = if (uri.pathSegments.contains("document")) {
            DocumentsContract.getDocumentId(uri)
        } else {
            DocumentsContract.getTreeDocumentId(uri)
        }
        val entries = mutableListOf<PhoneStorageEntry>()
        resolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(uri, parentId),
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            ),
            null,
            null,
            null,
        )?.use { cursor: Cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            while (cursor.moveToNext()) {
                val mime = cursor.getString(mimeColumn)
                entries += PhoneStorageEntry(
                    uri = DocumentsContract.buildDocumentUriUsingTree(uri, cursor.getString(idColumn)).toString(),
                    name = cursor.getString(nameColumn) ?: "(unnamed)",
                    isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR,
                    isFile = mime != DocumentsContract.Document.MIME_TYPE_DIR,
                    sizeBytes = if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) cursor.getLong(sizeColumn) else 0L,
                )
            }
        } ?: throw IOException("Android could not list this folder.")
        return entries.sortedWith(compareBy<PhoneStorageEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

    private fun allowedRoots(): List<File> = buildList {
        add(legacyStorageDirectory)
        add(sharedDirectory)
        if (hasAllFilesAccess()) addAll(sharedStorageRoots())
    }

    internal fun isRoot(target: File): Boolean =
        target == legacyStorageDirectory.canonicalFile ||
            target == sharedDirectory.canonicalFile ||
            allowedRoots().any { it.canonicalFile == target }

    internal fun file(uriString: String): File =
        checkedStoragePath(File(Uri.parse(uriString).path ?: throw IOException("Invalid path.")), allowedRoots())

    internal fun deletionFile(uriString: String): File =
        checkedStorageDeletionPath(
            File(Uri.parse(uriString).path ?: throw IOException("Invalid path.")),
            allowedRoots(),
        )

    private fun sharedStorageRoots(): List<File> {
        val externalRoot = Environment.getExternalStorageDirectory()
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val manager = appContext.getSystemService(StorageManager::class.java)
            manager.storageVolumes.mapNotNull { volume ->
                runCatching { volume.directory }.getOrNull()
            }
        } else {
            listOf(externalRoot)
        }
        return (volumes + externalRoot)
            .filter { it.isDirectory }
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
    }

    private fun sharedStorageName(directory: File): String =
        if (directory.canonicalFile == Environment.getExternalStorageDirectory().canonicalFile) {
            "Android internal storage"
        } else {
            "Android removable storage · ${directory.name}"
        }

    private fun sharedStorageUri(directory: File): String =
        Uri.fromFile(directory).toString()

    private fun hasAllFilesAccess(): Boolean =
        allFilesAccessSupported &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Environment.isExternalStorageManager()

    private fun readBounded(input: java.io.InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (output.size() + read > MAX_PREVIEW_BYTES) {
                throw IOException("File is too large to preview (maximum 256 KiB).")
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun storedUris(): Set<String> =
        preferences.getStringSet(KEY_GRANTED_URIS, emptySet())?.toSet().orEmpty()

    private fun validateName(name: String) {
        if (
            name.isBlank() ||
            name == "." ||
            name == ".." ||
            name.contains('/') ||
            name.contains('\u0000')
        ) {
            throw IOException("Enter a valid name without path separators.")
        }
    }

    companion object {
        private const val PREFERENCES_NAME = "phone_storage_access"
        private const val KEY_GRANTED_URIS = "granted_tree_uris"
        private const val KEY_LEGACY_SHARED_MIGRATED = "legacy_storage_copied_to_shared"
        private const val MAX_PREVIEW_BYTES = 256 * 1024
        private const val FILE_URI_PREFIX = "file://"
    }
}
