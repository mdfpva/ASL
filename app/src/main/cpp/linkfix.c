/*
 * LD_PRELOAD compatibility library for glibc distributions under PRoot.
 *
 * Android may deny hard-link creation in app data (SELinux: link() -> EACCES).
 * dpkg uses links for backups, while tools such as git and ln also use them.
 * When the kernel denies a regular-file hard link, this library copies the
 * file contents and preserves its mode.
 *
 * shadow-utils additionally verifies that a newly-created lock has link count
 * two. For a copied *.lock fallback, remember the source and report the
 * expected link count while that lock exists. This preserves shadow-utils'
 * lock protocol without pretending that arbitrary copied files are hard links.
 *
 * This library is loaded by glibc guest processes, so it deliberately avoids
 * Bionic headers and has no DT_NEEDED entry. It targets the aarch64 Linux
 * syscall ABI and resolves glibc symbols (syscall, open, read, ...) at load
 * time from the guest process. Build with scripts/build-native-libs.sh (or
 * scripts/build-linkfix.sh) using the Android NDK or Termux clang.
 */

#if !defined(__aarch64__)
#error "linkfix.c targets aarch64 Linux"
#endif

typedef unsigned long size_t;
typedef long ssize_t;
typedef unsigned int mode_t;

extern long syscall(long number, ...);
extern int *__errno_location(void);
extern size_t strlen(const char *s);
extern int strcmp(const char *a, const char *b);
extern void *memcpy(void *dst, const void *src, size_t count);
extern int open(const char *path, int flags, ...);
extern ssize_t read(int fd, void *buffer, size_t count);
extern ssize_t write(int fd, const void *buffer, size_t count);
extern int close(int fd);
extern ssize_t readlink(const char *path, char *buffer, size_t size);
extern int symlink(const char *target, const char *linkpath);
extern int fchmod(int fd, mode_t mode);

#define errno (*__errno_location())

/* aarch64 Linux syscall numbers and open/fcntl/stat constants. */
#define SYS_unlinkat 35
#define SYS_linkat 37
#define SYS_newfstatat 79

#define AT_FDCWD (-100)
#define AT_SYMLINK_NOFOLLOW 0x100
#define AT_SYMLINK_FOLLOW 0x400

#define O_RDONLY 0
#define O_WRONLY 1
#define O_CREAT 0100
#define O_EXCL 0200
#define O_CLOEXEC 02000000

#define EPERM 1
#define EINTR 4
#define EACCES 13
#define EXDEV 18
#define ENOSYS 38
#define EOPNOTSUPP 95

#define S_IFMT 0170000
#define S_IFDIR 0040000
#define S_IFLNK 0120000
#define S_ISDIR(mode) (((mode) & S_IFMT) == S_IFDIR)
#define S_ISLNK(mode) (((mode) & S_IFMT) == S_IFLNK)

#define PATH_MAX 4096

/* Matches glibc's aarch64 struct stat (the Linux asm-generic layout). */
struct stat {
    unsigned long st_dev;
    unsigned long st_ino;
    unsigned int st_mode;
    unsigned int st_nlink;
    unsigned int st_uid;
    unsigned int st_gid;
    unsigned long st_rdev;
    unsigned long __pad1;
    long st_size;
    int st_blksize;
    int __pad2;
    long st_blocks;
    long st_atime;
    unsigned long st_atime_nsec;
    long st_mtime;
    unsigned long st_mtime_nsec;
    long st_ctime;
    unsigned long st_ctime_nsec;
    unsigned int __unused4;
    unsigned int __unused5;
};

#define MAX_FAKE_LOCKS 32

struct fake_lock_link {
    char source[PATH_MAX];
    char destination[PATH_MAX];
    int active;
};

static struct fake_lock_link fake_lock_links[MAX_FAKE_LOCKS];

static int has_lock_suffix(const char *path) {
    size_t len = strlen(path);
    return len >= 5 && strcmp(path + len - 5, ".lock") == 0;
}

static void remember_fake_lock_link(const char *source, const char *destination) {
    if (!has_lock_suffix(destination)) return;
    for (int i = 0; i < MAX_FAKE_LOCKS; i++) {
        if (!fake_lock_links[i].active) {
            size_t source_len = strlen(source);
            size_t destination_len = strlen(destination);
            if (source_len >= sizeof(fake_lock_links[i].source) ||
                destination_len >= sizeof(fake_lock_links[i].destination)) {
                return;
            }
            memcpy(fake_lock_links[i].source, source, source_len + 1);
            memcpy(fake_lock_links[i].destination, destination, destination_len + 1);
            fake_lock_links[i].active = 1;
            return;
        }
    }
}

static int is_fake_lock_source(const char *path) {
    for (int i = 0; i < MAX_FAKE_LOCKS; i++) {
        if (fake_lock_links[i].active &&
            strcmp(fake_lock_links[i].source, path) == 0) {
            return 1;
        }
    }
    return 0;
}

static void forget_fake_lock_destination(const char *path) {
    for (int i = 0; i < MAX_FAKE_LOCKS; i++) {
        if (fake_lock_links[i].active &&
            strcmp(fake_lock_links[i].destination, path) == 0) {
            fake_lock_links[i].active = 0;
        }
    }
}

static int stat_with_fake_links(int dirfd, const char *path, struct stat *st, int flags) {
    long rc = syscall(SYS_newfstatat, dirfd, path, st, flags);
    if (rc == 0 && is_fake_lock_source(path)) {
        st->st_nlink = 2;
    }
    return (int) rc;
}

int stat(const char *path, struct stat *st) {
    return stat_with_fake_links(AT_FDCWD, path, st, 0);
}

int lstat(const char *path, struct stat *st) {
    return stat_with_fake_links(AT_FDCWD, path, st, AT_SYMLINK_NOFOLLOW);
}

int fstatat(int dirfd, const char *path, struct stat *st, int flags) {
    return stat_with_fake_links(dirfd, path, st, flags);
}

int unlink(const char *path) {
    long rc = syscall(SYS_unlinkat, AT_FDCWD, path, 0);
    if (rc == 0) forget_fake_lock_destination(path);
    return (int) rc;
}

int unlinkat(int dirfd, const char *path, int flags) {
    long rc = syscall(SYS_unlinkat, dirfd, path, flags);
    if (rc == 0 && dirfd == AT_FDCWD && flags == 0) {
        forget_fake_lock_destination(path);
    }
    return (int) rc;
}

static int copy_file(const char *src, const char *dst, int follow) {
    struct stat st;
    int rc = follow ? stat(src, &st) : lstat(src, &st);
    if (rc != 0) {
        return -1;
    }
    if (S_ISDIR(st.st_mode)) {
        errno = EPERM;
        return -1;
    }
    if (S_ISLNK(st.st_mode)) {
        char target[PATH_MAX];
        ssize_t len = readlink(src, target, sizeof(target) - 1);
        if (len < 0) {
            return -1;
        }
        target[len] = '\0';
        return symlink(target, dst);
    }

    int in_fd = open(src, O_RDONLY | O_CLOEXEC);
    if (in_fd < 0) {
        return -1;
    }
    int out_fd = open(dst, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0600);
    if (out_fd < 0) {
        int saved = errno;
        close(in_fd);
        errno = saved;
        return -1;
    }

    char buffer[65536];
    for (;;) {
        ssize_t n = read(in_fd, buffer, sizeof(buffer));
        if (n < 0) {
            if (errno == EINTR) continue;
            goto fail;
        }
        if (n == 0) break;
        ssize_t offset = 0;
        while (offset < n) {
            ssize_t written = write(out_fd, buffer + offset, (size_t) (n - offset));
            if (written < 0) {
                if (errno == EINTR) continue;
                goto fail;
            }
            offset += written;
        }
    }

    if (fchmod(out_fd, st.st_mode & 07777) != 0 && errno != EPERM) {
        goto fail;
    }
    close(in_fd);
    close(out_fd);
    return 0;

fail:;
    int saved = errno;
    close(in_fd);
    close(out_fd);
    unlink(dst);
    errno = saved;
    return -1;
}

static int should_fallback(int error) {
    return error == EACCES || error == EPERM || error == EOPNOTSUPP ||
           error == ENOSYS || error == EXDEV;
}

int link(const char *oldpath, const char *newpath) {
    long rc = syscall(SYS_linkat, AT_FDCWD, oldpath, AT_FDCWD, newpath, 0);
    if (rc == 0) {
        return 0;
    }
    int saved = errno;
    if (should_fallback(saved)) {
        int copied = copy_file(oldpath, newpath, 1);
        if (copied == 0) remember_fake_lock_link(oldpath, newpath);
        return copied;
    }
    errno = saved;
    return -1;
}

int linkat(int olddirfd, const char *oldpath, int newdirfd, const char *newpath, int flags) {
    long rc = syscall(SYS_linkat, olddirfd, oldpath, newdirfd, newpath, flags);
    if (rc == 0) {
        return 0;
    }
    int saved = errno;
    if (should_fallback(saved) && olddirfd == AT_FDCWD && newdirfd == AT_FDCWD) {
        int copied = copy_file(oldpath, newpath, (flags & AT_SYMLINK_FOLLOW) != 0);
        if (copied == 0) remember_fake_lock_link(oldpath, newpath);
        return copied;
    }
    errno = saved;
    return -1;
}
