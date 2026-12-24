package com.mdfpva.wslandroid.domain.model

/**
 * Uma distribuição Linux instalável (rootfs).
 */
data class Distro(
    val id: String,
    val displayName: String,
    val version: String,
    val downloadUrl: String,
    val sha256: String,
) {
    val archiveFileName: String get() = "$id-$version.tar.gz"
}

/**
 * Catálogo das distros conhecidas pela app.
 * No MVP só existe Alpine (menor rootfs); Debian/Ubuntu chegam na Semana 3-4.
 */
object DistroCatalog {
    val alpine = Distro(
        id = "alpine",
        displayName = "Alpine Linux",
        version = "3.25.1",
        downloadUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/aarch64/alpine-minirootfs-3.25.1-aarch64.tar.gz",
        sha256 = "ec3045bc27d4fdb0a6f4405f7f8a71058477832225c03f853f062e949d442964",
    )
}
