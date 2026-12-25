#define _GNU_SOURCE
/* Minimal host for Winedroid: runs Wine's unix loader inside this process and hands it the Surface.
 * See android/HOST_API.md in youri-winedroid. */
#include <fcntl.h>
#include <sys/socket.h>
#include <sched.h>
#include <jni.h>
#include <spawn.h>
#include <stdint.h>
#include <ctype.h>
#include <sys/wait.h>
#include <dlfcn.h>
#include <dirent.h>
#include <errno.h>
#include <sys/stat.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <android/log.h>
#include <android/native_window_jni.h>

#include "compositor.h"
#include "sc_present.h"

extern volatile int fps_limit;   /* compositor.c */
extern volatile int fit_mode;
extern volatile float fit_k[2], fit_o[2];

#define TAG "winehost"
#define LOG(...) do { __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__); fprintf(stderr, "winehost: "); fprintf(stderr, __VA_ARGS__); fputc(10, stderr); } while (0)

#if defined(__aarch64__)
# define UNIX_DIR "aarch64-unix"
#else
# define UNIX_DIR "x86_64-unix"
#endif

static char g_root[512], g_cmd[2048];
extern char **environ;
static ANativeWindow *g_window;
static int g_comp, g_fw, g_fh;
static void *g_android;
static void (*p_set_surface)(ANativeWindow *, int);
static unsigned (*p_frames)(void);
static void (*p_touch)(int, int, float, float);
static void (*p_key)(int, int);
static void (*p_button)(int, int, float, float);
static void (*p_scroll)(float, float);
static float g_last_x, g_last_y;   /* where the pointer last was: a mouse button click lands there */
static void (*p_text)(int);

/* Why a library did not load: the linker's message, or what is wrong with the file (missing, empty, cut short). */
static const char *dl_why(const char *path)
{
    static char msg[900], last[600];
    const char *e = dlerror();
    struct stat st;

    /* LOG() uses its arguments twice (logcat and wine.log): the second call finds dlerror() already
     * read, so it must give the same text again instead of "no linker message" */
    if (!e && !strcmp(last, path) && msg[0]) return msg;
    snprintf(last, sizeof(last), "%s", path);

    if (stat(path, &st) != 0) snprintf(msg, sizeof(msg), "file missing (%s): reinstall Winedroid", strerror(errno));
    else if (st.st_size < 4096) snprintf(msg, sizeof(msg), "file is only %lld bytes: damaged install, reinstall Winedroid", (long long)st.st_size);
    else snprintf(msg, sizeof(msg), "%s (%lld bytes)", e ? e : "no linker message", (long long)st.st_size);
    return msg;
}

/* Programs run in their own processes, so input goes to Winedroid over a socket they all inherit.
 * The layout is the driver's struct android_input_event. */
struct input_packet { int32_t type, a, b; float x, y; };
enum { INPUT_TOUCH, INPUT_BUTTON, INPUT_KEY, INPUT_SCROLL, INPUT_TEXT };
static int g_input_fd = -1;

static void send_input(int type, int a, int b, float x, float y)
{
    struct input_packet p = { type, a, b, x, y };
    if (send(g_input_fd, &p, sizeof(p), MSG_DONTWAIT | MSG_NOSIGNAL) < 0 && type == INPUT_BUTTON && a >= 0)
        LOG("mouse button not delivered: %s", strerror(errno));
}
static void send_touch(int action, int id, float x, float y) { send_input(INPUT_TOUCH, action, id, x, y); }
static void send_button(int button, int down, float x, float y) { send_input(INPUT_BUTTON, button, down, x, y); }
static void send_key(int code, int down)
{
    static int logged;
    if (logged < 30) { logged++; LOG("key %d %s", code, down ? "down" : "up"); }
    send_input(INPUT_KEY, code, down, 0, 0);
}
static void send_text(int cp) { send_input(INPUT_TEXT, cp, 0, 0, 0); }
static void send_scroll(float dx, float dy) { send_input(INPUT_SCROLL, 0, 0, dx, dy); }

static int open_input_channel(void)
{
    int fd[2];
    char value[16];
    if (g_input_fd >= 0) return 1;
    if (socketpair(AF_UNIX, SOCK_SEQPACKET, 0, fd)) { LOG("input channel: %s", strerror(errno)); return 0; }
    fcntl(fd[1], F_SETFD, FD_CLOEXEC);   /* only the read end goes to Wine's processes */
    snprintf(value, sizeof(value), "%d", fd[0]);
    setenv("WINEANDROID_INPUT", value, 1);
    g_input_fd = fd[1];
    return 1;
}

/* Processor affinity from the settings ("0,1,6"): Wine's threads and processes started from here inherit it. */
static void set_affinity(void)
{
    const char *s = getenv("WINEHOST_CPUS");
    cpu_set_t set;
    CPU_ZERO(&set);
    while (s && *s)
    {
        char *end;
        long cpu = strtol(s, &end, 10);
        if (end == s) break;
        if (cpu >= 0 && cpu < CPU_SETSIZE) CPU_SET(cpu, &set);
        s = *end == ',' ? end + 1 : end;
    }
    if (CPU_COUNT(&set) && sched_setaffinity(0, sizeof(set), &set)) LOG("cannot set processor affinity: %s", strerror(errno));
}

static void *wine_thread(void *arg)
{
    set_affinity();
    char path[640], loader[640];
    void *ntdll, *android;
    void (*wine_main)(int, char **);
    char **argv, *p = g_cmd;
    size_t argv_size = strlen(g_cmd) + 2;
    int argc = 1;

    if (!(argv = calloc(argv_size, sizeof(*argv))))
    {
        LOG("could not allocate wine arguments");
        return NULL;
    }

    snprintf(path, sizeof(path), "%s/lib/wine/" UNIX_DIR "/ntdll.so", g_root);
    if (!(ntdll = dlopen(path, RTLD_NOW | RTLD_GLOBAL))) { LOG("ntdll.so: %s", dl_why(path)); free(argv); return NULL; }
    if (!(wine_main = dlsym(ntdll, "__wine_main"))) { LOG("no __wine_main: %s", dlerror()); free(argv); return NULL; }

    snprintf(loader, sizeof(loader), "%s/bin/wine", g_root);
    LOG("starting wine: %s %s", loader, g_cmd);
    argv[0] = loader;
    /* Program and arguments, split on whitespace; double quotes keep spaces inside one argument. */
    while (*p)
    {
        char *out = p;
        int quoted = 0, more;
        while (isspace((unsigned char)*p)) p++;
        if (!*p) break;
        out = p;
        argv[argc++] = p;
        while (*p && (quoted || !isspace((unsigned char)*p)))
        {
            if (*p == '"') { quoted = !quoted; p++; continue; }
            *out++ = *p++;
        }
        more = *p;
        *out = 0;
        if (more) p++;
    }
    argv[argc] = NULL;
    wine_main(argc, argv);   /* does not return: Wine calls exit() */
    free(argv);
    return NULL;
}

/* "New Task": another program in the running session, started the way Wine starts its own children
 * (the loader with our environment, which points at the same prefix and wineserver) */
static void *reap(void *arg)
{
    int status = 0;
    waitpid((pid_t)(intptr_t)arg, &status, 0);
    LOG("task finished: 0x%x", status);
    return NULL;
}

JNIEXPORT jboolean JNICALL
Java_org_projectyouri_winehost_Native_exec(JNIEnv *env, jclass cls, jstring command)
{
    char loader_path[640], line[1024], *argv[40], *p = line;
    const char *c;
    int argc = 0, err;
    pid_t pid;
    pthread_t th;

    if (!g_root[0]) return JNI_FALSE;
    c = (*env)->GetStringUTFChars(env, command, NULL);
    snprintf(line, sizeof(line), "%s", c);
    (*env)->ReleaseStringUTFChars(env, command, c);
    snprintf(loader_path, sizeof(loader_path), "%s/bin/wine", g_root);
    argv[argc++] = loader_path;
    argv[argc++] = "start";
    /* split on spaces; "double quotes" keep a space inside one argument */
    while (*p && argc < 38)
    {
        char *out;
        int quoted = 0, more;
        while (*p == ' ') p++;
        if (!*p) break;
        out = p;
        argv[argc++] = p;
        while (*p && (quoted || *p != ' '))
        {
            if (*p == '"') { quoted = !quoted; p++; continue; }
            *out++ = *p++;
        }
        more = *p;
        *out = 0;
        if (more) p++;
    }
    argv[argc] = NULL;
    err = posix_spawn(&pid, loader_path, NULL, NULL, argv, environ);
    if (err) { LOG("cannot start task: %s", strerror(err)); return JNI_FALSE; }
    if (!pthread_create(&th, NULL, reap, (void *)(intptr_t)pid)) pthread_detach(th);
    return JNI_TRUE;
}

/* Runs wineboot for a new prefix and waits for it. No window is shown. */
JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_initPrefix(JNIEnv *env, jclass cls, jstring root, jstring prefix, jstring tmp)
{
    const char *r = (*env)->GetStringUTFChars(env, root, NULL);
    const char *p = (*env)->GetStringUTFChars(env, prefix, NULL);
    const char *t = (*env)->GetStringUTFChars(env, tmp, NULL);
    char buf[640], loader[640], logf[640], *argv[] = { loader, "wineboot", "-i", NULL };
    posix_spawn_file_actions_t files;
    int err, status = 0;
    pid_t pid;

    snprintf(loader, sizeof(loader), "%s/bin/wine", r);
    snprintf(logf, sizeof(logf), "%s/wineboot.log", t);
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR, r); setenv("LD_LIBRARY_PATH", buf, 1);
    snprintf(buf, sizeof(buf), "%s/bin/wineserver", r); setenv("WINESERVER", buf, 1);
    setenv("WINELOADER", loader, 1);
    setenv("WINELOADERNOEXEC", "1", 1);
    setenv("WINEPREFIX", p, 1);
    setenv("HOME", t, 1);
    setenv("TMPDIR", t, 1);
    setenv("WINEDEBUG", "err+all,fixme-all", 1);
    setenv("WINEDLLOVERRIDES", "winemenubuilder.exe=d;wineandroid.drv=d", 1);
    posix_spawn_file_actions_init(&files);
    posix_spawn_file_actions_addopen(&files, 1, logf, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    posix_spawn_file_actions_adddup2(&files, 1, 2);
    err = posix_spawn(&pid, loader, &files, NULL, argv, environ);
    posix_spawn_file_actions_destroy(&files);
    if (err) __android_log_print(ANDROID_LOG_INFO, TAG, "cannot run wineboot: %s", strerror(err));
    else
    {
        while (waitpid(pid, &status, 0) < 0 && errno == EINTR) {}
        __android_log_print(ANDROID_LOG_INFO, TAG, "wineboot finished: 0x%x", status);
    }
    (*env)->ReleaseStringUTFChars(env, root, r);
    (*env)->ReleaseStringUTFChars(env, prefix, p);
    (*env)->ReleaseStringUTFChars(env, tmp, t);
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_wallpaper(JNIEnv *env, jclass cls, jobject pixels, jint w, jint h)
{
    const uint8_t *p = pixels ? (*env)->GetDirectBufferAddress(env, pixels) : NULL;
    if (g_comp) comp_wallpaper(p, w, h);
}

/* effects path: Wine's Vulkan/GL window is this surface instead of the screen (set before start) */
static ANativeWindow *g_game;

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_setGameSurface(JNIEnv *env, jclass cls, jobject surface)
{
    if (g_game) ANativeWindow_release(g_game);
    g_game = surface ? ANativeWindow_fromSurface(env, surface) : NULL;
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_start(JNIEnv *env, jclass cls, jobject surface, jstring root,
                                            jstring prefix, jstring tmp, jstring exe, jint hz, jstring envs, jint scale,
                                            jint screen_w, jint screen_h)
{
    const char *r = (*env)->GetStringUTFChars(env, root, NULL);
    const char *p = (*env)->GetStringUTFChars(env, prefix, NULL);
    const char *t = (*env)->GetStringUTFChars(env, tmp, NULL);
    const char *e = (*env)->GetStringUTFChars(env, exe, NULL);
    char buf[640], logf[640];
    void *ntdll;
    void (*set_surface)(ANativeWindow *, int);
    pthread_t th;
    int display_hz = hz > 1 ? hz : 60;

    snprintf(g_root, sizeof(g_root), "%s", r);
    g_window = ANativeWindow_fromSurface(env, surface);
    {
        /* Wine's screen is the shared framebuffer; the compositor stretches it over the Surface.
         * scale < 100 renders fewer pixels (faster, and the Windows UI looks bigger). */
        int sc = scale < 25 ? 25 : scale > 100 ? 100 : scale;
        int fw = (ANativeWindow_getWidth(g_window) * sc / 100) & ~1, fh = (ANativeWindow_getHeight(g_window) * sc / 100) & ~1;
        char fbenv[96];
        if (screen_w > 0 && screen_h > 0) { fw = screen_w & ~1; fh = screen_h & ~1; }   /* the container's screen size */
        if (fw < 320) fw = 320;
        if (fh < 240) fh = 240;
        if (comp_start(g_window, fw, fh, fbenv, sizeof(fbenv)) == 0)
        {
            g_comp = 1;
            g_fw = fw;
            g_fh = fh;
            setenv("WINEANDROID_FB", fbenv, 1);
            snprintf(fbenv, sizeof(fbenv), "%dx%d@%d", fw, fh, display_hz);
            setenv("WINEANDROID_DISPLAY", fbenv, 1);
            {
                /* programs in other processes have no Surface of their own: they send us their pictures */
                char present[160];
                snprintf(present, sizeof(present), "%s/winehost-present", t);
                if (sc_present_start(present) == 0) setenv("WINEANDROID_PRESENT", present, 1);
                else unsetenv("WINEANDROID_PRESENT");
            }
        }
        else LOG("compositor failed to start");
    }
    snprintf(g_cmd, sizeof(g_cmd), "%s", e);
    {
        /* Desktop mode: explorer's desktop must be exactly the size of Wine's screen, or it asks for a display
         * mode the Android driver does not have (NtUserChangeDisplaySettings returns -2) */
        char *auto_size = strstr(g_cmd, "AUTO");
        if (auto_size && g_fw && g_fh)
        {
            char rest[256], size[32];
            snprintf(rest, sizeof(rest), "%s", auto_size + 4);
            snprintf(size, sizeof(size), "%dx%d", g_fw, g_fh);
            snprintf(auto_size, sizeof(g_cmd) - (size_t)(auto_size - g_cmd), "%s%s", size, rest);
        }
    }
    {
        /* Windows programs expect to start in their own folder: many load their files by relative path */
        char dir[640], *end;
        const char *q = g_cmd;
        int quoted = (*q == '"');
        if (quoted) q++;
        snprintf(dir, sizeof(dir), "%s", q);
        end = quoted ? strchr(dir, '"') : strchr(dir, ' ');
        if (end) *end = 0;
        if (dir[0] == '/' && (end = strrchr(dir, '/')) && end != dir)
        {
            *end = 0;
            if (chdir(dir) == 0) LOG("working folder %s", dir);
            else LOG("cannot enter %s: %s", dir, strerror(errno));
        }
    }

    /* child processes (explorer, services, ...) are exec'd and do not inherit the dlopen()s below:
     * their linker needs the directory to resolve "libfreetype.so" by soname */
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR, g_root); setenv("LD_LIBRARY_PATH", buf, 1);
    setenv("WINEPREFIX", p, 1);
    setenv("HOME", t, 1);
    setenv("TMPDIR", t, 1);                      /* FEX uses a file instead of shm_open */
    snprintf(buf, sizeof(buf), "%s/bin/wineserver", g_root); setenv("WINESERVER", buf, 1);
    snprintf(buf, sizeof(buf), "%s/bin/wine", g_root);       setenv("WINELOADER", buf, 1);
    /* without this __wine_main execv()s wine-preloader and replaces the whole app process */
    setenv("WINELOADERNOEXEC", "1", 1);
    setenv("WINEDEBUG", "err+all,fixme-all", 1);
    setenv("WINEDLLOVERRIDES", "winemenubuilder.exe=d", 1);
    if (envs)
    {
        /* KEY=VALUE lines from the Settings screen: they override everything above */
        const char *s = (*env)->GetStringUTFChars(env, envs, NULL);
        char *copy = strdup(s), *save = NULL, *line;
        for (line = strtok_r(copy, "\n", &save); line; line = strtok_r(NULL, "\n", &save))
        {
            size_t n = strlen(line);
            char *eq;
            if (n && line[n - 1] == '\r') line[n - 1] = 0;
            eq = strchr(line, '=');
            if (eq && eq != line) { *eq = 0; setenv(line, eq + 1, 1); }
        }
        free(copy);
        (*env)->ReleaseStringUTFChars(env, envs, s);
    }
    {
        /* The settings lines above replace LD_LIBRARY_PATH (Zink adds its own folder): child processes
         * still need Wine's own folder in it to find libfreetype.so by soname */
        char want[640], cur[2048];
        const char *old = getenv("LD_LIBRARY_PATH");
        snprintf(want, sizeof(want), "%s/lib/wine/" UNIX_DIR, g_root);
        if (!old || !strstr(old, want))
        {
            snprintf(cur, sizeof(cur), "%s%s%s", want, old && *old ? ":" : "", old ? old : "");
            setenv("LD_LIBRARY_PATH", cur, 1);
        }
    }
    snprintf(logf, sizeof(logf), "%s/wine.log", t);
    FILE *f = fopen(logf, "w"); if (f) fclose(f);
    freopen(logf, "a", stdout); freopen(logf, "a", stderr); setvbuf(stderr, NULL, _IONBF, 0);
    if (getenv("WINEHOST_NOTE")) LOG("%s", getenv("WINEHOST_NOTE"));
    if (getenv("WINEHOST_SETTINGS")) LOG("settings:%s", getenv("WINEHOST_SETTINGS"));
    {
        /* what the x86 translation needs: the loader error c0000135 only says a DLL was not found */
        static const char *chk[] = { "lib/wine/aarch64-windows/libarm64ecfex.dll", "lib/wine/aarch64-unix/libarm64ecfex.so",
                                     "lib/wine/aarch64-windows/libwow64fex.dll", "lib/wine/aarch64-unix/libwow64fex.so", "lib/wine/aarch64-windows/xtajit64.dll" };
        char fp[700];
        unsigned i;
        for (i = 0; i < sizeof(chk) / sizeof(*chk); i++)
        {
            snprintf(fp, sizeof(fp), "%s/%s", g_root, chk[i]);
            LOG("%s: %s", chk[i], access(fp, R_OK) == 0 ? "present" : "MISSING");
        }
        snprintf(fp, sizeof(fp), "%s/drive_c/windows/system32/libarm64ecfex.dll", p);
        LOG("prefix system32/libarm64ecfex.dll: %s", access(fp, R_OK) == 0 ? "present" : "missing");
    }
    /* Zink (desktop OpenGL on Vulkan): Android's linker finds a library's own dependencies only when they are
     * already loaded, so Mesa's pieces next to WINE_EGL_LIBRARY are loaded first, deepest dependency first. They are loaded RTLD_LOCAL: Mesa's own copies of common libraries must not
     * take over the symbols of Wine and FEX */
    {
        const char *egl = getenv("WINE_EGL_LIBRARY");
        if (egl && strchr(egl, '/'))
        {
            char dir[512], so[600];
            DIR *d;
            struct dirent *de;
            snprintf(dir, sizeof(dir), "%s", egl);
            *strrchr(dir, '/') = 0;
            if ((d = opendir(dir)))
            {
                while ((de = readdir(d)))
                    if (!strncmp(de->d_name, "libgallium", 10))
                    {
                        snprintf(so, sizeof(so), "%s/%s", dir, de->d_name);
                        if (!dlopen(so, RTLD_NOW | RTLD_LOCAL)) LOG("%s", dl_why(so));
                    }
                closedir(d);
            }
            snprintf(so, sizeof(so), "%s/libGLESv2_zink.so", dir);
            if (access(so, R_OK) == 0 && !dlopen(so, RTLD_NOW | RTLD_LOCAL)) LOG("%s", dl_why(so));
            if (!dlopen(egl, RTLD_NOW | RTLD_LOCAL)) LOG("%s", dl_why(egl));
            else LOG("Zink loaded from %s", dir);
        }
    }

    /* load ntdll first, then the Android display driver, so its symbols resolve */
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR "/ntdll.so", g_root);
    ntdll = dlopen(buf, RTLD_NOW | RTLD_GLOBAL);
    if (!ntdll) LOG("ntdll.so: %s", dl_why(buf));
    /* Android's linker does not look next to the loading library: DT_NEEDED "win32u.so" of
     * wineandroid.so (and winevulkan.so, ...) is only found if it is already loaded */
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR "/win32u.so", g_root);
    if (!dlopen(buf, RTLD_NOW | RTLD_GLOBAL)) LOG("win32u.so: %s", dl_why(buf));
    /* Wine dlopen()s "libfreetype.so" by soname: it is found only if already loaded (same linker rule) */
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR "/libfreetype.so", g_root);
    if (!dlopen(buf, RTLD_NOW | RTLD_GLOBAL)) LOG("libfreetype.so: %s", dl_why(buf));
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR "/wineandroid.so", g_root);
    g_android = dlopen(buf, RTLD_LAZY | RTLD_GLOBAL);
    if (!g_android) LOG("wineandroid.so: %s", dl_why(buf));
    if (g_android)
    {
        set_surface = p_set_surface = dlsym(g_android, "wine_android_set_surface");
        p_frames = dlsym(g_android, "wine_android_frame_count");
        p_touch = dlsym(g_android, "wine_android_input_touch");
        p_key = dlsym(g_android, "wine_android_input_key");
        p_button = dlsym(g_android, "wine_android_input_button");
        p_text = dlsym(g_android, "wine_android_input_text");
        p_scroll = dlsym(g_android, "wine_android_input_scroll");
        if (dlsym(g_android, "wine_android_input_channel") && open_input_channel())
        {
            p_touch = send_touch;
            p_button = send_button;
            p_key = send_key;
            p_text = send_text;
            p_scroll = send_scroll;
        }
        else LOG("this Winedroid build only takes input in the app's own process: update Winedroid");
        if (set_surface) set_surface(g_game ? g_game : g_window, display_hz);
        else LOG("wine_android_set_surface not found");
    }
    ANativeWindow_release(g_window);   /* the compositor and the driver hold their own references */
    g_window = NULL;
    pthread_create(&th, NULL, wine_thread, NULL);
    pthread_detach(th);

    (*env)->ReleaseStringUTFChars(env, root, r);
    (*env)->ReleaseStringUTFChars(env, prefix, p);
    (*env)->ReleaseStringUTFChars(env, tmp, t);
    (*env)->ReleaseStringUTFChars(env, exe, e);
}

/* a new Surface after the old one was destroyed (null = it is gone: Wine must let go of it) */
JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_setSurface(JNIEnv *env, jclass cls, jobject surface)
{
    ANativeWindow *w = surface ? ANativeWindow_fromSurface(env, surface) : NULL;
    if (g_comp) comp_set_window(w);   /* returns once the compositor let go of the old Surface */
    if (p_set_surface && !g_game) p_set_surface(w, 0);
    if (w) ANativeWindow_release(w);   /* both users took their own reference */
}

/* Wine's screen size (w << 32 | h): touch coordinates must be scaled to it */
JNIEXPORT jlong JNICALL
Java_org_projectyouri_winehost_Native_displaySize(JNIEnv *env, jclass cls)
{
    return ((jlong)g_fw << 32) | (jlong)g_fh;
}

/* 1 while Wine has a text caret (the soft keyboard is wanted), 0 when not, -1 when unknown */
JNIEXPORT jint JNICALL
Java_org_projectyouri_winehost_Native_cursor(JNIEnv *env, jclass cls)
{
    return g_comp ? comp_cursor() : 0;
}

JNIEXPORT jint JNICALL
Java_org_projectyouri_winehost_Native_kbd(JNIEnv *env, jclass cls)
{
    return g_comp ? comp_kbd() : -1;
}

/* frames shown so far, or -1 when this Winedroid build has no counter */
/* 0 = no limit, else the most frames per second shown */
JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_setFpsLimit(JNIEnv *env, jclass cls, jint n)
{
    fps_limit = n > 0 ? n : 0;
}

/* 0 = off, 1 = keep the aspect ratio, 2 = stretch */
JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_setFit(JNIEnv *env, jclass cls, jint mode)
{
    fit_mode = mode < 0 || mode > 2 ? 1 : mode;
}

JNIEXPORT jlong JNICALL
Java_org_projectyouri_winehost_Native_frames(JNIEnv *env, jclass cls)
{
    if (g_comp) return comp_frames();
    return p_frames ? (jlong)p_frames() : -1;
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_touch(JNIEnv *env, jclass cls, jint action, jint id, jfloat x, jfloat y)
{
    /* the game may be drawn scaled (fullscreen fit): back to Wine's own coordinates */
    if (fit_k[0] > 0 && fit_k[1] > 0) { x = (x - fit_o[0]) / fit_k[0]; y = (y - fit_o[1]) / fit_k[1]; }
    g_last_x = x; g_last_y = y;
    if (p_touch) p_touch(action, id, x, y);
}

/* The virtual gamepad: winebus.so is loaded by Wine itself, so it is only looked up (never loaded here) and only once it exists. */
static void (*p_pconn)(int, const char *), (*p_pdisc)(int), (*p_pstate)(int, unsigned, int, int, int, int, int, int);
static int pad_connected;

static int bus_resolve(void)
{
    char buf[1024];
    void *h;
    if (p_pstate) return 1;
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR "/winebus.so", g_root);
    if (!(h = dlopen(buf, RTLD_NOW | RTLD_NOLOAD))) return 0;
    p_pconn = dlsym(h, "wine_android_gamepad_connect");
    p_pdisc = dlsym(h, "wine_android_gamepad_disconnect");
    p_pstate = dlsym(h, "wine_android_gamepad_state");
    return p_pstate != NULL;
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_padState(JNIEnv *env, jclass cls, jint buttons, jint lx, jint ly, jint rx, jint ry, jint lt, jint rt)
{
    if (!pad_connected) {
        if (!bus_resolve()) return;
        if (p_pconn) p_pconn(0, "Youri Gamepad");
        pad_connected = 1;
    }
    p_pstate(0, (unsigned)buttons, lx, ly, rx, ry, lt, rt);
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_padOff(JNIEnv *env, jclass cls)
{
    if (pad_connected && p_pdisc) p_pdisc(0);
    pad_connected = 0;
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_mouseButton(JNIEnv *env, jclass cls, jint button, jint down)
{
    static int logged;
    if (logged < 20)
    {
        logged++;
        LOG("touch gave mouse button %d %s (%s)", button, down ? "down" : "up",
            !p_button ? "no driver" : g_input_fd >= 0 ? "channel" : "direct");
    }
    if (p_button) p_button(button, down, g_last_x, g_last_y);
}

/* Moves the pointer without pressing anything (a button number below zero is a plain move in the driver). */
JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_mouseMove(JNIEnv *env, jclass cls, jfloat x, jfloat y)
{
    g_last_x = x; g_last_y = y;
    if (p_button) p_button(-1, 0, x, y);
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_scroll(JNIEnv *env, jclass cls, jfloat dx, jfloat dy)
{
    if (p_scroll) p_scroll(dx, dy);
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_key(JNIEnv *env, jclass cls, jint code, jint down)
{
    if (p_key) p_key(code, down);
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_text(JNIEnv *env, jclass cls, jint codepoint)
{
    if (p_text) p_text(codepoint);
}
