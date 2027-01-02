package com.mdfpva.asl.data.repository

import android.content.Context
import android.os.Build
import android.os.Environment
import com.mdfpva.asl.R
import java.io.File

/**
 * Per-installation choice for exposing Android's shared-storage root to PRoot.
 *
 * Android's MANAGE_EXTERNAL_STORAGE grant belongs to the ASL application, not
 * to an individual Linux rootfs. This repository scopes the actual PRoot bind
 * independently to each stable distro instance ID.
 */
class DistroStorageAccessRepository(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(
        PREFERENCES,
        Context.MODE_PRIVATE,
    )
    private val allFilesAccessSupported =
        appContext.resources.getBoolean(R.bool.feature_all_files_access)

    fun isSharedStorageSupported(): Boolean =
        allFilesAccessSupported && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun hasSystemSharedStoragePermission(): Boolean =
        allFilesAccessSupported &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Environment.isExternalStorageManager()

    @Synchronized
    fun isSharedStorageEnabled(instanceId: String): Boolean =
        preferences.getBoolean(key(instanceId), false)

    @Synchronized
    fun setSharedStorageEnabled(instanceId: String, enabled: Boolean) {
        preferences.edit().putBoolean(key(instanceId), enabled).apply()
    }

    @Synchronized
    fun removeForInstance(instanceId: String) {
        preferences.edit().remove(key(instanceId)).apply()
    }

    /**
     * Keeps the historical app-private storage root for migrated catalog IDs.
     * New named instances receive independent app-private fallback directories.
     */
    fun privateStorageDirectory(
        instanceId: String,
        legacyStorageDirectory: File,
    ): File {
        require(instanceId.matches(INSTANCE_ID_PATTERN)) { "Invalid Linux installation ID." }
        return if (instanceId in LEGACY_INSTANCE_IDS) {
            legacyStorageDirectory
        } else {
            File(legacyStorageDirectory, "$INSTANCE_STORAGE_DIRECTORY/$instanceId")
        }
    }

    private fun key(instanceId: String): String {
        require(instanceId.matches(INSTANCE_ID_PATTERN)) { "Invalid Linux installation ID." }
        return "$INSTANCE_KEY_PREFIX$instanceId"
    }

    private companion object {
        const val PREFERENCES = "distro_storage_access"
        const val INSTANCE_KEY_PREFIX = "shared_storage_enabled:"
        const val INSTANCE_STORAGE_DIRECTORY = "instances"
        val INSTANCE_ID_PATTERN = Regex("[A-Za-z0-9._-]{1,120}")
        val LEGACY_INSTANCE_IDS = setOf("alpine", "debian", "ubuntu")
    }
}
