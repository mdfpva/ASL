package com.mdfpva.wslandroid.core.terminal

/**
 * Ligação JNI ao shim PTY (app/src/main/cpp/pty_shim.c → libpty_shim.so).
 *
 * `fork`/`exec` são feitos em C: o `ProcessBuilder` do Java não consegue
 * alocar um pseudoterminal.
 */
object PtyNative {
    init {
        System.loadLibrary("pty_shim")
    }

    /** Devolve `[pid, masterFd]`, ou `[-1, -1]` se falhar. */
    external fun createSubprocess(
        argv: Array<String>,
        env: Array<String>,
        cwd: String,
        rows: Int,
        cols: Int,
    ): IntArray

    /** Leitura bloqueante do master fd; devolve bytes lidos (>0), 0/-1 no fim/erro. */
    external fun readBytes(fd: Int, buffer: ByteArray): Int

    /** Escrita no master fd; devolve bytes escritos ou -1. */
    external fun writeBytes(fd: Int, data: ByteArray, offset: Int, length: Int): Int

    external fun setWindowSize(fd: Int, rows: Int, cols: Int): Int

    external fun closeFd(fd: Int)

    /** Bloqueia até o processo terminar; devolve código de saída (128+sinal se sinalizado). */
    external fun waitForPid(pid: Int): Int

    external fun killPid(pid: Int, signal: Int): Int
}
