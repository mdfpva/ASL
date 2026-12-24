package com.mdfpva.wslandroid.core.rootfs

/**
 * Utilitários puros (sem Android) para validar caminhos vindos de arquivos tar.
 */
object RootfsPaths {

    /**
     * Converte o nome de uma entrada tar num caminho relativo seguro dentro do
     * rootfs, ou devolve null se a entrada for inválida/perigosa.
     *
     * Rejeita caminhos absolutos, segmentos "..", nomes vazios e caracteres NUL.
     * Aceita e remove prefixos "./" e barras duplicadas.
     */
    fun sanitizeEntryName(rawName: String): String? {
        if (rawName.isEmpty() || rawName.contains('\u0000')) return null
        if (rawName.startsWith("/")) return null
        val parts = rawName.split('/')
            .filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty()) return null
        if (parts.any { it == ".." }) return null
        return parts.joinToString("/")
    }
}
