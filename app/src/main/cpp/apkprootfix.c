/*
 * LD_PRELOAD compatibility shim for Alpine apk-tools 3.x under PRoot.
 *
 * apk-tools 3.0 writes cache and database files with O_TMPFILE followed by
 * linkat("/proc/self/fd/<fd>", ...). PRoot cannot translate that anonymous
 * inode path, so the operation fails with EACCES when /proc is bind-mounted.
 *
 * The real apk probes access("/proc/self/fd") before choosing O_TMPFILE.
 * Reporting that path as unavailable makes apk use its own regular-file +
 * rename fallback, which PRoot supports. memfd_create is also disabled so
 * script execution uses apk's /lib/apk/exec fallback instead of failing under
 * PRoot.
 *
 * Build with scripts/build-apkprootfix.sh. This library is self-contained
 * (no libc NEEDED entry) and targets musl on aarch64.
 */

extern long syscall(long number, ...);
extern int *__errno_location(void);

#define ENOENT 2
#define ENOSYS 38
#define AT_FDCWD (-100)
#define SYS_FACCESSAT 48

static int is_proc_fd_path(const char *path) {
    static const char target[] = "/proc/self/fd";
    int i = 0;
    if (path == 0) return 0;
    while (target[i] != '\0') {
        if (path[i] != target[i]) return 0;
        i++;
    }
    return path[i] == '\0';
}

int access(const char *path, int mode) {
    if (is_proc_fd_path(path)) {
        *__errno_location() = ENOENT;
        return -1;
    }
    long rc = syscall(SYS_FACCESSAT, AT_FDCWD, path, mode, 0);
    return (int) rc;
}

int memfd_create(const char *name, unsigned int flags) {
    (void) name;
    (void) flags;
    *__errno_location() = ENOSYS;
    return -1;
}
