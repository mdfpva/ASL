package com.mdfpva.wslandroid.core.terminal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Sessão de terminal interativa: processo (PRoot) + PTY + loop de leitura.
 *
 * Emite [Event.Output] com texto já descodificado de UTF-8; o consumidor é
 * responsável por passar o texto pelo [TerminalTextBuffer] (para lidar com
 * CR/backspace/ANSI e limitar o scrollback).
 */
class TerminalSession(
    private val argv: Array<String>,
    private val environment: Array<String>,
    private val workingDir: String,
    private val initialRows: Int = 24,
    private val initialCols: Int = 80,
) {
    sealed interface Event {
        data class Output(val text: String) : Event
        data class Exited(val exitCode: Int) : Event
        data class Error(val message: String) : Event
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val eventsChannel = Channel<Event>(Channel.UNLIMITED)
    val events: Flow<Event> = eventsChannel.receiveAsFlow()

    private val writeLock = Any()

    @Volatile
    private var masterFd: Int = -1

    @Volatile
    private var pid: Int = -1

    fun start(): Result<Unit> {
        val ids = try {
            PtyNative.createSubprocess(argv, environment, workingDir, initialRows, initialCols)
        } catch (e: Throwable) {
            eventsChannel.trySend(Event.Error("Não foi possível carregar o shim PTY: ${e.message}"))
            return Result.failure(IOException("Falha ao carregar o shim PTY", e))
        }
        if (ids.size < 2 || ids[0] <= 0 || ids[1] < 0) {
            val message = "Não foi possível criar o pseudoterminal (PRoot não arrancou)."
            eventsChannel.trySend(Event.Error(message))
            return Result.failure(IOException(message))
        }
        pid = ids[0]
        masterFd = ids[1]

        scope.launch {
            val reader = launch { readLoop() }
            reader.join()
            val exitCode = if (pid > 0) PtyNative.waitForPid(pid) else -1
            eventsChannel.trySend(Event.Exited(exitCode))
            eventsChannel.close()
            scope.cancel()
        }
        return Result.success(Unit)
    }

    private suspend fun readLoop() {
        val buffer = ByteArray(8192)
        val decoder = Utf8StreamDecoder()
        while (scope.isActive) {
            val fd = masterFd
            if (fd < 0) break
            val read = try {
                PtyNative.readBytes(fd, buffer)
            } catch (_: Throwable) {
                -1
            }
            if (read <= 0) break
            val text = decoder.decode(buffer, 0, read)
            if (text.isNotEmpty()) {
                eventsChannel.trySend(Event.Output(text))
            }
        }
    }

    /** Envia texto para o processo (como se fosse escrito no teclado). */
    fun write(data: String) {
        if (data.isEmpty()) return
        val bytes = data.toByteArray(Charsets.UTF_8)
        synchronized(writeLock) {
            val fd = masterFd
            if (fd < 0) return
            var offset = 0
            while (offset < bytes.size) {
                val written = PtyNative.writeBytes(fd, bytes, offset, bytes.size - offset)
                if (written <= 0) break
                offset += written
            }
        }
    }

    fun resize(rows: Int, cols: Int) {
        val fd = masterFd
        if (fd >= 0 && rows > 0 && cols > 0) {
            PtyNative.setWindowSize(fd, rows, cols)
        }
    }

    /** Termina a sessão (fecha o PTY e envia SIGTERM ao PRoot). */
    fun close() {
        val fdToClose: Int
        synchronized(writeLock) {
            fdToClose = masterFd
            masterFd = -1
        }
        if (fdToClose >= 0) {
            PtyNative.closeFd(fdToClose)
        }
        val currentPid = pid
        if (currentPid > 0) {
            PtyNative.killPid(currentPid, SIGNAL_SIGTERM)
        }
    }

    private companion object {
        const val SIGNAL_SIGTERM = 15
    }
}
