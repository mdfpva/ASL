package com.mdfpva.asl.core.network

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class TcpPortForwarderTest {

    @Test
    fun `rejects invalid and identical ports`() = runBlocking {
        val forwarder = TcpPortForwarder()
        try {
            assertTrue(
                forwarder.start(0, 8081, PortForwardExposure.LOCAL_ONLY).isFailure,
            )
            assertTrue(
                forwarder.start(8080, 65536, PortForwardExposure.LOCAL_ONLY).isFailure,
            )
            assertTrue(
                forwarder.start(8080, 8080, PortForwardExposure.LOCAL_ONLY).isFailure,
            )
        } finally {
            forwarder.close()
        }
    }

    @Test
    fun `forwards a local tcp connection to the linux service port`() = runBlocking {
        val loopback = InetAddress.getByName("127.0.0.1")
        val linuxService = ServerSocket(0, 1, loopback)
        val responseThread = thread {
            linuxService.accept().use { socket ->
                val request = socket.getInputStream().bufferedReader().readLine()
                socket.getOutputStream().bufferedWriter().apply {
                    write("response:$request\n")
                    flush()
                }
            }
        }
        val androidPort = ServerSocket(0).use { it.localPort }
        val forwarder = TcpPortForwarder()
        try {
            val rule = forwarder.start(
                guestPort = linuxService.localPort,
                hostPort = androidPort,
                exposure = PortForwardExposure.LOCAL_ONLY,
            ).getOrThrow()

            Socket(loopback, rule.hostPort).use { client ->
                client.soTimeout = SOCKET_TIMEOUT_MS
                client.getOutputStream().write("hello\n".toByteArray())
                val response = client.getInputStream().bufferedReader().readLine()
                assertEquals("response:hello", response)
            }
            responseThread.join(SOCKET_TIMEOUT_MS.toLong())
            assertFalse(responseThread.isAlive)
            assertEquals(listOf(rule), forwarder.rules.value)
            forwarder.stop(rule.id)
            assertTrue(forwarder.rules.value.isEmpty())
        } finally {
            forwarder.close()
            linuxService.close()
            responseThread.join(SOCKET_TIMEOUT_MS.toLong())
        }
    }

    @Test
    fun `preserves the response after the client half-closes its output`() = runBlocking {
        val loopback = InetAddress.getByName("127.0.0.1")
        val linuxService = ServerSocket(0, 1, loopback)
        val responseThread = thread {
            linuxService.accept().use { socket ->
                val request = socket.getInputStream().bufferedReader().readText()
                socket.getOutputStream().bufferedWriter().apply {
                    write("response:$request")
                    flush()
                }
            }
        }
        val androidPort = ServerSocket(0).use { it.localPort }
        val forwarder = TcpPortForwarder()
        try {
            val rule = forwarder.start(
                guestPort = linuxService.localPort,
                hostPort = androidPort,
                exposure = PortForwardExposure.LOCAL_ONLY,
            ).getOrThrow()

            val response = Socket(loopback, rule.hostPort).use { client ->
                client.soTimeout = SOCKET_TIMEOUT_MS
                client.getOutputStream().write("request".toByteArray())
                client.shutdownOutput()
                client.getInputStream().bufferedReader().readText()
            }

            assertEquals("response:request", response)
            responseThread.join(SOCKET_TIMEOUT_MS.toLong())
            assertFalse(responseThread.isAlive)
        } finally {
            forwarder.close()
            linuxService.close()
            responseThread.join(SOCKET_TIMEOUT_MS.toLong())
        }
    }

    @Test
    fun `can expose a forward to the local network and rejects duplicate listeners`() = runBlocking {
        val firstPort = availablePort()
        var secondPort = availablePort()
        while (secondPort == firstPort) secondPort = availablePort()
        val forwarder = TcpPortForwarder()
        try {
            val rule = forwarder.start(
                guestPort = firstPort,
                hostPort = secondPort,
                exposure = PortForwardExposure.LOCAL_NETWORK,
            ).getOrThrow()

            assertEquals(PortForwardExposure.LOCAL_NETWORK, rule.exposure)
            assertTrue(
                forwarder.start(
                    guestPort = firstPort,
                    hostPort = secondPort,
                    exposure = PortForwardExposure.LOCAL_ONLY,
                ).isFailure,
            )
            forwarder.stop(rule.id)
            assertTrue(forwarder.rules.value.isEmpty())
        } finally {
            forwarder.close()
        }
    }

    private fun availablePort(): Int = ServerSocket(0).use { it.localPort }

    companion object {
        private const val SOCKET_TIMEOUT_MS = 3_000
    }
}
