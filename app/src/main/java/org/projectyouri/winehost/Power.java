package org.projectyouri.winehost;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

/** What the whole phone draws from the battery right now (screen, CPU, GPU together). A measurement, not an estimate. */
final class Power {
    private Power() { }

    static boolean charging(Context c) {
        Intent i = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return false;
        int s = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        return s == BatteryManager.BATTERY_STATUS_CHARGING;
    }

    /** Watts, or -1 when the phone does not report current. Some phones report mA instead of the documented µA. */
    static double watts(Context c) {
        BatteryManager bm = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
        if (bm == null) return -1;
        long raw = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        if (raw == Long.MIN_VALUE || raw == 0) return -1;
        double amps = Math.abs((double) raw);
        amps = amps < 20000 ? amps / 1000.0 : amps / 1000000.0;   // mA or µA to A
        Intent i = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int mv = i == null ? 0 : i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
        if (mv <= 0) return -1;
        return amps * mv / 1000.0;
    }

    /** "PWR: 3.4 W (+1.9)": the second number is the draw above what the main screen measured at rest. */
    static String text(Context c) {
        if (charging(c)) return "PWR: charging";
        double w = watts(c);
        if (w < 0) return "PWR: N/A";
        float idle = c.getSharedPreferences("hud", Context.MODE_PRIVATE).getFloat("idle_watts", -1f);
        String s = String.format(java.util.Locale.US, "PWR: %.1f W", w);
        if (idle > 0) s += String.format(java.util.Locale.US, " (%+.1f)", w - idle);
        return s;
    }
}
