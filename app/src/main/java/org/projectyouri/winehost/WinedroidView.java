package org.projectyouri.winehost;

import android.content.Context;

import com.winlator.cmod.widget.VulkanRendererControls;
import com.winlator.cmod.widget.XServerRendererView;

/** The surface Wine draws on. It also carries the renderer settings of the sidebar. */
final class WinedroidView extends XServerRendererView implements VulkanRendererControls {
    private boolean fullscreen;
    private int fpsLimit;
    private String frameGenEngine = "lsfg";

    WinedroidView(Context context) { super(context); }

    @Override public boolean onCheckIsTextEditor() { return true; }

    @Override public android.view.inputmethod.InputConnection onCreateInputConnection(android.view.inputmethod.EditorInfo out) {
        out.inputType = android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        out.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;
        return new android.view.inputmethod.BaseInputConnection(this, false) {
            @Override public boolean commitText(CharSequence text, int newCursor) { type(text); return true; }
            @Override public boolean setComposingText(CharSequence text, int newCursor) { type(text); return true; }
            @Override public boolean deleteSurroundingText(int before, int after) {
                for (int k = 0; k < before; k++) tap(android.view.KeyEvent.KEYCODE_DEL);
                for (int k = 0; k < after; k++) tap(android.view.KeyEvent.KEYCODE_FORWARD_DEL);
                return true;
            }
            @Override public boolean sendKeyEvent(android.view.KeyEvent e) {
                if (e.getRepeatCount() == 0 || e.getAction() == android.view.KeyEvent.ACTION_UP)
                    Native.key(e.getKeyCode(), e.getAction() == android.view.KeyEvent.ACTION_DOWN ? 1 : 0);
                return true;
            }
            private void type(CharSequence text) {
                for (int k = 0; k < text.length(); ) { int cp = Character.codePointAt(text, k); Native.text(cp); k += Character.charCount(cp); }
            }
            private void tap(int code) { Native.key(code, 1); Native.key(code, 0); }
        };
    }

    @Override public void toggleFullscreen() { fullscreen = !fullscreen; Native.setFit(fullscreen ? 2 : 1); }
    @Override public boolean isFullscreen() { return fullscreen; }

    @Override public void setFpsLimit(int fps) { fpsLimit = fps; Native.setFpsLimit(fps); }
    @Override public int getFpsLimit() { return fpsLimit; }

    @Override public void setStretchMode(int mode) { Native.setFit(mode == 0 && !fullscreen ? 1 : 2); }

    // Renderer effects and frame generation have no Winedroid counterpart yet; the sidebar keeps their values.
    @Override public void setFilterMode(int mode) { }
    @Override public void setPostFXMode(int mode) { }
    @Override public void setSharpness(float sharpness) { }
    @Override public void setFrameGenerationEngine(String engine) { frameGenEngine = engine; }
    @Override public String getFrameGenerationEngine() { return frameGenEngine; }
    @Override public void setFrameGenerationConfig(boolean enabled, String cachePath, int multiplier, int targetRate, int flowScalePercent, float refreshRate) { }
    @Override public boolean setFrameGenerationEnabled(boolean enabled) { return false; }
    @Override public void setFrameGenerationSettings(int multiplier, int targetRate, int flowScalePercent) { }
    @Override public int getFrameGenerationMultiplier() { return 2; }
    @Override public int getFrameGenerationTargetRate() { return -1; }
    @Override public int getFrameGenerationFlowScale() { return 70; }
    @Override public boolean isFrameGenerationEnabled() { return false; }
    @Override public boolean isFrameGenerationRequested() { return false; }
    @Override public long getGeneratedFrameCount() { return 0; }
    @Override public void setOnFrameGenerationStateChangedListener(Runnable listener) { }
}
