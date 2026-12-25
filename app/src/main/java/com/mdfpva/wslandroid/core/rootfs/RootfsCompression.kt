package com.mdfpva.wslandroid.core.rootfs

import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Abre o tarball de um rootfs e devolve o stream já descomprimido.
 * O formato é detectado pelos "magic bytes" (independente da extensão):
 *   - gzip: `1f 8b`
 *   - xz:   `fd 37 7a 58 5a 00`
 */
object RootfsCompression {

    private const val BUFFER_SIZE = 64 * 1024
    private const val MAGIC_LENGTH = 6

    fun open(archive: File): InputStream = open(FileInputStream(archive))

    /**
     * Envolve [input] num stream descomprimido. O stream devolvido é o dono do
     * [input] (fechá-lo fecha também o stream original).
     */
    fun open(input: InputStream): InputStream {
        val buffered = BufferedInputStream(input, BUFFER_SIZE)
        buffered.mark(MAGIC_LENGTH)
        val header = ByteArray(MAGIC_LENGTH)
        val read = try {
            buffered.read(header)
        } catch (e: IOException) {
            buffered.close()
            throw e
        }
        buffered.reset()

        if (read >= 2 &&
            header[0] == 0x1f.toByte() &&
            header[1] == 0x8b.toByte()
        ) {
            return GZIPInputStream(buffered, BUFFER_SIZE)
        }
        if (read >= MAGIC_LENGTH &&
            header[0] == 0xfd.toByte() &&
            header[1] == 0x37.toByte() &&
            header[2] == 0x7a.toByte() &&
            header[3] == 0x58.toByte() &&
            header[4] == 0x5a.toByte() &&
            header[5] == 0x00.toByte()
        ) {
            return XZCompressorInputStream(buffered)
        }
        buffered.close()
        throw IOException("Unsupported archive format (expected .tar.gz or .tar.xz).")
    }
}
