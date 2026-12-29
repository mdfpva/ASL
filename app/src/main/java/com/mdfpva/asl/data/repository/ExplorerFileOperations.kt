package com.mdfpva.asl.data.repository

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Build
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.mdfpva.asl.R
import com.mdfpva.asl.domain.model.DistroCatalog
import com.mdfpva.asl.domain.repository.DistroRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

enum class ExplorerStorage { ANDROID, DISTRO }

data class ExplorerFileRef(
    val storage: ExplorerStorage,
    val uri: String = "",
    val distroId: String = "",
    val relativePath: String = "",
)

data class ExplorerClipboard(
    val source: ExplorerFileRef,
    val cut: Boolean,
    val name: String,
)

/**
 * File-level copy/cut/paste shared by the distro and Android explorers.
 * Copies are recursive, never overwrite a destination, and reject symlinks
 * in distro roots so a transfer cannot escape the selected root filesystem.
 */
class ExplorerFileOperations(
    context: Context,
    private val distros: DistroRepository,
) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val allFilesAccessSupported =
        appContext.resources.getBoolean(R.bool.feature_all_files_access)
    private val _clipboard = MutableStateFlow<ExplorerClipboard?>(null)
    val clipboard: StateFlow<ExplorerClipboard?> = _clipboard.asStateFlow()

    fun copy(source: ExplorerFileRef, name: String) {
        _clipboard.value = ExplorerClipboard(source, cut = false, name = name)
    }

    fun cut(source: ExplorerFileRef, name: String) {
        _clipboard.value = ExplorerClipboard(source, cut = true, name = name)
    }

    fun pasteInto(destination: ExplorerFileRef): Result<Unit> = runCatching {
        val clip = _clipboard.value ?: throw IOException("Clipboard is empty.")
        if (!isDirectory(destination)) throw IOException("The destination is not a folder.")
        if (isDirectory(clip.source) && contains(clip.source, destination)) {
            throw IOException("A folder cannot be pasted inside itself.")
        }

        copyNode(clip.source, destination, clip.name)
        if (clip.cut) {
            deleteNode(clip.source)
        }
        _clipboard.value = null
    }

    fun clearClipboard() {
        _clipboard.value = null
    }

    private fun copyNode(source: ExplorerFileRef, destinationParent: ExplorerFileRef, name: String) {
        if (exists(destinationParent, name)) {
            throw IOException("“$name” already exists here; nothing was overwritten.")
        }
        if (isDirectory(source)) {
            val created = createDirectory(destinationParent, name)
            try {
                children(source).forEach { child -> copyNode(child, created, itemName(child)) }
            } catch (error: Exception) {
                try {
                    deleteNode(created)
                } catch (_: Exception) {
                    // Best-effort rollback; preserve the original copy failure.
                }
                throw error
            }
            return
        }
        val created = createFile(destinationParent, name)
        try {
            openInput(source).use { input ->
                openOutput(created).use { output -> input.copyTo(output) }
            }
        } catch (error: Exception) {
            try {
                deleteNode(created)
            } catch (_: Exception) {
                // Best-effort rollback; preserve the original copy failure.
            }
            throw error
        }
    }

    private fun children(ref: ExplorerFileRef): List<ExplorerFileRef> = when (ref.storage) {
        ExplorerStorage.DISTRO -> safeDistroFile(ref).listFiles().orEmpty().map { child ->
            if (Files.isSymbolicLink(child.toPath())) throw IOException("Copying symbolic links is not supported.")
            ref.copy(relativePath = join(ref.relativePath, child.name))
        }
        ExplorerStorage.ANDROID -> if (isSharedFileUri(ref.uri)) {
            checkedSharedFile(ref.uri).listFiles().orEmpty().map { ref.copy(uri = sharedUri(it)) }
        } else {
            safChildUris(ref.uri).map { ref.copy(uri = it) }
        }
    }

    private fun contains(parent: ExplorerFileRef, candidate: ExplorerFileRef): Boolean {
        if (sameLocation(parent, candidate)) return true
        if (!isDirectory(parent)) return false
        if (parent.storage != candidate.storage) return false
        return when (parent.storage) {
            ExplorerStorage.DISTRO -> parent.distroId == candidate.distroId &&
                candidate.relativePath.startsWith(parent.relativePath.trimEnd('/') + "/")
            ExplorerStorage.ANDROID -> if (isSharedFileUri(parent.uri) && isSharedFileUri(candidate.uri)) {
                val parentFile = checkedSharedFile(parent.uri).canonicalFile
                val candidateFile = checkedSharedFile(candidate.uri).canonicalFile
                candidateFile != parentFile && candidateFile.toPath().startsWith(parentFile.toPath())
            } else {
                children(parent).any { child -> contains(child, candidate) }
            }
        }
    }

    private fun sameLocation(left: ExplorerFileRef, right: ExplorerFileRef): Boolean =
        when {
            left.storage != right.storage -> false
            left.storage == ExplorerStorage.DISTRO ->
                left.distroId == right.distroId && left.relativePath == right.relativePath
            isSharedFileUri(left.uri) && isSharedFileUri(right.uri) ->
                checkedSharedFile(left.uri).canonicalFile == checkedSharedFile(right.uri).canonicalFile
            else -> left.uri == right.uri
        }

    private fun itemName(ref: ExplorerFileRef): String = when (ref.storage) {
        ExplorerStorage.DISTRO -> ref.relativePath.substringAfterLast('/').ifEmpty { "/" }
        ExplorerStorage.ANDROID -> if (isSharedFileUri(ref.uri)) {
            checkedSharedFile(ref.uri).name
        } else document(ref.uri).name ?: "unnamed"
    }

    private fun isDirectory(ref: ExplorerFileRef): Boolean = when (ref.storage) {
        ExplorerStorage.DISTRO -> Files.isDirectory(safeDistroFile(ref).toPath(), LinkOption.NOFOLLOW_LINKS)
        ExplorerStorage.ANDROID -> if (isSharedFileUri(ref.uri)) {
            checkedSharedFile(ref.uri).isDirectory
        } else document(ref.uri).isDirectory
    }

    private fun exists(parent: ExplorerFileRef, name: String): Boolean = when (parent.storage) {
        ExplorerStorage.DISTRO -> File(safeDistroFile(parent), name).exists()
        ExplorerStorage.ANDROID -> if (isSharedFileUri(parent.uri)) {
            File(checkedSharedFile(parent.uri), name).exists()
        } else children(parent).any { itemName(it) == name }
    }

    private fun createDirectory(parent: ExplorerFileRef, name: String): ExplorerFileRef = when (parent.storage) {
        ExplorerStorage.DISTRO -> {
            val childPath = join(parent.relativePath, name)
            val child = safeDistroFile(parent.copy(relativePath = childPath))
            if (!child.mkdir()) throw IOException("Could not create “$name”.")
            parent.copy(relativePath = childPath)
        }
        ExplorerStorage.ANDROID -> if (isSharedFileUri(parent.uri)) {
            val child = File(checkedSharedFile(parent.uri), name)
            if (!child.mkdir()) throw IOException("Could not create “$name”.")
            parent.copy(uri = sharedUri(child))
        } else {
            val child = DocumentsContract.createDocument(
                resolver,
                safDocumentUri(parent.uri),
                DocumentsContract.Document.MIME_TYPE_DIR,
                name,
            ) ?: throw IOException("Android could not create “$name”.")
            parent.copy(uri = safTreeUri(parent.uri, child).toString())
        }
    }

    private fun createFile(parent: ExplorerFileRef, name: String): ExplorerFileRef = when (parent.storage) {
        ExplorerStorage.DISTRO -> {
            val childPath = join(parent.relativePath, name)
            val child = safeDistroFile(parent.copy(relativePath = childPath))
            if (!child.createNewFile()) throw IOException("Could not create “$name”.")
            parent.copy(relativePath = childPath)
        }
        ExplorerStorage.ANDROID -> if (isSharedFileUri(parent.uri)) {
            val child = File(checkedSharedFile(parent.uri), name)
            if (!child.createNewFile()) throw IOException("Could not create “$name”.")
            parent.copy(uri = sharedUri(child))
        } else {
            val child = DocumentsContract.createDocument(
                resolver,
                safDocumentUri(parent.uri),
                "application/octet-stream",
                name,
            ) ?: throw IOException("Android could not create “$name”.")
            parent.copy(uri = safTreeUri(parent.uri, child).toString())
        }
    }

    private fun openInput(ref: ExplorerFileRef) = when (ref.storage) {
        ExplorerStorage.DISTRO -> FileInputStream(safeDistroFile(ref))
        ExplorerStorage.ANDROID -> if (isSharedFileUri(ref.uri)) {
            FileInputStream(checkedSharedFile(ref.uri))
        } else {
            resolver.openInputStream(Uri.parse(ref.uri)) ?: throw IOException("Android could not read this file.")
        }
    }

    private fun openOutput(target: ExplorerFileRef) = when (target.storage) {
        ExplorerStorage.DISTRO -> FileOutputStream(safeDistroFile(target))
        ExplorerStorage.ANDROID -> if (isSharedFileUri(target.uri)) {
            FileOutputStream(checkedSharedFile(target.uri))
        } else {
            resolver.openOutputStream(safDocumentUri(target.uri), "w")
                ?: throw IOException("Android could not write “${itemName(target)}”.")
        }
    }

    private fun deleteNode(ref: ExplorerFileRef) {
        when (ref.storage) {
            ExplorerStorage.DISTRO -> {
                val file = safeDistroFile(ref)
                if (!file.deleteRecursively()) throw IOException("Copied the item, but could not remove the original.")
            }
            ExplorerStorage.ANDROID -> {
                val deleted = if (isSharedFileUri(ref.uri)) {
                    val file = checkedSharedFile(ref.uri)
                    sharedStorageRoots().none { it.canonicalFile == file.canonicalFile } && file.deleteRecursively()
                } else document(ref.uri).delete()
                if (!deleted) throw IOException("Copied the item, but could not remove the original.")
            }
        }
    }

    private fun document(uri: String): DocumentFile {
        val parsed = Uri.parse(uri)
        return (if (android.provider.DocumentsContract.isTreeUri(parsed)) {
            DocumentFile.fromSingleUri(appContext, safDocumentUri(uri))
        } else {
            DocumentFile.fromSingleUri(appContext, parsed)
        }) ?: throw IOException("Android could not open this folder.")
    }

    private fun safDocumentUri(uriString: String): Uri {
        val uri = Uri.parse(uriString)
        if (!DocumentsContract.isTreeUri(uri)) return uri
        val documentId = if (uri.pathSegments.contains("document")) {
            DocumentsContract.getDocumentId(uri)
        } else {
            DocumentsContract.getTreeDocumentId(uri)
        }
        return DocumentsContract.buildDocumentUriUsingTree(uri, documentId)
    }

    private fun safTreeUri(parentUri: String, createdUri: Uri): Uri {
        val parent = Uri.parse(parentUri)
        if (!DocumentsContract.isTreeUri(parent)) return createdUri
        val childId = DocumentsContract.getDocumentId(createdUri)
        return DocumentsContract.buildDocumentUriUsingTree(parent, childId)
    }

    private fun safChildUris(uriString: String): List<String> {
        val uri = Uri.parse(uriString)
        if (!DocumentsContract.isTreeUri(uri)) {
            throw IOException("Android did not provide a writable folder grant.")
        }
        val documentId = if (uri.pathSegments.contains("document")) {
            DocumentsContract.getDocumentId(uri)
        } else {
            DocumentsContract.getTreeDocumentId(uri)
        }
        val result = mutableListOf<String>()
        resolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(uri, documentId),
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
            null,
            null,
            null,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            while (cursor.moveToNext()) {
                result += DocumentsContract.buildDocumentUriUsingTree(uri, cursor.getString(idColumn)).toString()
            }
        } ?: throw IOException("Android could not list this folder.")
        return result
    }

    private fun safeDistroFile(ref: ExplorerFileRef): File {
        val distro = DistroCatalog.byId(ref.distroId) ?: throw IOException("Unknown Linux distribution.")
        val root = distros.rootfsDir(distro).canonicalFile
        if (ref.relativePath.startsWith('/') || ref.relativePath.split('/').any { it == ".." }) {
            throw IOException("Invalid Linux path.")
        }
        var current = root
        ref.relativePath.split('/').filter { it.isNotEmpty() }.forEach { segment ->
            current = File(current, segment)
            if (Files.isSymbolicLink(current.toPath())) throw IOException("Symbolic links are not followed.")
        }
        val resolved = current.canonicalFile
        if (resolved != root && !resolved.toPath().startsWith(root.toPath())) {
            throw IOException("Linux path is outside the distribution.")
        }
        return resolved
    }

    private fun checkedSharedFile(uri: String): File {
        if (!allFilesAccessSupported ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
            !Environment.isExternalStorageManager()
        ) {
            throw IOException("Shared-storage permission is not enabled.")
        }
        val target = File(Uri.parse(uri).path ?: "").canonicalFile
        val roots = sharedStorageRoots().map { it.canonicalFile }
        if (roots.none { target == it || target.toPath().startsWith(it.toPath()) }) {
            throw IOException("Path is outside shared storage.")
        }
        return target
    }

    private fun sharedStorageRoots(): List<File> {
        val primary = Environment.getExternalStorageDirectory()
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            appContext.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volume ->
                runCatching { volume.directory }.getOrNull()
            }
        } else listOf(primary)
        return (volumes + primary).filter { it.isDirectory }
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
    }

    private fun isSharedFileUri(uri: String) = uri.startsWith("file://")
    private fun sharedUri(file: File) = "file://" + file.absolutePath
    private fun join(parent: String, name: String) = if (parent.isEmpty()) name else "$parent/$name"
}
