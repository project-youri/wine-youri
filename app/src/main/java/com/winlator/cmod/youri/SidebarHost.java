package com.winlator.cmod.youri;

/** What the in-game sidebar needs from the running Winedroid screen. */
public interface SidebarHost {
    boolean hudShown();
    void showHud(boolean on);
    boolean hudOpt(String key, boolean def);
    void setHudOpt(String key, boolean value);
    int hudInt(String key, int def);
    void setHudInt(String key, int value);
    void resetHud();
    int fpsLimit();
    void setFpsLimit(int fps);
    boolean dxvkOn();
    void setDxvkOn(boolean on);
    boolean zinkOn();
    void setZinkOn(boolean on);
    boolean autoKeyboard();
    void setAutoKeyboard(boolean on);
    void toggleKeyboard();
    boolean touchControlsShown();
    void showTouchControls(boolean on);
    boolean touchControlsAvailable();
    boolean hapticOn();
    void setHapticOn(boolean on);
    void setOrientationMode(int mode);
    /** Rows of {label, value, state} where state is "active", "warning" or "off". */
    String[][] runtimeRows();
    void exitWine();
}
