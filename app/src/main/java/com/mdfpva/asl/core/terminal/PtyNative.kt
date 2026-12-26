package com.mdfpva.asl.core.terminal

/**
 * JNI bindings for the PTY shim (app/src/main/cpp/pty_shim.c → libpty_shim.so).
 *
 * `fork`/`exec` run in C: Java's `ProcessBuilder` cannot allocate a PTY.
 */
object PtyNative {
    init {
        System.loadLibrary("pty_shim")
    }

    /** Returns `[pid, masterFd]`, or `[-1, -1]` on failure. */
    external fun createSubprocess(
        argv: Array<String>,
        env: Array<String>,
        cwd: String,
        rows: Int,
        cols: Int,
    ): IntArray

    /** Blocking read from the master fd; returns bytes read (>0), 0/-1 at EOF/on error. */
    external fun readBytes(fd: Int, buffer: ByteArray): Int

    /** Writes to the master fd; returns bytes written or -1. */
    external fun writeBytes(fd: Int, data: ByteArray, offset: Int, length: Int): Int

    external fun setWindowSize(fd: Int, rows: Int, cols: Int): Int

    external fun closeFd(fd: Int)

    /** Blocks until the process exits; returns its exit code (128+signal if signaled). */
    external fun waitForPid(pid: Int): Int

    external fun killPid(pid: Int, signal: Int): Int
}
