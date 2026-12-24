package com.mdfpva.wslandroid.domain.repository

import com.mdfpva.wslandroid.domain.model.Distro
import com.mdfpva.wslandroid.domain.model.InstallState
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * Acesso ao armazenamento e ciclo de vida dos rootfs das distros.
 */
interface DistroRepository {

    /** True se o rootfs da distro está extraído, íntegro e na versão esperada. */
    fun isInstalled(distro: Distro): Boolean

    /** Diretório do rootfs da distro (mesmo que ainda não exista). */
    fun rootfsDir(distro: Distro): File

    /**
     * Instala a distro (download → verificação SHA256 → extração → preparação).
     * Emite o progresso como [InstallState]; termina em [InstallState.Ready]
     * ou [InstallState.Error]. Se já estiver instalada, emite [InstallState.Ready]
     * imediatamente.
     */
    fun install(distro: Distro): Flow<InstallState>

    /** Remove o rootfs e os metadados da distro. */
    suspend fun uninstall(distro: Distro): Result<Unit>
}
