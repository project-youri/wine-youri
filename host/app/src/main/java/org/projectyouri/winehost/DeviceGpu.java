package org.projectyouri.winehost;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Build;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** GPU vendor and family read from the device: GL renderer first, Build fields as a fallback. */
final class DeviceGpu {
    private static boolean read;
    private static String renderer = "", vendor = "", family = "";

    static synchronized String renderer() { read(); return renderer; }
    static synchronized String vendor() { read(); return vendor; }
    static synchronized String family() { read(); return family; }

    private static synchronized void read() {
        if (read) return;
        read = true;
        String r = glRenderer();
        if (r == null || r.trim().isEmpty()) r = Build.SOC_MODEL + " " + Build.HARDWARE;
        renderer = r.trim();
        String l = renderer.toLowerCase(Locale.ROOT);
        vendor = vendorOf(l);
        family = familyOf(l);
    }

    private static String glRenderer() {
        EGLDisplay d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (d == EGL14.EGL_NO_DISPLAY) return null;
        int[] ver = new int[2];
        if (!EGL14.eglInitialize(d, ver, 0, ver, 1)) return null;
        int[] ca = {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE};
        EGLConfig[] cfg = new EGLConfig[1];
        int[] n = new int[1];
        if (!EGL14.eglChooseConfig(d, ca, 0, cfg, 0, 1, n, 0) || n[0] < 1) return null;
        int[] xa = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
        EGLContext c = EGL14.eglCreateContext(d, cfg[0], EGL14.EGL_NO_CONTEXT, xa, 0);
        if (c == EGL14.EGL_NO_CONTEXT) return null;
        try {
            int[] sa = {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE};
            EGLSurface s = EGL14.eglCreatePbufferSurface(d, cfg[0], sa, 0);
            if (s == EGL14.EGL_NO_SURFACE) return null;
            try {
                if (!EGL14.eglMakeCurrent(d, s, s, c)) return null;
                return GLES20.glGetString(GLES20.GL_RENDERER);
            } finally {
                EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                EGL14.eglDestroySurface(d, s);
            }
        } finally {
            EGL14.eglDestroyContext(d, c);
        }
    }

    private static String vendorOf(String l) {
        if (l.contains("adreno") || l.contains("qualcomm") || l.contains("freedreno") || l.contains("turnip")) return "qualcomm";
        if (l.contains("mali") || l.contains("panfrost") || l.contains("panvk")) return "arm";
        if (l.contains("xclipse")) return "samsung";
        if (l.contains("powervr")) return "imagination";
        String m = (Build.SOC_MANUFACTURER + " " + Build.MANUFACTURER + " " + Build.HARDWARE).toLowerCase(Locale.ROOT);
        if (m.contains("qualcomm")) return "qualcomm";
        if (m.contains("samsung")) return "samsung";
        if (m.contains("arm") || m.contains("mediatek") || m.contains("mt") || m.contains("google")) return "arm";
        return "";
    }

    private static String familyOf(String l) {
        Matcher a = Pattern.compile("adreno[^0-9]*(\\d)\\d\\d").matcher(l);
        if (a.find()) return "adreno-" + a.group(1) + "xx";
        Matcher m = Pattern.compile("mali[^a-z0-9]*([a-z]\\d+)").matcher(l);
        if (m.find()) return "mali-" + m.group(1);
        Matcher x = Pattern.compile("xclipse[^0-9]*(\\d+)").matcher(l);
        if (x.find()) return "xclipse-" + x.group(1);
        return "";
    }

    private DeviceGpu() { }
}
