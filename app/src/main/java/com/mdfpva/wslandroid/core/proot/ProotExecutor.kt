package com.mdfpva.wslandroid.core.proot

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
 * Wrapper de `ProcessBuilder` para comandos PRoot não interativos
 * (verificação, scripts, tarefas futuras). O terminal interativo usa PTY
 * (ver `core/terminal`), porque o `ProcessBuilder` não cria pseudoterminais.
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
            Log.e(TAG, "Falha ao arrancar o PRoot", e)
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
                    Log.e(TAG, "PRoot excedeu o timeout de ${timeoutMs}ms: $shellCommand")
                    Result.failure(IOException("O comando excedeu o tempo limite (${timeoutMs}ms)."))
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
