package com.mdfpva.asl.core.proot

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * `ProcessBuilder` wrapper for non-interactive PRoot commands (checks, scripts,
 * and future tasks). The interactive terminal uses a PTY (see `core/terminal`)
 * because `ProcessBuilder` does not create pseudoterminals.
 */
class ProotExecutor(
    private val commandBuilder: ProotCommandBuilder,
) {
    data class CommandResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
    )

    suspend fun run(
        rootfsDir: File,
        shellCommand: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result<CommandResult> = withContext(Dispatchers.IO) {
        val args = commandBuilder.buildCommand(rootfsDir, shellCommand)

        val process: Process
        try {
            process = ProcessBuilder(args)
                .directory(commandBuilder.hostWorkingDir())
                .apply {
                    environment().clear()
                    environment().putAll(commandBuilder.buildEnvironment())
                }
                .start()
        } catch (e: IOException) {
            Log.e(TAG, "Failed to start PRoot", e)
            return@withContext Result.failure(e)
        }

        try {
            Result.success(collectCommand(process, timeoutMs))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private companion object {
        const val TAG = "ProotExecutor"
        const val DEFAULT_TIMEOUT_MS = 30_000L
    }
}

/** Drain both pipes even after reaching the diagnostic limit, so the child can exit. */
internal fun InputStream.commandOutput(): String = bufferedReader().use { reader ->
    val buffer = CharArray(8192)
    val output = StringBuilder()
    while (true) {
        val count = reader.read(buffer)
        if (count < 0) break
        output.append(buffer, 0, minOf(count, 64 * 1024 - output.length))
    }
    output.toString()
}

internal suspend fun collectCommand(process: Process, timeoutMs: Long): ProotExecutor.CommandResult =
    coroutineScope {
        try {
            process.outputStream.close()
            val stdout = async(Dispatchers.IO) { process.inputStream.commandOutput() }
            val stderr = async(Dispatchers.IO) { process.errorStream.commandOutput() }
            val code = withTimeoutOrNull(timeoutMs) {
                runInterruptible(Dispatchers.IO) { process.waitFor() }
            } ?: throw IOException("Command timed out after ${timeoutMs}ms.")
            ProotExecutor.CommandResult(code, stdout.await(), stderr.await())
        } finally {
            // Stop the child before coroutineScope waits for blocked pipe readers.
            if (process.isAlive) process.destroyForcibly()
        }
    }
