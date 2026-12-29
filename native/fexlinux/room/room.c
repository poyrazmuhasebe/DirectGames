// libdgroom.so, loaded into FEX: /tmp, /var/tmp and /dev/shm lie in the folder DG_ROOM names, as an app has none of them.
// Where Android allows no sockets with a file name (the debugging access, "adb shell", is one such place), such a
// socket gets a name without a file; at the file's place lies a small one that says so, and is shown as a socket.
// FEX hands every path on through the C library (DroidDeck's patches 0013 and 0016), mostly through syscall().
#define _GNU_SOURCE
#include <dirent.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/un.h>
#include <unistd.h>

static char room[512]; static size_t roomLen;
__attribute__((constructor)) static void start(void) { const char *r = getenv("DG_ROOM"); if (r && strlen(r) < sizeof room) { strcpy(room, r); roomLen = strlen(room); } }

static const struct { const char *of; size_t len; const char *to; } places[] = { { "/tmp", 4, "/tmp" }, { "/var/tmp", 8, "/tmp" }, { "/dev/shm", 8, "/shm" }, { "/run/shm", 8, "/shm" } };
/* p itself, or in b where it lies here. */
static const char *here(const char *p, char *b)
{
    if ((size_t)p < 4096 || !roomLen || p[0] != '/') return p;
    for (unsigned i = 0; i < sizeof places / sizeof *places; i++)
        if (!strncmp(p, places[i].of, places[i].len) && (p[places[i].len] == '/' || !p[places[i].len]))
            return snprintf(b, PATH_MAX, "%s%s%s", room, places[i].to, p + places[i].len) < PATH_MAX ? b : p;
    return p;
}

static long raw(long n, long a, long b, long c, long d, long e, long f)
{
    register long x8 asm("x8") = n; register long x0 asm("x0") = a; register long x1 asm("x1") = b; register long x2 asm("x2") = c;
    register long x3 asm("x3") = d; register long x4 asm("x4") = e; register long x5 asm("x5") = f;
    asm volatile("svc #0" : "+r"(x0) : "r"(x8), "r"(x1), "r"(x2), "r"(x3), "r"(x4), "r"(x5) : "memory", "cc");
    return x0;
}
static long back(long r) { if (r < 0 && r > -4096) { errno = -r; return -1; } return r; }

/* A socket's address, where it is a file; in s. */
static const struct sockaddr *address(const struct sockaddr *a, socklen_t *len, struct sockaddr_un *s)
{
    char b[PATH_MAX]; const struct sockaddr_un *u = (const void *)a;
    if (!a || *len < sizeof(sa_family_t) + 2 || a->sa_family != AF_UNIX || u->sun_path[0] != '/') return a;
    char p[sizeof u->sun_path + 1]; size_t n = *len - offsetof(struct sockaddr_un, sun_path); if (n > sizeof u->sun_path) n = sizeof u->sun_path;
    memcpy(p, u->sun_path, n); p[n] = 0;
    const char *h = here(p, b); if (h == p) return a;
    if (strlen(h) >= sizeof s->sun_path) { errno = ENAMETOOLONG; return a; }
    s->sun_family = AF_UNIX; strcpy(s->sun_path, h); *len = offsetof(struct sockaddr_un, sun_path) + strlen(h) + 1;
    return (const struct sockaddr *)s;
}

static const char SIGN[] = "This is a socket of dgroom, without a file.\n";
static int signed_file(int d, const char *p)
{
    char b[sizeof SIGN]; long f = raw(SYS_openat, d, (long)p, O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK, 0, 0, 0), n;
    if (f < 0) return 0;
    n = raw(SYS_read, f, (long)b, sizeof b, 0, 0, 0); raw(SYS_close, f, 0, 0, 0, 0, 0);
    return n == sizeof SIGN - 1 && !memcmp(b, SIGN, n);
}
#define OURS(mode, size) (S_ISREG(mode) && (size) == sizeof SIGN - 1)

/* The name without a file that belongs to what lies at [p]; its length, or 0 when nothing of ours is there. */
static socklen_t nameless(const char *p, struct sockaddr_un *s)
{
    struct stat st;
    if (raw(SYS_newfstatat, AT_FDCWD, (long)p, (long)&st, 0, 0, 0) || !OURS(st.st_mode, st.st_size) || !signed_file(AT_FDCWD, p)) return 0;
    memset(s, 0, sizeof *s); s->sun_family = AF_UNIX;
    return offsetof(struct sockaddr_un, sun_path) + 1 + snprintf(s->sun_path + 1, sizeof s->sun_path - 1, "dgroom-%lx-%lx", (long)st.st_dev, (long)st.st_ino);
}

static int sign(const char *p)
{
    long f = raw(SYS_openat, AT_FDCWD, (long)p, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0600, 0, 0), n;
    if (f < 0) return -1;
    n = raw(SYS_write, f, (long)SIGN, sizeof SIGN - 1, 0, 0, 0); raw(SYS_close, f, 0, 0, 0, 0, 0);
    return n == sizeof SIGN - 1 ? 0 : -1;
}

static long socket_with_name(long n, int fd, const struct sockaddr *a, socklen_t len)
{
    long r = raw(n, fd, (long)a, len, 0, 0, 0);
    const struct sockaddr_un *u = (const void *)a; struct sockaddr_un s; char p[sizeof u->sun_path + 1]; size_t m;
    if (r >= 0 || !a || len <= offsetof(struct sockaddr_un, sun_path) || a->sa_family != AF_UNIX || !u->sun_path[0]) return r;
    m = len - offsetof(struct sockaddr_un, sun_path); if (m > sizeof u->sun_path) m = sizeof u->sun_path;
    memcpy(p, u->sun_path, m); p[m] = 0;
    if (n == SYS_bind) { if (r != -EACCES && r != -EPERM) return r; if (sign(p)) return r; }
    else if (r != -ECONNREFUSED && r != -EACCES && r != -EPERM) return r;
    return (len = nameless(p, &s)) ? raw(n, fd, (long)&s, len, 0, 0, 0) : r;
}

/* Android's rules forbid opening a file in memory by its name in /proc, even to the program that made it. A library
 * that is loaded from memory is opened in just this way, for reading: such an open gets a copy of what is in it. */
static long from_memory(const char *p, long flags)
{
    char link[300], b[65536]; const char *q = 0, *name; char *end; long n, f, fd; off_t at = 0;
    if ((flags & O_ACCMODE) != O_RDONLY || (flags & (O_CREAT | O_TRUNC | O_PATH))) return -EACCES;
    if (!strncmp(p, "/proc/self/fd/", 14)) q = p + 14;
    else if (!strncmp(p, "/proc/thread-self/fd/", 21)) q = p + 21;
    else if (!strncmp(p, "/dev/fd/", 8)) q = p + 8;
    else if (!strncmp(p, "/proc/", 6) && strtol(p + 6, &end, 10) == raw(SYS_getpid, 0, 0, 0, 0, 0, 0) && !strncmp(end, "/fd/", 4)) q = end + 4;
    if (!q || *q < '0' || *q > '9') return -EACCES;
    fd = strtol(q, &end, 10); if (*end) return -EACCES;
    n = raw(SYS_readlinkat, AT_FDCWD, (long)p, (long)link, sizeof link - 1, 0, 0);
    if (n < 8 || strncmp(link, "/memfd:", 7)) return -EACCES;
    link[n] = 0; name = link + 7; if (n > 10 && !strcmp(link + n - 10, " (deleted)")) link[n - 10] = 0;
    if ((f = raw(SYS_memfd_create, (long)name, flags & O_CLOEXEC ? 1 : 0, 0, 0, 0, 0)) < 0) return f;
    while ((n = raw(SYS_pread64, fd, (long)b, sizeof b, at, 0, 0)) > 0) { if (raw(SYS_pwrite64, f, (long)b, n, at, 0, 0) != n) { n = -EIO; break; } at += n; }
    if (n < 0) { raw(SYS_close, f, 0, 0, 0, 0, 0); return n; }
    return f;
}

long syscall(long n, ...)
{
    va_list v; va_start(v, n); long a[6]; for (int i = 0; i < 6; i++) a[i] = va_arg(v, long); va_end(v);
    char b1[PATH_MAX], b2[PATH_MAX];
#define P(i, b) a[i] = (long)here((const char *)a[i], b)
    switch (n) {
    case SYS_chdir: case SYS_truncate: case SYS_statfs: case SYS_execve: P(0, b1); break;
    case SYS_openat: case SYS_openat2: case SYS_mkdirat: case SYS_mknodat: case SYS_unlinkat: case SYS_faccessat: case SYS_faccessat2: case SYS_fchmodat: case SYS_fchownat:
    case SYS_newfstatat: case SYS_statx: case SYS_readlinkat: case SYS_utimensat: case SYS_inotify_add_watch: case SYS_execveat: case SYS_name_to_handle_at: P(1, b1); break;
    case SYS_renameat: case SYS_renameat2: case SYS_linkat: P(1, b1); P(3, b2); break;
    case SYS_symlinkat: P(2, b1); break;
    case SYS_setxattr: case SYS_lsetxattr: case SYS_getxattr: case SYS_lgetxattr: case SYS_listxattr: case SYS_llistxattr: case SYS_removexattr: case SYS_lremovexattr: P(0, b1); break;
    case SYS_connect: case SYS_bind: { struct sockaddr_un s; socklen_t l = a[2]; a[1] = (long)address((const void *)a[1], &l, &s); return back(socket_with_name(n, a[0], (const void *)a[1], l)); }
    }
    long r = raw(n, a[0], a[1], a[2], a[3], a[4], a[5]);
    if (r == -EACCES && n == SYS_openat) r = from_memory((const char *)a[1], a[2]);
    if (r == -EACCES && n == SYS_openat2) r = from_memory((const char *)a[1], *(const long *)a[2]);
    if (!r && n == SYS_newfstatat) { struct stat *t = (void *)a[2]; if (OURS(t->st_mode, t->st_size) && signed_file(a[0], (const char *)a[1])) { t->st_mode = (t->st_mode & 07777) | S_IFSOCK; t->st_size = 0; } }
    if (!r && n == SYS_statx) { struct statx *t = (void *)a[4]; if (OURS(t->stx_mode, t->stx_size) && signed_file(a[0], (const char *)a[1])) { t->stx_mode = (t->stx_mode & 07777) | S_IFSOCK; t->stx_size = 0; } }
    return back(r);
}

#define MODE(f, m) mode_t m = 0; if ((f) & (O_CREAT | __O_TMPFILE)) { va_list v; va_start(v, f); m = va_arg(v, mode_t); va_end(v); }
int open(const char *p, int f, ...) { MODE(f, m) return syscall(SYS_openat, AT_FDCWD, p, f, m); }
int open64(const char *p, int f, ...) { MODE(f, m) return syscall(SYS_openat, AT_FDCWD, p, f, m); }
int openat(int d, const char *p, int f, ...) { MODE(f, m) return syscall(SYS_openat, d, p, f, m); }
int openat64(int d, const char *p, int f, ...) { MODE(f, m) return syscall(SYS_openat, d, p, f, m); }
int creat(const char *p, mode_t m) { return syscall(SYS_openat, AT_FDCWD, p, O_CREAT | O_WRONLY | O_TRUNC, m); }
int access(const char *p, int m) { return syscall(SYS_faccessat, AT_FDCWD, p, m); }
int stat(const char *p, struct stat *s) { return syscall(SYS_newfstatat, AT_FDCWD, p, s, 0); }
int stat64(const char *p, struct stat64 *s) { return syscall(SYS_newfstatat, AT_FDCWD, p, s, 0); }
int lstat(const char *p, struct stat *s) { return syscall(SYS_newfstatat, AT_FDCWD, p, s, AT_SYMLINK_NOFOLLOW); }
int lstat64(const char *p, struct stat64 *s) { return syscall(SYS_newfstatat, AT_FDCWD, p, s, AT_SYMLINK_NOFOLLOW); }
int fstatat(int d, const char *p, struct stat *s, int f) { return syscall(SYS_newfstatat, d, p, s, f); }
int fstatat64(int d, const char *p, struct stat64 *s, int f) { return syscall(SYS_newfstatat, d, p, s, f); }
int statx(int d, const char *p, int f, unsigned m, struct statx *s) { return syscall(SYS_statx, d, p, f, m, s); }
int mkdir(const char *p, mode_t m) { return syscall(SYS_mkdirat, AT_FDCWD, p, m); }
int mkdirat(int d, const char *p, mode_t m) { return syscall(SYS_mkdirat, d, p, m); }
int unlink(const char *p) { return syscall(SYS_unlinkat, AT_FDCWD, p, 0); }
int rmdir(const char *p) { return syscall(SYS_unlinkat, AT_FDCWD, p, AT_REMOVEDIR); }
int unlinkat(int d, const char *p, int f) { return syscall(SYS_unlinkat, d, p, f); }
int rename(const char *p, const char *q) { return syscall(SYS_renameat, AT_FDCWD, p, AT_FDCWD, q); }
int link(const char *p, const char *q) { return syscall(SYS_linkat, AT_FDCWD, p, AT_FDCWD, q, 0); }
int symlink(const char *p, const char *q) { return syscall(SYS_symlinkat, p, AT_FDCWD, q); }
int chmod(const char *p, mode_t m) { return syscall(SYS_fchmodat, AT_FDCWD, p, m); }
int chown(const char *p, uid_t u, gid_t g) { return syscall(SYS_fchownat, AT_FDCWD, p, u, g, 0); }
int chdir(const char *p) { return syscall(SYS_chdir, p); }
ssize_t readlink(const char *p, char *b, size_t n) { return syscall(SYS_readlinkat, AT_FDCWD, p, b, n); }
ssize_t readlinkat(int d, const char *p, char *b, size_t n) { return syscall(SYS_readlinkat, d, p, b, n); }
int connect(int f, const struct sockaddr *a, socklen_t l) { return syscall(SYS_connect, f, a, (long)l); }
int bind(int f, const struct sockaddr *a, socklen_t l) { return syscall(SYS_bind, f, a, (long)l); }
DIR *opendir(const char *p) { int f = syscall(SYS_openat, AT_FDCWD, p, O_RDONLY | O_DIRECTORY | O_CLOEXEC, 0); if (f < 0) return 0; DIR *d = fdopendir(f); if (!d) close(f); return d; }
