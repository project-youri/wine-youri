package com.winlator.cmod.winhandler;

import android.content.SharedPreferences;
import android.view.KeyEvent;
import android.view.MotionEvent;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.widget.InputTarget;

import java.util.HashMap;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Sends input and process commands from the game screen to Wine running on Winedroid. */
public class WinHandler {
    public static final byte FLAG_INPUT_TYPE_XINPUT = 0x04;
    public static final byte FLAG_INPUT_TYPE_DINPUT = 0x08;
    public static final byte DEFAULT_INPUT_TYPE = FLAG_INPUT_TYPE_XINPUT;
    public static final int MAX_CONTROLLERS = 4;

    /** What the running Winedroid screen offers to the sidebar and task manager. */
    public interface Backend {
        InputTarget input();
        List<ProcessInfo> processes();
        void killProcess(String name);
        void exec(String command);
        void setAffinity(int pid, int mask);
    }

    private Backend backend;
    private OnGetProcessInfoListener listener;
    private byte inputType = DEFAULT_INPUT_TYPE;
    private boolean xinputDisabled;
    private final boolean[] vibration = new boolean[MAX_CONTROLLERS];
    private final SharedPreferences preferences;
    private final HashMap<Integer, ExternalController> controllers = new HashMap<>();

    public WinHandler(android.content.Context context) {
        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        for (int i = 0; i < MAX_CONTROLLERS; i++) vibration[i] = preferences.getBoolean("vibration_slot_" + i, true);
    }

    public void setBackend(Backend backend) { this.backend = backend; }

    public void start() { }
    public void stop() { }
    public void setFakeInputPath(String path) { }
    public void closeFakeInputWriter() { }
    public void startVibrationListener() { }

    public void exec(String command) {
        if (backend == null || command == null || command.trim().isEmpty()) return;
        backend.exec(command.trim());
    }

    public void execWithDelay(String command, int delaySeconds) {
        if (command == null || command.trim().isEmpty() || delaySeconds < 0) return;
        Executors.newSingleThreadScheduledExecutor().schedule(() -> exec(command), delaySeconds, TimeUnit.SECONDS);
    }

    public void killProcess(final String processName) {
        if (backend != null) backend.killProcess(processName);
    }

    public void listProcesses() {
        final Backend b = backend;
        final OnGetProcessInfoListener l = listener;
        if (b == null || l == null) return;
        Executors.newSingleThreadExecutor().execute(() -> {
            List<ProcessInfo> all = b.processes();
            OnGetProcessInfoListener now = listener;
            if (now == null) return;
            if (all.isEmpty()) { now.onGetProcessInfo(0, 0, null); return; }
            for (int i = 0; i < all.size(); i++) now.onGetProcessInfo(i, all.size(), all.get(i));
        });
    }

    public void setProcessAffinity(final String processName, final int affinityMask) {
        if (backend == null) return;
        for (ProcessInfo p : backend.processes()) if (p.name.equals(processName)) backend.setAffinity(p.pid, affinityMask);
    }

    public void setProcessAffinity(final int pid, final int affinityMask) {
        if (backend != null) backend.setAffinity(pid, affinityMask);
    }

    public void bringToFront(String processName) { }
    public void bringToFront(String processName, long handle) { }

    public void mouseEvent(int flags, int dx, int dy, int wheelDelta) {
        if (backend != null) backend.input().mouseEvent(flags, dx, dy, wheelDelta);
    }

    public void keyboardEvent(byte vkey, int flags) { }

    public OnGetProcessInfoListener getOnGetProcessInfoListener() { return listener; }
    public void setOnGetProcessInfoListener(OnGetProcessInfoListener l) { listener = l; }

    public void sendGamepadState() {
        if (backend != null && !xinputDisabled) backend.input().sendGamepadState(null);
    }

    public void sendGamepadState(ExternalController controller) {
        if (backend != null && !xinputDisabled && controller != null) backend.input().sendGamepadState(controller);
    }

    private ExternalController controller(int deviceId) {
        ExternalController c = controllers.get(deviceId);
        if (c == null) {
            c = ExternalController.getController(deviceId);
            if (c != null) controllers.put(deviceId, c);
        }
        return c;
    }

    public boolean onGenericMotionEvent(MotionEvent event) {
        ExternalController c = controller(event.getDeviceId());
        if (c == null) return false;
        boolean handled = c.updateStateFromMotionEvent(event);
        if (handled) sendGamepadState(c);
        return handled;
    }

    public boolean onKeyEvent(KeyEvent event) {
        if (!ExternalController.isControllerKeyEvent(event)) return false;
        ExternalController c = controller(event.getDeviceId());
        if (c == null || event.getRepeatCount() != 0) return false;
        boolean handled = c.updateStateFromKeyEvent(event);
        if (handled) sendGamepadState(c);
        return handled;
    }

    public int getMaxControllers() { return MAX_CONTROLLERS; }
    public boolean isVibrationEnabledForSlot(int slot) { return slot >= 0 && slot < MAX_CONTROLLERS && vibration[slot]; }
    public void setVibrationEnabledForSlot(int slot, boolean enabled) {
        if (slot < 0 || slot >= MAX_CONTROLLERS) return;
        vibration[slot] = enabled;
        preferences.edit().putBoolean("vibration_slot_" + slot, enabled).apply();
    }

    public void setXInputDisabled(boolean disabled) { xinputDisabled = disabled; }
    public byte getInputType() { return inputType; }
    public void setInputType(byte type) { inputType = type; }
}
