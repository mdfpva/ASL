package com.mdfpva.asl.core.proot

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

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
        Log.d(TAG, "PRoot cmd: ${args.joinToString(" ")}")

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
            coroutineScope {
                val stdout = async {
                    process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                val stderr = async {
                    process.errorStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                val exitCode = withTimeoutOrNull(timeoutMs) { process.waitFor() }
                if (exitCode == null) {
                    process.destroyForcibly()
                    Log.e(TAG, "PRoot timed out after ${timeoutMs}ms: $shellCommand")
                    Result.failure(IOException("Command timed out after ${timeoutMs}ms."))
                } else {
                    Result.success(CommandResult(exitCode, stdout.await(), stderr.await()))
                }
            }
        } catch (e: CancellationException) {
            process.destroyForcibly()
            process.waitFor(1, TimeUnit.SECONDS)
            throw e
        } catch (e: Exception) {
            process.destroyForcibly()
            Result.failure(e)
        }
    }

    private companion object {
        const val TAG = "ProotExecutor"
        const val DEFAULT_TIMEOUT_MS = 30_000L
    }
}
