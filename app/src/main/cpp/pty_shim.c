/*
 * pty_shim.c — ponte JNI mínima para criar um PTY e lançar um processo
 * (o PRoot) com stdin/stdout/stderr ligados ao terminal.
 *
 * API exposta (classe Kotlin com.mdfpva.wslandroid.core.terminal.PtyNative):
 *   IntArray createSubprocess(argv, envp, cwd, rows, cols) -> [pid, masterFd] ou [-1, -1]
 *   int readBytes(fd, buffer)            -> bytes lidos (>0), 0/-1 no fim
 *   int writeBytes(fd, data, off, len)   -> bytes escritos ou -1
 *   int setWindowSize(fd, rows, cols)    -> 0 ou -1
 *   void closeFd(fd)
 *   int waitForPid(pid)                  -> código de saída (128+sig se sinalizado)
 *   int killPid(pid, signal)             -> 0 ou -1
 *
 * Nota: depois do fork() o processo filho só usa funções async-signal-safe
 * (close, setsid, open, ioctl, dup2, chdir, sigaction, sigprocmask, execve,
 * write, _exit) — o pai já preparou os arrays argv/envp antes do fork.
 */

#define _GNU_SOURCE

#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

#define JNI_FN(name) Java_com_mdfpva_wslandroid_core_terminal_PtyNative_##name

static char **to_c_array(JNIEnv *env, jobjectArray array) {
    if (array == NULL) {
        return NULL;
    }
    jsize len = (*env)->GetArrayLength(env, array);
    char **result = (char **)calloc((size_t) len + 1, sizeof(char *));
    if (result == NULL) {
        return NULL;
    }
    for (jsize i = 0; i < len; i++) {
        jstring s = (jstring)(*env)->GetObjectArrayElement(env, array, i);
        if (s == NULL) {
            return result;
        }
        const char *utf = (*env)->GetStringUTFChars(env, s, NULL);
        if (utf == NULL) {
            (*env)->DeleteLocalRef(env, s);
            return result;
        }
        result[i] = strdup(utf);
        (*env)->ReleaseStringUTFChars(env, s, utf);
        (*env)->DeleteLocalRef(env, s);
        if (result[i] == NULL) {
            return result;
        }
    }
    return result;
}

static void free_c_array(char **arr) {
    if (arr == NULL) {
        return;
    }
    for (int i = 0; arr[i] != NULL; i++) {
        free(arr[i]);
    }
    free(arr);
}

JNIEXPORT jintArray JNICALL JNI_FN(createSubprocess)(
    JNIEnv *env,
    jobject thiz,
    jobjectArray argvArr,
    jobjectArray envArr,
    jstring cwdStr,
    jint rows,
    jint cols
) {
    (void) thiz;
    jintArray result = (*env)->NewIntArray(env, 2);
    if (result == NULL) {
        return NULL;
    }
    jint failure[2] = { -1, -1 };
    if (argvArr == NULL) {
        (*env)->SetIntArrayRegion(env, result, 0, 2, failure);
        return result;
    }

    char **argv = to_c_array(env, argvArr);
    char **envp = to_c_array(env, envArr);
    const char *cwd = (cwdStr != NULL) ? (*env)->GetStringUTFChars(env, cwdStr, NULL) : NULL;

    int master = -1;
    pid_t pid = -1;
    int ok = 0;

    if (argv != NULL && argv[0] != NULL && envp != NULL) {
        master = posix_openpt(O_RDWR | O_NOCTTY);
        if (master >= 0) {
            if (grantpt(master) == 0 && unlockpt(master) == 0) {
                char slaveName[128];
                if (ptsname_r(master, slaveName, sizeof(slaveName)) == 0) {
                    struct winsize ws;
                    memset(&ws, 0, sizeof(ws));
                    ws.ws_row = (unsigned short)(rows > 0 ? rows : 24);
                    ws.ws_col = (unsigned short)(cols > 0 ? cols : 80);
                    ioctl(master, TIOCSWINSZ, &ws);

                    int errpipe[2];
                    if (pipe(errpipe) == 0) {
                        fcntl(errpipe[0], F_SETFD, FD_CLOEXEC);
                        fcntl(errpipe[1], F_SETFD, FD_CLOEXEC);
                        fcntl(master, F_SETFD, FD_CLOEXEC);

                        pid = fork();
                        if (pid < 0) {
                            close(errpipe[0]);
                            close(errpipe[1]);
                            pid = -1;
                        } else if (pid == 0) {
                            /* ---- processo filho: apenas syscalls async-signal-safe ---- */
                            close(errpipe[0]);
                            close(master);
                            setsid();
                            int slave = open(slaveName, O_RDWR | O_NOCTTY);
                            if (slave < 0) {
                                int e = errno;
                                (void)!write(errpipe[1], &e, sizeof(e));
                                _exit(127);
                            }
                            ioctl(slave, TIOCSCTTY, 0);
                            dup2(slave, STDIN_FILENO);
                            dup2(slave, STDOUT_FILENO);
                            dup2(slave, STDERR_FILENO);
                            if (slave > STDERR_FILENO) {
                                close(slave);
                            }
                            if (cwd != NULL) {
                                chdir(cwd);
                            }
                            struct sigaction sa;
                            memset(&sa, 0, sizeof(sa));
                            sa.sa_handler = SIG_DFL;
                            sigaction(SIGPIPE, &sa, NULL);
                            sigset_t empty;
                            sigemptyset(&empty);
                            sigprocmask(SIG_SETMASK, &empty, NULL);

                            execve(argv[0], argv, envp);
                            int e = errno;
                            (void)!write(errpipe[1], &e, sizeof(e));
                            _exit(127);
                        } else {
                            /* ---- pai ---- */
                            close(errpipe[1]);
                            int childErrno = 0;
                            ssize_t n;
                            do {
                                n = read(errpipe[0], &childErrno, sizeof(childErrno));
                            } while (n < 0 && errno == EINTR);
                            close(errpipe[0]);
                            if (n == 0) {
                                ok = 1;
                            } else {
                                int status;
                                while (waitpid(pid, &status, 0) < 0 && errno == EINTR) {
                                }
                                pid = -1;
                            }
                        }
                    }
                }
            }
            if (!ok && master >= 0) {
                close(master);
                master = -1;
            }
        }
    }

    jint out[2];
    if (ok) {
        out[0] = (jint) pid;
        out[1] = (jint) master;
    } else {
        out[0] = -1;
        out[1] = -1;
    }
    (*env)->SetIntArrayRegion(env, result, 0, 2, out);

    if (cwd != NULL) {
        (*env)->ReleaseStringUTFChars(env, cwdStr, cwd);
    }
    free_c_array(argv);
    free_c_array(envp);
    return result;
}

JNIEXPORT jint JNICALL JNI_FN(readBytes)(JNIEnv *env, jobject thiz, jint fd, jbyteArray buffer) {
    (void) thiz;
    jsize len = (*env)->GetArrayLength(env, buffer);
    if (len <= 0) {
        return 0;
    }
    char *tmp = (char *)malloc((size_t) len);
    if (tmp == NULL) {
        return -1;
    }
    ssize_t n;
    do {
        n = read((int) fd, tmp, (size_t) len);
    } while (n < 0 && errno == EINTR);
    if (n > 0) {
        (*env)->SetByteArrayRegion(env, buffer, 0, (jsize) n, (const jbyte *) tmp);
    }
    free(tmp);
    return (jint) n;
}

JNIEXPORT jint JNICALL JNI_FN(writeBytes)(
    JNIEnv *env,
    jobject thiz,
    jint fd,
    jbyteArray data,
    jint offset,
    jint length
) {
    (void) thiz;
    if (length <= 0) {
        return 0;
    }
    char *tmp = (char *)malloc((size_t) length);
    if (tmp == NULL) {
        return -1;
    }
    (*env)->GetByteArrayRegion(env, data, offset, length, (jbyte *) tmp);
    ssize_t n;
    do {
        n = write((int) fd, tmp, (size_t) length);
    } while (n < 0 && errno == EINTR);
    free(tmp);
    return (jint) n;
}

JNIEXPORT jint JNICALL JNI_FN(setWindowSize)(JNIEnv *env, jobject thiz, jint fd, jint rows, jint cols) {
    (void) env;
    (void) thiz;
    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_row = (unsigned short)(rows > 0 ? rows : 24);
    ws.ws_col = (unsigned short)(cols > 0 ? cols : 80);
    return ioctl((int) fd, TIOCSWINSZ, &ws) == 0 ? 0 : -1;
}

JNIEXPORT void JNICALL JNI_FN(closeFd)(JNIEnv *env, jobject thiz, jint fd) {
    (void) env;
    (void) thiz;
    if (fd >= 0) {
        close((int) fd);
    }
}

JNIEXPORT jint JNICALL JNI_FN(waitForPid)(JNIEnv *env, jobject thiz, jint pid) {
    (void) env;
    (void) thiz;
    int status = 0;
    pid_t r;
    do {
        r = waitpid((pid_t) pid, &status, 0);
    } while (r < 0 && errno == EINTR);
    if (r < 0) {
        return -1;
    }
    if (WIFEXITED(status)) {
        return WEXITSTATUS(status);
    }
    if (WIFSIGNALED(status)) {
        return 128 + WTERMSIG(status);
    }
    return -1;
}

JNIEXPORT jint JNICALL JNI_FN(killPid)(JNIEnv *env, jobject thiz, jint pid, jint signalNumber) {
    (void) env;
    (void) thiz;
    return kill((pid_t) pid, signalNumber) == 0 ? 0 : -1;
}
