/*
 * Minimal talloc configuration for Android/Bionic (aarch64, API 26+).
 *
 * talloc's upstream build generates config.h with Samba's waf. This small
 * header defines the subset needed to compile talloc.c as a standalone
 * shared library for Android; the source files are unmodified upstream
 * talloc 2.6.0.
 */
#define HAVE_STDINT_H 1
#define HAVE_STRING_H 1
#define HAVE_STDBOOL_H 1
#define HAVE_BOOL 1
#define HAVE_SYS_TYPES_H 1
#define HAVE_INTTYPES_H 1
#define HAVE_STDLIB_H 1
#define HAVE_UNISTD_H 1
#define HAVE_ERRNO_DECL 1
#define HAVE_INTPTR_T 1
#define HAVE_UINTPTR_T 1
#define HAVE_PTRDIFF_T 1
#define HAVE_USLEEP 1
#define HAVE_DLFCN_H 1
#define HAVE_DLOPEN 1
#define HAVE_DLERROR 1
#define HAVE_DLSYM 1
#define HAVE_DLCLOSE 1
#define HAVE_VA_COPY 1
#define HAVE___VA_COPY 1
#define HAVE_CONSTRUCTOR_ATTRIBUTE 1
#define HAVE_GETAUXVAL 1
#define HAVE_SYS_AUXV_H 1
#define HAVE_STRDUP 1
#define HAVE_MEMMOVE 1
#define HAVE_STRNLEN 1
#define HAVE_STRNDUP 1
#define HAVE_VSNPRINTF 1
#define HAVE_SNPRINTF 1
#define HAVE_C99_VSNPRINTF 1
#define HAVE_FUNCTION_MACRO 1
#define HAVE_DECL_ENVIRON 1
#define HAVE_DECL_EWOULDBLOCK 1
#define HAVE_MEMSET_EXPLICIT 1
#define TALLOC_BUILD_VERSION_MAJOR 2
#define TALLOC_BUILD_VERSION_MINOR 6
#define TALLOC_BUILD_VERSION_RELEASE 0

/* Android API 26 does not provide C23 memset_explicit(). */
#include <string.h>
static inline void *asl_memset_explicit(void *s, int c, size_t n) {
    volatile unsigned char *p = (volatile unsigned char *)s;
    while (n-- > 0) *p++ = (unsigned char)c;
    return s;
}
#define memset_explicit asl_memset_explicit
