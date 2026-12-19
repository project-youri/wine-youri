package com.winlator.cmod;

import android.app.Activity;
import android.content.Context;

public final class XrActivity {
    private XrActivity() {}
    public static boolean isEnabled(Context context) { return false; }
    public static boolean isSupported() { return false; }
    public static void openIntent(Activity activity, int containerId, String shortcutPath) {}
}
