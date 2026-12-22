package org.projectyouri.winehost;

import android.content.Context;

import com.winlator.cmod.widget.VulkanRendererControls;
import com.winlator.cmod.widget.XServerRendererView;

/** The surface Wine draws on. It also carries the renderer settings of the sidebar. */
final class WinedroidView extends XServerRendererView implements VulkanRendererControls {
    private boolean fullscreen;
    private int fpsLimit;
    /* effects and frame generation: used only when something is switched on at launch,
     * otherwise Wine draws straight on the screen */
    private long fx;
    private boolean started;
    private int filterMode, postFxMode;
    private float sharpness = 0.5f;
    private String frameGenEngine = "lsfg", frameGenCache;
    private boolean frameGenRequested, frameGenRunning;
    private int multiplier = 2, targetRate = -1, flowScale = 70;
    private float refreshRate = 60f;
    private Runnable frameGenListener;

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

    private boolean wantsEffects() { return filterMode >= 2 || postFxMode > 0 || frameGenRequested; }

    /** Called once, before Wine starts. width x height is Wine's screen size. */
    void startEffects(android.view.Surface screen, int width, int height) {
        started = true;
        if (!wantsEffects()) return;
        try {
            fx = FxRenderer.create(screen, width, height);
            if (fx == 0) { say("Effects could not start on this device"); return; }
            android.view.Surface input = FxRenderer.inputSurface(fx);
            if (input == null) { FxRenderer.destroy(fx); fx = 0; say("Effects could not start on this device"); return; }
            Native.setGameSurface(input);
            applyEffects();
            boolean asked = frameGenRequested;
            applyFrameGen();
            if (asked && !frameGenRunning) {
                frameGenRequested = false;
                say("This frame generation engine is not supported here");
                changed();
            }
        } catch (Throwable t) {
            android.util.Log.e("winehost", "effects", t);
            fx = 0;
        }
    }

    /** With the effects path the screen shows our own frames before the game draws anything. */
    boolean effectsActive() { return fx != 0; }
    long effectsInputFrames() { return fx == 0 ? 0 : FxRenderer.inputFrames(fx); }

    void screenCreated(android.view.Surface screen) { if (fx != 0) FxRenderer.attach(fx, screen); }
    void screenChanged(int width, int height) { if (fx != 0) FxRenderer.resize(fx, width, height); }
    void screenDestroyed() { if (fx != 0) FxRenderer.detach(fx); }

    private void say(String text) {
        android.widget.Toast.makeText(getContext(), text, android.widget.Toast.LENGTH_LONG).show();
    }

    /** A setting turned on after a launch without effects needs a relaunch. */
    private void noteRelaunch(boolean wantedBefore) {
        if (started && fx == 0 && !wantedBefore && wantsEffects()) say("Saved. It applies the next time you launch.");
    }

    private void applyEffects() { if (fx != 0) FxRenderer.effects(fx, filterMode, postFxMode, sharpness); }

    private void applyFrameGen() {
        if (fx == 0) return;
        boolean wfg = "wfg".equals(frameGenEngine);
        int target = targetRate == -1 ? Math.round(refreshRate) : targetRate;
        frameGenRunning = FxRenderer.frameGeneration(fx, wfg ? 1 : 0,
                frameGenRequested && (wfg || frameGenCache != null), frameGenCache,
                multiplier, target, flowScale, refreshRate);
    }

    private void changed() { if (frameGenListener != null) post(frameGenListener); }

    @Override public void setFilterMode(int mode) {
        boolean before = wantsEffects(); filterMode = mode; applyEffects(); noteRelaunch(before);
    }
    @Override public void setPostFXMode(int mode) {
        boolean before = wantsEffects(); postFxMode = mode; applyEffects(); noteRelaunch(before);
    }
    @Override public void setSharpness(float value) { sharpness = value; applyEffects(); }

    @Override public void setFrameGenerationEngine(String engine) {
        if (!frameGenRequested) frameGenEngine = "wfg".equals(engine) ? "wfg" : "lsfg";
    }
    @Override public String getFrameGenerationEngine() { return frameGenEngine; }

    @Override public void setFrameGenerationConfig(boolean enabled, String cachePath, int mult, int target, int flow, float hz) {
        frameGenRequested = enabled;
        frameGenCache = cachePath;
        refreshRate = hz >= 1f ? hz : 60f;
        setFrameGenerationSettings(mult, target, flow);
    }

    @Override public boolean setFrameGenerationEnabled(boolean enabled) {
        if (enabled && !"wfg".equals(frameGenEngine) && (frameGenCache == null || !new java.io.File(frameGenCache).isFile())) {
            java.io.File cache = com.winlator.cmod.lsfg.LosslessScaling.resolveCacheFile(getContext(), true);
            if (cache == null) return false;
            frameGenCache = cache.getAbsolutePath();
        }
        boolean before = wantsEffects();
        frameGenRequested = enabled;
        applyFrameGen();
        boolean ok = fx == 0 || !enabled || frameGenRunning;
        if (!ok) frameGenRequested = false;
        noteRelaunch(before);
        changed();
        return ok;
    }

    @Override public void setFrameGenerationSettings(int mult, int target, int flow) {
        multiplier = Math.max(2, Math.min(4, mult));
        targetRate = Math.max(-1, target);
        flowScale = Math.max(25, Math.min(100, flow));
        applyFrameGen();
    }
    @Override public int getFrameGenerationMultiplier() { return multiplier; }
    @Override public int getFrameGenerationTargetRate() { return targetRate; }
    @Override public int getFrameGenerationFlowScale() { return flowScale; }
    /* without the effects path the switch shows what is saved for the next launch */
    @Override public boolean isFrameGenerationEnabled() { return fx == 0 ? frameGenRequested : frameGenRunning; }
    @Override public boolean isFrameGenerationRequested() { return frameGenRequested; }
    @Override public long getGeneratedFrameCount() { return fx == 0 ? 0 : FxRenderer.generatedFrames(fx); }
    @Override public void setOnFrameGenerationStateChangedListener(Runnable listener) { frameGenListener = listener; changed(); }
}
