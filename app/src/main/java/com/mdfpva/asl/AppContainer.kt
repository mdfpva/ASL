package com.mdfpva.asl

import android.app.Application
import android.content.Context
import com.mdfpva.asl.core.proot.ProotCommandBuilder
import com.mdfpva.asl.core.proot.ProotExecutor
import com.mdfpva.asl.data.repository.FileDistroRepository
import com.mdfpva.asl.domain.repository.DistroRepository
import java.io.File

class AslApplication : Application() {
    lateinit var container: AppContainer
        private set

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

    /**
     * Directory shared with distros at `/mnt/android_storage`: the app's
     * private external-files directory, visible through file managers/USB at
     * `Android/data/com.mdfpva.asl/files` (no special permissions required).
     */
    val androidStorageDir: File
        get() = appContext.getExternalFilesDir(null) ?: File(filesDir, "android_storage")

    val nativeLibraryDir: File
        get() = File(appContext.applicationInfo.nativeLibraryDir.orEmpty())

    val prootCommandBuilder: ProotCommandBuilder by lazy {
        ProotCommandBuilder(filesDir, nativeLibraryDir, androidStorageDir)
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
        )
    }
}
