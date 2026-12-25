package com.mdfpva.wslandroid.core.rootfs

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Download HTTP(S) de um ficheiro para disco, emitindo progresso.
 * Suporta cancelamento por corrotina e timeouts de ligação/leitura.
 */
class RootfsDownloader {

    data class Progress(
        val bytesRead: Long,
        val totalBytes: Long,
    )

    fun download(url: String, destination: File): Flow<Progress> = flow {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "WslAndroid/0.1 (Android)")
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            connection.connect()
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("Server responded with HTTP $code while downloading the rootfs.")
            }
            val total = connection.contentLengthLong
            destination.parentFile?.mkdirs()
            connection.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var readTotal = 0L
                    var lastEmitted = 0L
                    emit(Progress(0L, total))
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        readTotal += read
                        if (readTotal - lastEmitted >= EMIT_EVERY_BYTES) {
                            emit(Progress(readTotal, total))
                            lastEmitted = readTotal
                        }
                    }
                    output.flush()
                    emit(Progress(readTotal, total))
                }
            }
        } finally {
            connection.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val BUFFER_SIZE = 16 * 1024
        const val EMIT_EVERY_BYTES = 64L * 1024L
    }
}
