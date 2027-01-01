package com.mdfpva.asl.core.proot

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class ProotExecutorTest {
    @Test
    fun `diagnostic output is bounded but fully drained`() {
        val stream = ByteArray(150_000) { 65 }.inputStream()
        assertEquals(65536, stream.commandOutput().length)
        assertEquals(0, stream.available())
    }

    @Test(timeout = 5000)
    fun `timeout interrupts blocking wait and stops process`() = runBlocking {
        val process = ProcessBuilder("sleep", "10").start()
        try {
            val failure = runCatching { collectCommand(process, 100) }.exceptionOrNull()
            assertTrue(failure is IOException && failure.message.orEmpty().contains("timed out"))
            assertTrue(process.waitFor(2, TimeUnit.SECONDS))
            assertFalse(process.isAlive)
        } finally {
            process.destroyForcibly()
        }
    }
}
