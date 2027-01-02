package com.mdfpva.asl.domain.repository

import com.mdfpva.asl.domain.model.Distro
import com.mdfpva.asl.domain.model.DistroInstance
import com.mdfpva.asl.domain.model.InstallState
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * Storage access and lifecycle management for distro rootfs files.
 */
interface DistroRepository {

    /**
     * Lists persisted installations and pending named instances.
     * Legacy catalog-ID installations are discovered and registered without
     * moving or modifying their rootfs.
     */
    fun instances(): List<DistroInstance>

    /** Creates a persistent, not-yet-installed instance of a catalog distro. */
    fun createInstance(definitionId: String, name: String): Result<DistroInstance>

    /** Changes only the instance's display name; its ID and rootfs stay stable. */
    fun renameInstance(instanceId: String, name: String): Result<DistroInstance>

    /** Deletes instance metadata only after its rootfs has been removed. */
    fun deleteInstance(instanceId: String): Result<Unit>

    /** Resolves a persisted instance to its runtime distro configuration. */
    fun distroForInstance(instanceId: String): Distro?

    /** Runtime configurations for all complete installed instances. */
    fun installedDistros(): List<Distro>

    /** A complete installed rootfs remains usable across catalog version changes. */
    fun isInstalled(distro: Distro): Boolean

    /** Instance IDs with a completed installation marker. */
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

    /** Removes the rootfs and installation-complete marker, preserving instance metadata. */
    suspend fun uninstall(distro: Distro): Result<Unit>
}
