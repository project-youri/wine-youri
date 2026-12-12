/* Minimal host for Winedroid: runs Wine's unix loader inside this process and hands it the Surface.
 * See android/HOST_API.md in youri-winedroid. */
#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <android/log.h>
#include <android/native_window_jni.h>

#define TAG "winehost"
#define LOG(...) do { __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__); fprintf(stderr, "winehost: "); fprintf(stderr, __VA_ARGS__); fputc(10, stderr); } while (0)

#if defined(__aarch64__)
# define UNIX_DIR "aarch64-unix"
#else
# define UNIX_DIR "x86_64-unix"
#endif

static char g_root[512], g_exe[512];
static void *g_android;
static void (*p_set_surface)(ANativeWindow *, int);
static void (*p_touch)(int, int, float, float);
static void (*p_key)(int, int);

static void *wine_thread(void *arg)
{
    char path[640], loader[640];
    void *ntdll, *android;
    void (*wine_main)(int, char **);
    char *argv[3];

    snprintf(path, sizeof(path), "%s/lib/wine/" UNIX_DIR "/ntdll.so", g_root);
    if (!(ntdll = dlopen(path, RTLD_NOW | RTLD_GLOBAL))) { LOG("ntdll.so: %s", dlerror()); return NULL; }
    if (!(wine_main = dlsym(ntdll, "__wine_main"))) { LOG("no __wine_main: %s", dlerror()); return NULL; }

    snprintf(loader, sizeof(loader), "%s/bin/wine", g_root);
    argv[0] = loader; argv[1] = g_exe; argv[2] = NULL;
    LOG("starting wine: %s %s", loader, g_exe);
    wine_main(2, argv);   /* does not return: Wine calls exit() */
    return NULL;
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_start(JNIEnv *env, jclass cls, jobject surface, jstring root,
                                            jstring prefix, jstring tmp, jstring exe, jint hz)
{
    const char *r = (*env)->GetStringUTFChars(env, root, NULL);
    const char *p = (*env)->GetStringUTFChars(env, prefix, NULL);
    const char *t = (*env)->GetStringUTFChars(env, tmp, NULL);
    const char *e = (*env)->GetStringUTFChars(env, exe, NULL);
    char buf[640], logf[640];
    void *ntdll;
    void (*set_surface)(ANativeWindow *, int);
    pthread_t th;

    snprintf(g_root, sizeof(g_root), "%s", r);
    snprintf(g_exe, sizeof(g_exe), "%s", e);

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
    setenv("WINEDEBUG", "err+all,fixme-all,warn+androiddrv,trace+androiddrv,+pid", 1);
    setenv("WINEDLLOVERRIDES", "winemenubuilder.exe=d", 1);
    snprintf(logf, sizeof(logf), "%s/wine.log", t);
    FILE *f = fopen(logf, "w"); if (f) fclose(f);
    freopen(logf, "a", stdout); freopen(logf, "a", stderr); setvbuf(stderr, NULL, _IONBF, 0);

    /* load ntdll first, then the Android display driver, so its symbols resolve */
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR "/ntdll.so", g_root);
    ntdll = dlopen(buf, RTLD_NOW | RTLD_GLOBAL);
    /* Android's linker does not look next to the loading library: DT_NEEDED "win32u.so" of
     * wineandroid.so (and winevulkan.so, ...) is only found if it is already loaded */
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR "/win32u.so", g_root);
    if (!dlopen(buf, RTLD_NOW | RTLD_GLOBAL)) LOG("win32u.so: %s", dlerror());
    /* Wine dlopen()s "libfreetype.so" by soname: it is found only if already loaded (same linker rule) */
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR "/libfreetype.so", g_root);
    if (!dlopen(buf, RTLD_NOW | RTLD_GLOBAL)) LOG("libfreetype.so: %s", dlerror());
    snprintf(buf, sizeof(buf), "%s/lib/wine/" UNIX_DIR "/wineandroid.so", g_root);
    g_android = dlopen(buf, RTLD_LAZY | RTLD_GLOBAL);
    if (!ntdll || !g_android) { LOG("dlopen failed: %s", dlerror()); }
    if (g_android)
    {
        set_surface = p_set_surface = dlsym(g_android, "wine_android_set_surface");
        p_touch = dlsym(g_android, "wine_android_input_touch");
        p_key = dlsym(g_android, "wine_android_input_key");
        if (set_surface)
        {
            ANativeWindow *w = ANativeWindow_fromSurface(env, surface);
            set_surface(w, hz);
            /* child processes (explorer, ...) have no Surface: they read the size from here */
            snprintf(buf, sizeof(buf), "%dx%d@%d", ANativeWindow_getWidth(w), ANativeWindow_getHeight(w), hz);
            setenv("WINEANDROID_DISPLAY", buf, 1);
        }
        else LOG("wine_android_set_surface not found");
    }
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
    if (!p_set_surface) return;
    p_set_surface(surface ? ANativeWindow_fromSurface(env, surface) : NULL, 0);
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_touch(JNIEnv *env, jclass cls, jint action, jint id, jfloat x, jfloat y)
{
    if (p_touch) p_touch(action, id, x, y);
}

JNIEXPORT void JNICALL
Java_org_projectyouri_winehost_Native_key(JNIEnv *env, jclass cls, jint code, jint down)
{
    if (p_key) p_key(code, down);
}
