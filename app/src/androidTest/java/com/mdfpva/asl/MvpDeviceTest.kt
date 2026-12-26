package com.mdfpva.asl

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mdfpva.asl.core.proot.ProotCommandBuilder
import com.mdfpva.asl.core.proot.ProotExecutor
import com.mdfpva.asl.core.terminal.TerminalEmulator
import com.mdfpva.asl.core.terminal.TerminalSession
import com.mdfpva.asl.data.repository.FileDistroRepository
import com.mdfpva.asl.domain.model.DistroCatalog
import com.mdfpva.asl.domain.model.InstallState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Instrumented MVP tests: run on a device and exercise the real repository
 * (download/extraction), PRoot (`ProcessBuilder`), and PTY.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class MvpDeviceTest {

    private val app: AslApplication = ApplicationProvider.getApplicationContext()
    private val container: AppContainer get() = app.container
    private val repo: FileDistroRepository get() = FileDistroRepository(container.filesDir)
    private val rootfs: File get() = repo.rootfsDir(DistroCatalog.alpine)

    @Test
    fun test1_installAlpine() = runBlocking {
        val states = repo.install(DistroCatalog.alpine).toList()
        val last = states.last()
        assertTrue("Unexpected final state: $last", last is InstallState.Ready)
        assertTrue("Rootfs is not marked as installed", repo.isInstalled(DistroCatalog.alpine))
        assertTrue("Missing /bin/busybox", File(rootfs, "bin/busybox").exists())
        assertTrue(
            "/bin/sh should be a symlink",
            java.nio.file.Files.isSymbolicLink(File(rootfs, "bin/sh").toPath()),
        )
        assertEquals(
            "3.25.1",
            File(rootfs, "etc/alpine-release").readText().trim(),
        )
        assertTrue("Missing /etc/resolv.conf", File(rootfs, "etc/resolv.conf").exists())
    }

    @Test
    fun test2_prootCommandNonInteractive() = runBlocking {
        val executor = ProotExecutor(ProotCommandBuilder(container.filesDir, container.nativeLibraryDir))
        val result = executor.run(rootfs, "cat /etc/alpine-release; id -u; uname -m")
        val cmd = result.getOrThrow()
        assertEquals("stderr: ${cmd.stderr}", 0, cmd.exitCode)
        assertTrue("stdout: ${cmd.stdout}", cmd.stdout.contains("3.25.1"))
        assertTrue("stdout: ${cmd.stdout}", cmd.stdout.contains("0"))
        assertTrue("stdout: ${cmd.stdout}", cmd.stdout.contains("aarch64"))
    }

    @Test
    fun test3_terminalPtyInteractive() = runBlocking {
        val builder = ProotCommandBuilder(container.filesDir, container.nativeLibraryDir)
        val session = TerminalSession(
            argv = builder.buildInteractiveCommand(rootfs).toTypedArray(),
            environment = builder.buildEnvironment().map { (k, v) -> "$k=$v" }.toTypedArray(),
            workingDir = container.filesDir.absolutePath,
        )
        val buffer = TerminalEmulator()
        val latch = CountDownLatch(1)
        val captured = StringBuilder()

        session.start().getOrThrow()
        val collector = launch(Dispatchers.IO) {
            session.events.collect { event ->
                when (event) {
                    is TerminalSession.Event.Output -> {
                        val snapshot = buffer.feed(event.text).plainText()
                        synchronized(captured) {
                            captured.setLength(0)
                            captured.append(snapshot)
                        }
                        if (snapshot.contains("PTY_OK")) latch.countDown()
                    }
                    is TerminalSession.Event.Exited,
                    is TerminalSession.Event.Error -> latch.countDown()
                }
            }
        }

        delay(1_500)
        session.write("echo PTY_OK; cat /etc/alpine-release\r")
        val reached = latch.await(20, TimeUnit.SECONDS)
        val text = synchronized(captured) { captured.toString() }
        session.close()
        collector.cancel()

        assertTrue("Timeout/reached=$reached; output:\n$text", reached)
        assertTrue("Missing PTY_OK; output:\n$text", text.contains("PTY_OK"))
        assertTrue("Missing version; output:\n$text", text.contains("3.25.1"))
    }
}
