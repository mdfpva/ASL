package com.mdfpva.asl.domain.model

/**
 * An installable Linux distribution (rootfs).
 *
 * @property id stable identifier (used in paths and routes)
 * @property definitionId stable catalog identifier for the distro family
 * @property displayName name shown in the UI
 * @property version rootfs version (also used in the installation marker)
 * @property tagline short description shown in the distro picker
 * @property downloadUrl HTTPS URL of the rootfs tarball
 * @property sha256 official SHA256 checksum of the tarball (lowercase hex)
 * @property approxDownloadBytes approximate download size (for the UI)
 * @property archiveFileName name of the file stored in `downloads/`
 */
data class Distro(
    val id: String,
    val displayName: String,
    val version: String,
    val tagline: String,
    val downloadUrl: String,
    val sha256: String,
    val approxDownloadBytes: Long,
    val archiveFileName: String,
    val definitionId: String = id,
) {
    /** Human-readable approximate download size (e.g. "~35 MB", decimal MB). */
    val approxDownloadLabel: String
        get() = if (approxDownloadBytes >= 1_000_000L) {
            val mb = (approxDownloadBytes + 500_000L) / 1_000_000L
            "~$mb MB"
        } else {
            val kb = (approxDownloadBytes + 500L) / 1_000L
            "~$kb KB"
        }
}

/**
 * Catalog of distributions available in the Distro Store.
 * All entries target arm64-v8a (the app currently supports arm64 only).
 */
object DistroCatalog {

    val alpine = Distro(
        id = "alpine",
        displayName = "Alpine Linux",
        version = "3.25.1",
        tagline = "Minimal and lightweight (BusyBox + apk)",
        downloadUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/aarch64/alpine-minirootfs-3.25.1-aarch64.tar.gz",
        sha256 = "ec3045bc27d4fdb0a6f4405f7f8a71058477832225c03f853f062e949d442964",
        approxDownloadBytes = 4_048_131L,
        archiveFileName = "alpine-3.25.1.tar.gz",
    )

    val ubuntu = Distro(
        id = "ubuntu",
        displayName = "Ubuntu Base",
        version = "26.04.1",
        tagline = "Minimal Ubuntu LTS (apt + bash)",
        downloadUrl = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.04.1/release/ubuntu-base-26.04.1-base-arm64.tar.gz",
        sha256 = "5a1906794ced63a71a8119c3f211ef5f0bbe0a243001b4bbd41fdf80c5b219fd",
        approxDownloadBytes = 35_092_106L,
        archiveFileName = "ubuntu-26.04.1.tar.gz",
    )

    val debian = Distro(
        id = "debian",
        displayName = "Debian",
        version = "13 (trixie)",
        tagline = "Stable Debian (apt + bash), proot-distro rootfs",
        downloadUrl = "https://github.com/termux/proot-distro/releases/download/v4.26.0/debian-trixie-aarch64-pd-v4.26.0.tar.xz",
        sha256 = "cda75346f2c9e09e8a802665745b5a7e2bd6d8584dbf1c86c8c57ef54c4e2d3c",
        approxDownloadBytes = 35_407_044L,
        archiveFileName = "debian-13-trixie.tar.xz",
    )

    /** All distributions, in the order shown in the Distro Store. */
    val all: List<Distro> = listOf(alpine, ubuntu, debian)

    fun byId(id: String): Distro? = all.firstOrNull { it.id == id }
}
