package com.mdfpva.asl.core.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive

enum class PortForwardExposure {
    LOCAL_ONLY,
    LOCAL_NETWORK,
}

data class PortForwardRule(
    val id: String,
    val guestPort: Int,
    val hostPort: Int,
    val exposure: PortForwardExposure,
)

/**
 * Forwards TCP connections from an Android-side listener to a service in the
 * PRoot process' shared network namespace.
 */
class TcpPortForwarder {
    private data class ActiveForward(
        val rule: PortForwardRule,
        val server: ServerSocket,
        var acceptJob: Job? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = linkedMapOf<String, ActiveForward>()
    private val _rules = MutableStateFlow<List<PortForwardRule>>(emptyList())
    val rules: StateFlow<List<PortForwardRule>> = _rules.asStateFlow()

    suspend fun start(
        guestPort: Int,
        hostPort: Int,
        exposure: PortForwardExposure,
    ): Result<PortForwardRule> = withContext(Dispatchers.IO) {
        when {
            guestPort !in VALID_PORT_RANGE -> {
                return@withContext Result.failure(IllegalArgumentException("Linux port must be between 1 and 65535."))
            }
            hostPort !in VALID_PORT_RANGE -> {
                return@withContext Result.failure(IllegalArgumentException("Android port must be between 1 and 65535."))
            }
            guestPort == hostPort -> {
                return@withContext Result.failure(
                    IllegalArgumentException("Android and Linux ports must be different."),
                )
            }
        }

        synchronized(active) {
            if (active.values.any { it.rule.hostPort == hostPort }) {
                return@withContext Result.failure(
                    IllegalArgumentException("Android port $hostPort is already being forwarded."),
                )
            }
        }

        val server = try {
            ServerSocket().apply {
                reuseAddress = true
                val bindAddress = when (exposure) {
                    PortForwardExposure.LOCAL_ONLY -> InetAddress.getByName(LOOPBACK_ADDRESS)
                    PortForwardExposure.LOCAL_NETWORK -> InetAddress.getByName(ALL_INTERFACES_ADDRESS)
                }
                bind(InetSocketAddress(bindAddress, hostPort))
            }
        } catch (e: IOException) {
            return@withContext Result.failure(e)
        }

        val rule = PortForwardRule(
            id = UUID.randomUUID().toString(),
            guestPort = guestPort,
            hostPort = hostPort,
            exposure = exposure,
        )
        val forward = ActiveForward(rule = rule, server = server)
        synchronized(active) {
            active[rule.id] = forward
            publishRules()
        }

        forward.acceptJob = scope.launch {
            try {
                while (isActive) {
                    val client = try {
                        server.accept()
                    } catch (e: IOException) {
                        if (isActive) remove(rule.id)
                        break
                    }
                    launch { relay(client, guestPort) }
                }
            } finally {
                server.closeQuietly()
            }
        }

        Result.success(rule)
    }

    suspend fun stop(id: String) {
        val forward = synchronized(active) {
            active.remove(id).also { publishRules() }
        } ?: return
        forward.server.closeQuietly()
        forward.acceptJob?.cancelAndJoin()
    }

    fun close() {
        val forwards = synchronized(active) {
            active.values.toList().also {
                active.clear()
                publishRules()
            }
        }
        forwards.forEach { it.server.closeQuietly() }
        scope.cancel()
    }

    private fun remove(id: String) {
        synchronized(active) {
            active.remove(id)?.server?.closeQuietly()
            publishRules()
        }
    }

    private fun publishRules() {
        _rules.value = active.values.map { it.rule }
    }

    private suspend fun relay(client: Socket, guestPort: Int) = withContext(Dispatchers.IO) {
        val guest = Socket()
        try {
            guest.connect(
                InetSocketAddress(InetAddress.getByName(LOOPBACK_ADDRESS), guestPort),
                CONNECT_TIMEOUT_MS,
            )
            coroutineScope {
                val toGuest = async {
                    client.getInputStream().copyTo(guest.getOutputStream())
                    guest.shutdownOutputQuietly()
                }
                val toClient = async {
                    guest.getInputStream().copyTo(client.getOutputStream())
                    client.shutdownOutputQuietly()
                }
                try {
                    toGuest.await()
                    toClient.await()
                } finally {
                    client.closeQuietly()
                    guest.closeQuietly()
                    toGuest.cancel()
                    toClient.cancel()
                }
            }
        } catch (e: CancellationException) {
            client.closeQuietly()
            guest.closeQuietly()
            throw e
        } catch (_: IOException) {
            client.closeQuietly()
            guest.closeQuietly()
        }
    }

    private fun Socket.closeQuietly() {
        try {
            close()
        } catch (_: IOException) {
            // Best-effort cleanup.
        }
    }

    private fun Socket.shutdownOutputQuietly() {
        try {
            shutdownOutput()
        } catch (_: IOException) {
            // The peer may have closed while the opposite direction is draining.
        }
    }

    private fun ServerSocket.closeQuietly() {
        try {
            close()
        } catch (_: IOException) {
            // Best-effort cleanup.
        }
    }

    companion object {
        private val VALID_PORT_RANGE = 1..65535
        private const val LOOPBACK_ADDRESS = "127.0.0.1"
        private const val ALL_INTERFACES_ADDRESS = "0.0.0.0"
        private const val CONNECT_TIMEOUT_MS = 3_000
    }
}
