package com.winlator.cmod.widget;

import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.XKeycode;

/** What the touch and on-screen control views need from whatever displays the game. */
public interface InputTarget {
    boolean isRelativeMouseMovement();
    void setRelativeMouseMovement(boolean relative);
    void setSimulateTouchScreen(boolean simulate);

    void mouseEvent(int flags, int dx, int dy, int wheelDelta);
    void injectPointerMove(int x, int y);
    void injectPointerWarp(int x, int y);
    void injectPointerMoveDelta(int dx, int dy);
    void injectPointerButtonPress(Pointer.Button button);
    void injectPointerButtonRelease(Pointer.Button button);
    boolean isButtonPressed(Pointer.Button button);

    void injectKeyPress(XKeycode key);
    void injectKeyRelease(XKeycode key);

    int screenWidth();
    int screenHeight();
    boolean isIntegerScaling();
    boolean isFullscreen();

    /** Sends the virtual gamepad state when controller is null, otherwise that controller's state. */
    void sendGamepadState(ExternalController controller);
    default void sendGamepadState() { sendGamepadState(null); }
}
