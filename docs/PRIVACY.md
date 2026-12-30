# ASL Privacy Policy

Effective date: December 30, 2026

ASL ("Android Linux Environment", package `com.mdfpva.asl`) is a local Linux
environment app developed by mdfpva. This policy explains what data the app
processes and how it is handled.

## Summary

- ASL does not create accounts and does not collect, sell, share, or transmit
  personal data to the developer.
- ASL has no analytics, advertising SDKs, crash reporting services, or tracking.
- Files, installed Linux distributions, terminal history, and app settings stay
  on your device unless you explicitly send, share, or expose them yourself.

## Data stored on your device

ASL stores the following locally on your device:

- downloaded root filesystem archives and extracted Linux distributions;
- terminal scrollback/screen snapshots saved per distribution;
- app preferences, including selected Android folders (SAF grants), persistent
  bind mounts, port-forwarding rules, and background-session settings;
- temporary files created while downloading, extracting, or running Linux
  programs.

This build disables Android app backup and requests exclusion from device
transfer. Older versions allowed backups. Device manufacturers may handle
transfers differently. Save important files yourself before switching devices.
Clearing app storage or uninstalling removes local private data. Files copied
to shared folders, earlier backups and copies sent elsewhere can remain.
Terminal output may include secrets. Use Clear in each terminal to remove
its saved buffer; shell history inside the distribution is separate.
Installed distributions may also contain files you create inside Linux, and
removing a distribution from the Distro Store deletes its root filesystem.

## Network access

ASL uses the network only for functionality you request:

- **Rootfs downloads:** when you choose to install a distribution, ASL
  downloads the root filesystem from the official distribution URL configured
  in the app:
  - Alpine Linux (`dl-cdn.alpinelinux.org`)
  - Ubuntu Base (`cdimage.ubuntu.com`)
  - Debian rootfs published by the Termux `proot-distro` project on GitHub
    (`github.com`)
- **Package indexes and DNS:** installation automatically runs `apt-get update`
  or `apk update`. Package mirrors receive requests for repository metadata.
  The default Linux DNS settings use Cloudflare (1.1.1.1) and Google
  (8.8.8.8), which can receive domain queries. Network services can see
  your IP address and requested resources. Repository protocols may vary.
- **Linux package managers and user commands:** after installation, programs
  you run inside a distribution (for example `apk`, `apt`, `curl`, `ssh`, git
  clones, or web servers) may connect to repositories, servers, or devices
  according to your configuration and commands.
- **TCP port forwarding:** rules you create listen locally or on your local
  network and forward traffic to a Linux port. Traffic is not sent to the
  developer.
- **GitHub / support links:** opening a link in your browser is handled by your
  browser and GitHub's own privacy policy.

Those third-party services process network requests according to their own
privacy policies. ASL does not add identifiers, telemetry, or analytics to
these requests. Installation archives are served over HTTPS and verified with
SHA-256 checksums before extraction.

## Permissions

- **Internet:** required to download root filesystems and to let Linux programs
  and port forwarding use the network.
- **Notifications and foreground service:** used only when you enable
  **Background: On** so a terminal session and its port forwards can keep
  running with an ongoing notification.
- **All files access (`MANAGE_EXTERNAL_STORAGE`)** — `standard` build only,
  optional and disabled by default. Used only if you explicitly grant it, to
  browse shared storage and create real-path bind mounts into a distribution.
  The Google Play build does not request this permission.
- **Install unknown apps (`REQUEST_INSTALL_PACKAGES`)** — `standard` build only,
  optional. Used only to hand an APK from the file explorer to Android's package
  installer, which still asks you to confirm each install. The Google Play
  build does not request this permission.

ASL does not access other apps' private data, contacts, location, camera,
microphone, or Android system partitions.

## Children's privacy

ASL is a general-purpose developer/utility tool and is not directed to
children. The developer does not knowingly collect any personal information
from anyone, including children.

## Changes

If this policy changes, the updated policy will be published in the ASL source
repository at `docs/PRIVACY.md` with a new effective date. Material changes
will be reflected in the app's store listing or release notes where required.

## Contact

For private questions, email miguelvazandre@outlook.com. Do not post passwords,
terminal logs or personal information on the public issue tracker:
https://github.com/mdfpva/ASL/issues
