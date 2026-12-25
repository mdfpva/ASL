package com.mdfpva.wslandroid

import android.app.Application
import android.content.Context
import com.mdfpva.wslandroid.core.proot.ProotCommandBuilder
import com.mdfpva.wslandroid.core.proot.ProotExecutor
import com.mdfpva.wslandroid.data.repository.FileDistroRepository
import com.mdfpva.wslandroid.domain.repository.DistroRepository
import java.io.File

class WslApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/**
 * Injeção de dependências manual (MVP): uma única instância por processo.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val filesDir: File get() = appContext.filesDir

    val nativeLibraryDir: File
        get() = File(appContext.applicationInfo.nativeLibraryDir.orEmpty())

    val prootCommandBuilder: ProotCommandBuilder by lazy {
        ProotCommandBuilder(filesDir, nativeLibraryDir)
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
