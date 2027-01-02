package com.mdfpva.asl

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Environment
import com.mdfpva.asl.core.proot.ProotCommandBuilder
import com.mdfpva.asl.core.proot.ProotExecutor
import com.mdfpva.asl.core.terminal.TerminalHistoryStore
import com.mdfpva.asl.data.repository.FileDistroRepository
import com.mdfpva.asl.data.repository.ExplorerFileOperations
import com.mdfpva.asl.data.repository.DistroFolderMountRepository
import com.mdfpva.asl.data.repository.DistroStorageAccessRepository
import com.mdfpva.asl.data.repository.PhoneStorageRepository
import com.mdfpva.asl.domain.repository.DistroRepository
import java.io.File

class AslApplication : Application() {
    lateinit var container: AppContainer
        private set
    val terminalNavigationRequest = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    fun requestTerminalNavigation(distroId: String?) {
        terminalNavigationRequest.value = distroId
    }

    fun consumeTerminalNavigationRequest(distroId: String) {
        if (terminalNavigationRequest.value == distroId) {
            terminalNavigationRequest.value = null
        }
    }

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/**
 * Manual dependency injection (MVP): one instance per process.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val filesDir: File get() = appContext.filesDir
    val terminalHistoryStore: TerminalHistoryStore by lazy {
        TerminalHistoryStore(File(filesDir, "terminal_history"))
    }

    /** Historical app-private base retained for migrated legacy installations. */
    val androidStorageDir: File
        get() = appContext.getExternalFilesDir(null) ?: File(filesDir, "android_storage")
    val sharedDistroStorageDir: File
        get() = File(filesDir, "shared")

    val nativeLibraryDir: File
        get() = File(appContext.applicationInfo.nativeLibraryDir.orEmpty())

    val prootCommandBuilder: ProotCommandBuilder by lazy {
        ProotCommandBuilder(
            filesDir,
            nativeLibraryDir,
            androidStorageDir,
            sharedDirectory = sharedDistroStorageDir,
            additionalBinds = { distroId ->
                distroFolderMountRepository.forDistro(distroId)
                    .map { it.hostDirectory to it.guestDirectory }
            },
            androidStorageDirectory = ::storageDirectoryForInstance,
        )
    }

    fun storageDirectoryForInstance(instanceId: String): File {
        val directory = if (distroStorageAccessRepository.isSharedStorageEnabled(instanceId) &&
            appContext.resources.getBoolean(R.bool.feature_all_files_access) &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Environment.isExternalStorageManager()
        ) {
            Environment.getExternalStorageDirectory()
        } else {
            distroStorageAccessRepository.privateStorageDirectory(instanceId, androidStorageDir)
        }
        check(directory.isDirectory || directory.mkdirs()) {
            "Could not prepare storage for this Linux installation."
        }
        return directory
    }

    val prootExecutor: ProotExecutor by lazy {
        ProotExecutor(prootCommandBuilder)
    }

    val distroRepository: DistroRepository by lazy {
        FileDistroRepository(
            baseDir = filesDir,
            glibcCompatLibrary = {
                appContext.assets.open("liblinkfix.aarch64.so").use { it.readBytes() }
            },
            apkCompatLibrary = {
                appContext.assets.open("libapkprootfix.aarch64.so").use { it.readBytes() }
            },
            prootExecutor = prootExecutor,
        )
    }

    val phoneStorageRepository: PhoneStorageRepository by lazy {
        PhoneStorageRepository(appContext)
    }

    val explorerFileOperations: ExplorerFileOperations by lazy {
        ExplorerFileOperations(appContext, distroRepository)
    }

    val distroFolderMountRepository: DistroFolderMountRepository by lazy {
        DistroFolderMountRepository(appContext, distroRepository)
    }

    val distroStorageAccessRepository: DistroStorageAccessRepository by lazy {
        DistroStorageAccessRepository(appContext)
    }
}
