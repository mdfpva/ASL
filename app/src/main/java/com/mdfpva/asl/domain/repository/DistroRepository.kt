package com.mdfpva.asl.domain.repository

import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.InstallState
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * Storage access and lifecycle management for distro rootfs files.
 */
interface DistroRepository {

    /** True if the distro rootfs is extracted, valid, and at the expected version. */
    fun isInstalled(distro: Distro): Boolean

    /** IDs of distros with an installation marker. */
    fun installedIds(): Set<String>

    /** Directory of the distro rootfs (whether or not it exists yet). */
    fun rootfsDir(distro: Distro): File

    /**
     * Installs a distro (download → SHA256 verification → extraction → setup).
     * Emits progress through [InstallState] and ends with [InstallState.Ready]
     * or [InstallState.Error]. If already installed, emits [InstallState.Ready]
     * immediately.
     */
    fun install(distro: Distro): Flow<InstallState>

    /**
     * Ensures an installed rootfs has the current setup applied (DNS,
     * permissions, glibc compatibility). Idempotent and safe to call before
     * opening the terminal, including for older installations.
     */
    suspend fun ensurePrepared(distro: Distro): Result<Unit>

    /** Removes the distro rootfs and metadata. */
    suspend fun uninstall(distro: Distro): Result<Unit>
}
