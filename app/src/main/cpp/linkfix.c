/*
 * linkfix.c — libraria LD_PRELOAD para distros glibc (Ubuntu/Debian) sob PRoot.
 *
 * O Android nega a criação de hard links em ficheiros de dados de apps
 * (SELinux: link() -> EACCES). O dpkg usa link() para criar backups
 * (/var/lib/dpkg/status-old, diversions-old) e falha com
 * "error creating new backup file ...: Permission denied"; ferramentas como
 * git/ln também falham.
 *
 * Esta libraria substitui link()/linkat() por uma cópia do conteúdo quando o
 * kernel recusa o hard link (EACCES/EPERM/EOPNOTSUPP/EXDEV), preservando o
 * modo do ficheiro. É compilada para aarch64 com a glibc do guest (sem ligar
 * libc: os símbolos são resolvidos pelo ld.so da distro quando carregada via
 * LD_PRELOAD).
 *
 * Compilar com scripts/build-linkfix.sh (ver cabeçalho do script).
 */

#include <errno.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <unistd.h>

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
        char target[4096];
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
        return copy_file(oldpath, newpath, 1);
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
        return copy_file(oldpath, newpath, (flags & AT_SYMLINK_FOLLOW) != 0);
    }
    errno = saved;
    return -1;
}
