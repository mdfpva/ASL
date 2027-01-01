package com.mdfpva.asl.domain.model

/**
 * State of a distro installation lifecycle.
 */
sealed interface InstallState {
    data object NotInstalled : InstallState

    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : InstallState {
        /** Progress from 0..1, or null if the server did not send Content-Length. */
        val progress: Float?
            get() = if (totalBytes > 0L) {
                (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
    }

    data object Verifying : InstallState

    data class Extracting(
        val progress: Float?,
    ) : InstallState

    data object RefreshingPackageIndexes : InstallState

    data object Ready : InstallState

    data class ReadyWithWarning(
        val message: String,
    ) : InstallState

    data class Error(
        val message: String,
        val existingFiles: Boolean = false,
    ) : InstallState
}

val InstallState.isInProgress: Boolean
    get() = this is InstallState.Downloading ||
        this is InstallState.Verifying ||
        this is InstallState.Extracting ||
        this is InstallState.RefreshingPackageIndexes

val InstallState.isReady: Boolean
    get() = this == InstallState.Ready || this is InstallState.ReadyWithWarning
