package com.mdfpva.wslandroid.domain.model

/**
 * Estado do ciclo de instalação de uma distro.
 */
sealed interface InstallState {
    data object NotInstalled : InstallState

    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
    ) : InstallState {
        /** Progresso entre 0..1, ou null se o servidor não enviou Content-Length. */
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

    data object Ready : InstallState

    data class Error(
        val message: String,
    ) : InstallState
}

val InstallState.isInProgress: Boolean
    get() = this is InstallState.Downloading ||
        this is InstallState.Verifying ||
        this is InstallState.Extracting
