package com.winlator.cmod;

import static com.winlator.cmod.core.AppUtils.showToast;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.graphics.Rect;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.Rational;
import android.util.TypedValue;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.contentdialog.DXVKConfigDialog;
import com.winlator.cmod.contentdialog.DebugDialog;
import com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog;
import com.winlator.cmod.contentdialog.WineD3DConfigDialog;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.AudioOutputSettings;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GameSaveManager;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.OnExtractFileListener;
import com.winlator.cmod.core.PreloaderDialog;
import com.winlator.cmod.core.ProcessHelper;
import com.winlator.cmod.core.StringUtils;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineRegistryEditor;
import com.winlator.cmod.core.WineRequestHandler;
import com.winlator.cmod.core.WineStartMenuCreator;
import com.winlator.cmod.core.WineThemeManager;
import com.winlator.cmod.core.WineUtils;
import com.winlator.cmod.core.WinlatorLogcatLogger;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.inputcontrols.InputControlsManager;
import com.winlator.cmod.lsfg.LosslessScaling;
import com.winlator.cmod.math.Mathf;
import com.winlator.cmod.math.XForm;
import com.winlator.cmod.midi.MidiHandler;
import com.winlator.cmod.midi.MidiManager;
import com.winlator.cmod.widget.FrameRating;
import com.winlator.cmod.widget.SeekBar;
import com.winlator.cmod.widget.WinlatorHUD;
import com.winlator.cmod.widget.XServerRendererView;
import com.winlator.cmod.widget.InputControlsView;
import com.winlator.cmod.widget.LogView;
import com.winlator.cmod.widget.MagnifierView;
import com.winlator.cmod.widget.TouchpadView;
import com.winlator.cmod.widget.VulkanRendererControls;
import com.winlator.cmod.winhandler.MouseEventFlags;
import com.winlator.cmod.winhandler.TaskManagerSidebar;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.ScreenInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import cn.sherlock.com.sun.media.sound.SF2Soundbank;

public class XServerDisplayActivity extends AppCompatActivity {
    protected FrameLayout getDisplayRoot() { return findViewById(R.id.FLXServerDisplay); }
    /** The screen that actually shows the game; subclasses return their Winedroid surface. */
    protected XServerRendererView createRendererView() { return null; }
    protected void onSidebarReady() { }

    /** The engine log file that feeds the Logs section, or null when there is none. */
    protected java.io.File getEngineLogFile() { return null; }

    private volatile boolean logTailRunning;

    /** Live engine log shown on the Logs page of the Task Manager. */
    public final com.winlator.cmod.ui.DebugLogState engineLog = new com.winlator.cmod.ui.DebugLogState();

    private void startLogTail() {
        final java.io.File f = getEngineLogFile();
        if (f == null || logTailRunning) return;
        logTailRunning = true;
        Thread t = new Thread(() -> {
            long pos = 0;
            while (logTailRunning) {
                try {
                    if (f.length() < pos) pos = 0;
                    if (f.length() > pos) {
                        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
                            r.seek(pos);
                            String line;
                            while ((line = r.readLine()) != null) {
                                final String l = line;
                                runOnUiThread(() -> engineLog.append(l));
                            }
                            pos = r.getFilePointer();
                        }
                    }
                    Thread.sleep(500);
                } catch (Throwable e) {
                    try { Thread.sleep(1000); } catch (InterruptedException ie) { return; }
                }
            }
        }, "log-tail");
        t.setDaemon(true);
        t.start();
    }
    protected com.winlator.cmod.widget.InputTarget createInputTarget() { return null; }

    private static final boolean DISABLE_TOUCHSCREEN_AUTO_HIDE = true;
    private static final HashMap<String, Boolean> WINE_XRANDR_SUPPORT_CACHE = new HashMap<>();
    private final AtomicBoolean exiting = new AtomicBoolean(false);
    private final Object startupLock = new Object();
    private boolean launchCancelled;

    public static String NOTIFICATION_CHANNEL_ID = "Winlator";
    public static int NOTIFICATION_ID = -1;
    private XServerRendererView xServerView;
    private InputControlsView inputControlsView;
    private TouchpadView touchpadView;
    private DrawerLayout drawerLayout;
    private ContainerManager containerManager;
    protected Container container;
    private com.winlator.cmod.widget.InputTarget xServer;
    private InputControlsManager inputControlsManager;
    private ImageFs imageFs;
    private FrameRating classicHud = null;
    private WinlatorHUD modernHud = null;
    private boolean graphicsControlsReady;
    private Runnable editInputControlsCallback;
    private Shortcut shortcut;
    private String graphicsDriver = Container.DEFAULT_GRAPHICS_DRIVER;
    private HashMap<String, String> graphicsDriverConfig;
    private String audioDriver = Container.DEFAULT_AUDIO_DRIVER;
    private String emulator = Container.DEFAULT_EMULATOR;
    private String dxwrapper = Container.DEFAULT_DXWRAPPER;
    private KeyValueSet dxwrapperConfig;
    private String startupSelection;
    private WineInfo wineInfo;
    private final EnvVars envVars = new EnvVars();
    private boolean firstTimeBoot = false;
    private SharedPreferences preferences;
    private OnExtractFileListener onExtractFileListener;
    private WinHandler winHandler;
    private TaskManagerSidebar taskManagerSidebar;
    private com.winlator.cmod.ui.ModernSidebarController modernSidebar;
    private WineRequestHandler wineRequestHandler;
    private float globalCursorSpeed = 1.0f;
    private float refreshRate = 60.0f;
    private MagnifierView magnifierView;
    private boolean softStretchEnabled = false;
    private volatile com.winlator.cmod.core.RuntimeBackendProbe.FexMode runtimeFexMode = com.winlator.cmod.core.RuntimeBackendProbe.FexMode.NA;
    private volatile boolean runtimeStatusProbeRunning;
    private volatile boolean runtimeStatusProbeStopped;
    private Thread runtimeStatusProbeThread;
    private DebugDialog debugDialog;
    private WinlatorLogcatLogger winlatorLogcatLogger;
    private String rendererLogPath;
    private KeyValueSet displayxConfig;
    public boolean performanceMode;
    public boolean presentRR;
    public boolean precisePresentation;
    public int textureFilter;
    private short taskAffinityMask = 0;
    private short taskAffinityMaskWoW64 = 0;
    private String wineCpuTopologyValue = "";
    private int frameRatingWindowId = -1;

    private int activeRendererWindowId = -1;
    private String lastRendererName = null;
    private boolean cursorLock;
    private final float[] xform = XForm.getInstance();
    private ContentsManager contentsManager;
    private boolean navigationFocused = false;
    private MidiHandler midiHandler;
    private String midiSoundFont = "";
    private String lc_all = "";
    private String vkbasaltConfig = "";
    protected PreloaderDialog preloaderDialog = null;
    private Runnable configChangedCallback = null;
    private android.os.LocaleList sidebarLocales;
    private boolean isPaused = false;
    private boolean isRelativeMouseMovement = false;
    private boolean isMouseDisabled = false;
    private boolean isCursorHidden = false;
    private boolean simulateTouchScreen = false;

    private SensorManager sensorManager;

    private long startTime;
    private SharedPreferences playtimePrefs;
    private String shortcutName;
    private Handler handler;
    private volatile boolean ownsSteamSessionPause;
    public void markSteamSessionPaused() { ownsSteamSessionPause = true; }
    private Runnable savePlaytimeRunnable;
    private static final long SAVE_INTERVAL_MS = 60000;

    private Handler timeoutHandler = new Handler(Looper.getMainLooper());
    private Runnable hideControlsRunnable;

    private boolean isDarkMode;

    private String screenEffectProfile;

    private EnvVars overrideEnvVars;

    private void createNotifcationChannel() {
        String name = "Winlator";
        String description = com.winlator.cmod.ui.UiStrings.get(com.winlator.cmod.R.string.ui_winlator_xserver_messages);
        int importance = NotificationManager.IMPORTANCE_HIGH;
        NotificationChannel channel = new NotificationChannel(NOTIFICATION_CHANNEL_ID, name, importance);
        channel.setDescription(description);
        NotificationManager notificationManager = getSystemService(NotificationManager.class);
        notificationManager.createNotificationChannel(channel);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (sidebarLocales != null && !sidebarLocales.equals(newConfig.getLocales())) {
            sidebarLocales = newConfig.getLocales();
            com.winlator.cmod.ui.UiStrings.invalidate();
            com.winlator.cmod.ui.SidebarLocalization.refresh(findViewById(R.id.IngameSidebarRoot));
            if (modernSidebar != null) modernSidebar.onLocaleChanged();
        }
        if (configChangedCallback != null) {
            configChangedCallback.run();
            configChangedCallback = null;
        }
    }

    private float pickHighestRefreshRate() {
        android.view.Display display = getWindowManager().getDefaultDisplay();
        android.view.Display.Mode[] modes = display.getSupportedModes();

        float maxRefresh = 0f;

        for (android.view.Display.Mode mode : modes) {
            if (mode.getRefreshRate() > maxRefresh)
                maxRefresh = mode.getRefreshRate();
        }

        Log.d("XServerDisplayActivity", "Picking refresh rate " + maxRefresh);

        return maxRefresh;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppUtils.hideSystemUI(this);
        AppUtils.keepScreenOn(this);

        setContentView(R.layout.xserver_display_activity);
        sidebarLocales = getResources().getConfiguration().getLocales();

        preloaderDialog = new PreloaderDialog(this);
        preferences = PreferenceManager.getDefaultSharedPreferences(this);

        if (preferences.getBoolean("high_refresh_rate_mode", false)) {
            android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
            params.preferredRefreshRate = pickHighestRefreshRate();
            refreshRate = params.preferredRefreshRate;
            getWindow().setAttributes(params);
        } else {
            android.view.Display display = getWindowManager().getDefaultDisplay();
            refreshRate = display.getRefreshRate();
        }

        cursorLock = preferences.getBoolean("cursor_lock", true);

        isDarkMode = preferences.getBoolean("dark_mode", false);

        boolean isOpenWithAndroidBrowser = preferences.getBoolean("open_with_android_browser", false);
        boolean isShareAndroidClipboard = preferences.getBoolean("share_android_clipboard", false);

        boolean xinputDisabledFromShortcut = false;

        startTime = System.currentTimeMillis();

        handler = new Handler(Looper.getMainLooper());
        savePlaytimeRunnable = new Runnable() {
            @Override
            public void run() {
                savePlaytimeData();
                handler.postDelayed(this, SAVE_INTERVAL_MS);
            }
        };
        // onResume owns the single playtime schedule.

        hideControlsRunnable = () -> {
            if (DISABLE_TOUCHSCREEN_AUTO_HIDE) {
                return;
            }

            if (preferences.getBoolean("touchscreen_timeout_enabled", false)
                    && inputControlsView != null
                    && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.GONE);
                Log.d("XServerDisplayActivity", "Touchscreen controls hidden after timeout.");
            }
        };

        contentsManager = new ContentsManager(this);
        contentsManager.syncContents();

        drawerLayout = findViewById(R.id.DrawerLayout);
        drawerLayout.setOnApplyWindowInsetsListener(
                (view, windowInsets) -> windowInsets.replaceSystemWindowInsets(0, 0, 0, 0));
        drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
        drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerSlide(View drawerView, float slideOffset) {
                if (slideOffset > 0f) releasePointerForSidebar();
            }

            @Override
            public void onDrawerOpened(View drawerView) {
                releasePointerForSidebar();
                if (modernSidebar != null) modernSidebar.onOpened(isPaused);
                else openSidebarPanel(activeSidebarItemId, activeSidebarPanelId);
            }

            @Override
            public void onDrawerClosed(View drawerView) {
                if (modernSidebar != null) modernSidebar.onClosed();
                hideAllSidebarPanels();
                restorePointerAfterSidebar();
            }
        });

        boolean enableLogs = preferences.getBoolean("enable_wine_debug", false)
                || preferences.getBoolean("enable_box64_logs", false);
        boolean enableWinlatorLogs = preferences.getBoolean("enable_winlator_logs", false);

        wireSidebarListeners(enableLogs);
        startLogTail();
        modernSidebar = com.winlator.cmod.ui.ModernSidebarHost.attach(this);

        containerManager = new ContainerManager(this);
        int containerId = getIntent().getIntExtra("container_id", 0);
        String shortcutPath = getIntent().getStringExtra("shortcut_path");
        playtimePrefs = getSharedPreferences("playtime_stats", MODE_PRIVATE);
        shortcutName = getIntent().getStringExtra("shortcut_name");
        if (containerId == 0 && shortcutPath != null && !shortcutPath.isEmpty()) {
            containerId = parseContainerIdFromDesktopFile(new File(shortcutPath));
        }
        if (shortcutPath != null && !shortcutPath.isEmpty() && (shortcutName == null || shortcutName.isEmpty())) {
            shortcutName = parseShortcutNameFromDesktopFile(new File(shortcutPath));
        }
        incrementPlayCount();

        container = containerId > 0 ? containerManager.getContainerById(containerId) : null;
        winHandler = new WinHandler(this);
        if (container != null) {
            if (shortcutPath != null && !shortcutPath.isEmpty()) {
                shortcut = new Shortcut(container, new File(shortcutPath));
            }
            if (shortcut == null) Shortcut.preserveContainerGameSettings(container);
            winHandler.setInputType((byte) container.getInputType());
        }
        if (shortcut != null) {
            shortcut.putExtra("lastRunAt", String.valueOf(System.currentTimeMillis()));
            shortcut.saveData();
            String inputType = shortcut.getExtra("inputType");
            if (!inputType.isEmpty()) winHandler.setInputType(Byte.parseByte(inputType));
            winHandler.setXInputDisabled(parseBoolean(shortcut.getExtra("disableXinput", "false")));
            simulateTouchScreen = shortcut.getExtra("simTouchScreen").equals("1");
            isCursorHidden = shortcut.getExtra("hideCursor").equals("1");
            isRelativeMouseMovement = shortcut.getExtra("enableRelativeMouse").equals("1");
            isMouseDisabled = shortcut.getExtra("disableMouse").equals("1");
        }

        inputControlsManager = new InputControlsManager(this);
        String controlsProfile = shortcut != null ? shortcut.getExtra("controlsProfile", "") : "";

        xServer = createInputTarget();
        setupUI();
        setupSidebarInputControls();
        if (controlsProfile.isEmpty()) {
            simulateConfirmInputControlsDialog();
        }
        onSidebarReady();
    }


    private int parseContainerIdFromDesktopFile(File desktopFile) {
        int containerId = 0;
        if (desktopFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(desktopFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("container_id:")) {
                        containerId = Integer.parseInt(line.split(":")[1].trim());
                        break;
                    }
                }
            } catch (IOException | NumberFormatException e) {
                Log.e("XServerDisplayActivity", "Error parsing container_id from .desktop file", e);
            }
        }
        return containerId;
    }

    private boolean parseBoolean(String value) {

        if ("true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value)) {
            return true;
        }

        return false;
    }

    private void handleCapturedPointer(MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_BUTTON_PRESS: {
                int button = event.getActionButton();
                if (button == MotionEvent.BUTTON_PRIMARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.LEFTDOWN, 0, 0, 0);
                    else xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
                } else if (button == MotionEvent.BUTTON_SECONDARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.RIGHTDOWN, 0, 0, 0);
                    else xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
                } else if (button == MotionEvent.BUTTON_TERTIARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.MIDDLEDOWN, 0, 0, 0);
                    else xServer.injectPointerButtonPress(Pointer.Button.BUTTON_MIDDLE);
                }
                break;
            }
            case MotionEvent.ACTION_BUTTON_RELEASE: {
                int button = event.getActionButton();
                if (button == MotionEvent.BUTTON_PRIMARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.LEFTUP, 0, 0, 0);
                    else xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                } else if (button == MotionEvent.BUTTON_SECONDARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.RIGHTUP, 0, 0, 0);
                    else xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                } else if (button == MotionEvent.BUTTON_TERTIARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.MIDDLEUP, 0, 0, 0);
                    else xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_MIDDLE);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_HOVER_MOVE: {
                float[] p = XForm.transformPoint(xform, event.getX(), event.getY());
                int dx = (int) p[0];
                int dy = (int) p[1];
                if (xServer.isRelativeMouseMovement())
                    winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
                else
                    xServer.injectPointerMoveDelta(dx, dy);
                break;
            }
            case MotionEvent.ACTION_SCROLL: {
                float scrollY = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if (scrollY <= -1.0f) {
                    if (xServer.isRelativeMouseMovement()) {
                        winHandler.mouseEvent(MouseEventFlags.WHEEL, 0, 0, (int) scrollY * 270);
                    } else {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                    }
                } else if (scrollY >= 1.0f) {
                    if (xServer.isRelativeMouseMovement()) {
                        winHandler.mouseEvent(MouseEventFlags.WHEEL, 0, 0, (int) scrollY * 270);
                    } else {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                    }
                }
                break;
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            if (editInputControlsCallback != null) {
                editInputControlsCallback.run();
                editInputControlsCallback = null;
            }
        }
    }

    static boolean shouldSuspendGuestOnPause(Shortcut shortcut) {
        return shortcut == null || shortcut.getExtra("steamAppId").isEmpty()
                || !"RealSteam".equals(shortcut.getExtra("steamLaunchMode", "RealSteam"));
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!isInPictureInPictureMode() && xServerView != null) xServerView.onResume();
        startTime = System.currentTimeMillis();
        handler.removeCallbacks(savePlaytimeRunnable);
        handler.postDelayed(savePlaytimeRunnable, SAVE_INTERVAL_MS);
    }


    @Override
    public void onPause() {
        if (taskManagerSidebar != null) taskManagerSidebar.stop();
        super.onPause();
        if (!isInPictureInPictureMode() && xServerView != null) xServerView.onPause();
        savePlaytimeData();
        handler.removeCallbacks(savePlaytimeRunnable);
    }


    private void enterPipMode() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        int w = xServer.screenWidth();
        int h = xServer.screenHeight();
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(w, h));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && xServerView != null) {
            int[] loc = new int[2];
            xServerView.getLocationOnScreen(loc);
            Rect hint = new Rect(loc[0], loc[1],
                    loc[0] + xServerView.getWidth(), loc[1] + xServerView.getHeight());
            builder.setSourceRectHint(hint);
        }
        enterPictureInPictureMode(builder.build());
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode,
            Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (xServerView == null) return;
        xServerView.setPipMode(isInPictureInPictureMode);
        if (!isInPictureInPictureMode) {
            xServerView.post(() -> {
                if (xServerView == null) return;
                int w = xServerView.getWidth();
                int h = xServerView.getHeight();
                if (w > 0 && h > 0) xServerView.onSurfaceChanged(w, h);
            });
        }
    }

    private void savePlaytimeData() {
        long endTime = System.currentTimeMillis();
        long playtime = endTime - startTime;

        if (playtime < 0) {
            playtime = 0;
        }

        SharedPreferences.Editor editor = playtimePrefs.edit();
        String playtimeKey = shortcutName + "_playtime";

        long totalPlaytime = playtimePrefs.getLong(playtimeKey, 0) + playtime;
        editor.putLong(playtimeKey, totalPlaytime);
        editor.apply();

        startTime = System.currentTimeMillis();
    }

    private void incrementPlayCount() {
        SharedPreferences.Editor editor = playtimePrefs.edit();
        String playCountKey = shortcutName + "_play_count";
        int playCount = playtimePrefs.getInt(playCountKey, 0) + 1;
        editor.putInt(playCountKey, playCount);
        editor.apply();
    }

    public void exitSteamLaunchFailure() { exit(); }

    protected void exit() {
        if (!exiting.compareAndSet(false, true)) return;
        saveSidebarGraphicsState();
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID);
        boolean removeLoadingBar = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean("remove_loading_bar_when_booting_games", false);
        if (!removeLoadingBar) preloaderDialog.showOnUiThread(R.string.shutdown);

        savePlaytimeData();
        handler.removeCallbacks(savePlaytimeRunnable);

        if (launchCancelled) {
            new Thread(() -> {
                synchronized (startupLock) { }
                runOnUiThread(this::finishExitAfterSteam);
            }, "CancelGameLaunch").start();
        } else if (shortcut != null && "RealSteam".equals(shortcut.getExtra("steamLaunchMode")) && !shortcut.getExtra("steamAppId").isEmpty()) {
            new Thread(() -> {
                com.winlator.cmod.steam.SteamCloud.awaitShutdown(this, shortcut);
                runOnUiThread(this::finishExitAfterSteam);
            }, "SteamCloudShutdown").start();
        } else finishExitAfterSteam();
    }

    private void finishExitAfterSteam() {
        if (xServerView != null) xServerView.forceCleanup();
        if (midiHandler != null) midiHandler.stop();
        if (winHandler != null) winHandler.stop();
        Executors.newSingleThreadExecutor().execute(() -> {
            if (shortcut != null && GameSaveManager.shouldAutoBackup(this, shortcut)) {
                GameSaveManager.BackupResult saveResult = GameSaveManager.backup(shortcut, true);
                if (saveResult.ok) {
                    Log.i("GameSaveManager", "Auto backup completed: " + saveResult.fileCount + " files");
                } else {
                    Log.w("GameSaveManager", "Auto backup skipped/failed: " + saveResult.error);
                }
            }
            preloaderDialog.closeOnUiThread();
            runOnUiThread(this::stopEngineAndFinish);
        });
    }

    /** Called once saving is done. The Winedroid screen stops Wine here and then finishes. */
    protected void stopEngineAndFinish() {
        finishGameActivity();
    }


    private void finishGameActivity() {
        Uri referrer = getReferrer();
        boolean externalLaunch = referrer != null
                && "android-app".equals(referrer.getScheme())
                && referrer.getHost() != null
                && !getPackageName().equals(referrer.getHost());
        if (isTaskRoot()) {
            finishAndRemoveTask();
        } else if (externalLaunch) {
            // A singleTask launch can reuse a Ludashi task with MainActivity below it.
            moveTaskToBack(true);
            finish();
        } else {
            AppUtils.restartApplication(getApplicationContext());
        }
    }

    @Override
    protected void onDestroy() {
        logTailRunning = false;
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID);
        runtimeStatusProbeStopped = true;
        if (runtimeStatusProbeThread != null) runtimeStatusProbeThread.interrupt();
        if (winlatorLogcatLogger != null) {
            ProcessHelper.removeDebugCallback(winlatorLogcatLogger);
            winlatorLogcatLogger.stop();
            winlatorLogcatLogger = null;
        }
        if (taskManagerSidebar != null) taskManagerSidebar.stop();
        if (ownsSteamSessionPause) {
            ownsSteamSessionPause = false;
            if (shortcut != null && !shortcut.getExtra("steamAppId").isEmpty()) {
                com.winlator.cmod.steam.SteamSocial.closeGuest();
                com.winlator.cmod.steam.SteamAchievements.stop();
            }
            com.winlator.cmod.steam.SteamSession.endGame(getApplicationContext());
        }
        super.onDestroy();
    }

    @Override
    protected void onStop() {
        super.onStop();
        savePlaytimeData();
        handler.removeCallbacks(savePlaytimeRunnable);
    }

    @Override
    public void onBackPressed() {
        if (!drawerLayout.isDrawerOpen(GravityCompat.START)) {
            drawerLayout.openDrawer(GravityCompat.START);
        } else
            drawerLayout.closeDrawers();
    }

    private boolean ownsPrefixLease;
    private void showVibrationDialog() {
        if (winHandler == null)
            return;

        Context context = this;
        int maxControllers = winHandler.getMaxControllers();
        boolean[] checkedItems = new boolean[maxControllers];
        String[] items = new String[maxControllers];

        for (int i = 0; i < maxControllers; i++) {
            items[i] = getString(R.string.vibration_slot, i + 1);
            checkedItems[i] = winHandler.isVibrationEnabledForSlot(i);
        }

        new androidx.appcompat.app.AlertDialog.Builder(context)
                .setTitle(R.string.vibration)
                .setMultiChoiceItems(items, checkedItems, (dialog, which, isChecked) -> {
                    winHandler.setVibrationEnabledForSlot(which, isChecked);
                })
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private boolean isSidebarOpen() {
        return drawerLayout != null
                && (drawerLayout.isDrawerOpen(GravityCompat.START) || drawerLayout.isDrawerVisible(GravityCompat.START));
    }

    private void releasePointerForSidebar() {
        PointerIcon defaultIcon = PointerIcon.getSystemIcon(this, PointerIcon.TYPE_ARROW);
        if (touchpadView != null) {
            touchpadView.releasePointerCapture();
            touchpadView.clearFocus();
            touchpadView.setPointerIcon(defaultIcon);
        }
        if (inputControlsView != null) {
            inputControlsView.setPointerIcon(defaultIcon);
        }
    }

    private void restorePointerAfterSidebar() {
        PointerIcon hiddenIcon = PointerIcon.load(getResources(), R.drawable.hidden_pointer_arrow);
        if (touchpadView != null) {
            touchpadView.setPointerIcon(hiddenIcon);
        }
        if (inputControlsView != null) {
            inputControlsView.setPointerIcon(hiddenIcon);
        }
        if (cursorLock && touchpadView != null && hasWindowFocus() && !isSidebarOpen()) {
            touchpadView.requestFocus();
            touchpadView.requestPointerCapture();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        if (touchpadView == null) return;
        if (isSidebarOpen()) {
            releasePointerForSidebar();
            return;
        }
        if (hasFocus && cursorLock) {
            touchpadView.requestFocus();
            touchpadView.requestPointerCapture();
            touchpadView.postDelayed(() -> {
                if (cursorLock && touchpadView != null && hasWindowFocus() && !touchpadView.hasPointerCapture()
                        && !isSidebarOpen()) {
                    touchpadView.requestFocus();
                    touchpadView.requestPointerCapture();
                }
            }, 100);
        }
        else if (!hasFocus)
            touchpadView.releasePointerCapture();
    }

    private void setupUI() {
        FrameLayout rootView = getDisplayRoot();

        xServerView = createRendererView();
        final XServerRendererView renderer = xServerView;
        renderer.setCursorVisible(false);
        if (supportsVulkanRendererEffects()) {
            VulkanRendererControls vkRenderer = (VulkanRendererControls) renderer;
            vkRenderer.setFilterMode(shortcut != null ? shortcut.getRendererFilterMode()
                    : (container != null ? container.getRendererFilterMode() : 0));

            String containerFrameGen = container != null ? container.getExtra("frameGen", "0") : "0";
            String containerMultiplier = container != null
                    ? container.getExtra("frameGenMultiplier", "2") : "2";
            String containerTargetRate = container != null
                    ? container.getExtra("frameGenTargetRate", "-1") : "-1";
            String containerFlowScale = container != null
                    ? container.getExtra("frameGenFlowScale", "70") : "70";
            boolean frameGenRequested = "1".equals(shortcut != null
                    ? shortcut.getExtra("frameGen", containerFrameGen) : containerFrameGen);
            int frameGenMultiplier = safeParseInt(shortcut != null
                    ? shortcut.getExtra("frameGenMultiplier", containerMultiplier)
                    : containerMultiplier);
            int frameGenTargetRate = safeParseInt(shortcut != null
                    ? shortcut.getExtra("frameGenTargetRate", containerTargetRate)
                    : containerTargetRate);
            int frameGenFlowScale = safeParseInt(shortcut != null
                    ? shortcut.getExtra("frameGenFlowScale", containerFlowScale)
                    : containerFlowScale);
            if (frameGenMultiplier < 2 || frameGenMultiplier > 4) frameGenMultiplier = 2;
            if (frameGenTargetRate < -1) frameGenTargetRate = -1;
            if (frameGenFlowScale < 25 || frameGenFlowScale > 100) frameGenFlowScale = 70;

            String containerEngine = container != null ? container.getExtra("frameGenEngine", "lsfg") : "lsfg";
            String frameGenEngine = shortcut != null
                    ? shortcut.getExtra("frameGenEngine", containerEngine) : containerEngine;
            boolean useWfg = "wfg".equals(frameGenEngine);
            vkRenderer.setFrameGenerationEngine(useWfg ? "wfg" : "lsfg");
            File frameGenCache = frameGenRequested && !useWfg
                    ? LosslessScaling.resolveCacheFile(this, true) : null;
            if (frameGenRequested && !useWfg && frameGenCache == null) {
                Log.w("XServerDisplayActivity",
                        "LSFG requested but Lossless.dll shaders have not been imported");
            }
            float panelRefreshRate = getWindowManager().getDefaultDisplay().getRefreshRate();
            vkRenderer.setFrameGenerationConfig(
                    frameGenRequested && (useWfg || frameGenCache != null),
                    frameGenCache != null ? frameGenCache.getAbsolutePath() : null,
                    frameGenMultiplier, frameGenTargetRate, frameGenFlowScale,
                    panelRefreshRate);
        }

        if (shortcut != null) {
            renderer.setUnviewableWMClasses("explorer.exe");
        }

        rootView.addView(xServerView);

        globalCursorSpeed = preferences.getFloat("cursor_speed", 1.0f);
        touchpadView = new TouchpadView(this, xServer, timeoutHandler, hideControlsRunnable);
        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setMouseEnabled(!isMouseDisabled);
        touchpadView.setFourFingersTapCallback(() -> {
            if (!drawerLayout.isDrawerOpen(GravityCompat.START))
                drawerLayout.openDrawer(GravityCompat.START);
        });

        touchpadView.setOnCapturedPointerListener(cursorLock ? new View.OnCapturedPointerListener() {
            @Override
            public boolean onCapturedPointer(View view, MotionEvent event) {
                handleCapturedPointer(event);
                return true;
            }
        } : null);
        touchpadView.setFocusable(true);
        touchpadView.setFocusableInTouchMode(true);
        rootView.addView(touchpadView);
        touchpadView.requestFocus();

        inputControlsView = new InputControlsView(this, timeoutHandler, hideControlsRunnable);
        inputControlsView
                .setOverlayOpacity(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY));
        inputControlsView.setTouchpadView(touchpadView);
        inputControlsView.setXServer(xServer);
        inputControlsView.setVisibility(View.GONE);
        rootView.addView(inputControlsView);

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);
        if (isTimeoutEnabled) {
            startTouchscreenTimeout();
        }

        if (container != null) {
            int hudMode = getHudMode();

            if (hudMode == 1) {

                classicHud = new FrameRating(this, graphicsDriverConfig);
                classicHud.setVisibility(View.GONE);
                rootView.addView(classicHud);
                renderer.setFrameRating(classicHud);
                classicHud.enableByUser();
            } else if (hudMode == 2) {

                modernHud = new WinlatorHUD(this);
                modernHud.setVisibility(View.GONE);
                rootView.addView(modernHud);
                modernHud.enableByUser();
                renderer.setFrameRating(modernHud);
            }
        }

        String shortcutFullscreenStretched = shortcut != null ? shortcut.getExtra("fullscreenStretched") : null;

        boolean shouldStretch = false;

        if (shortcut != null && shortcutFullscreenStretched != null) {

            shouldStretch = shortcutFullscreenStretched.equals("1");
        } else if (container != null && container.isFullscreenStretched()) {

            shouldStretch = true;
        }

        if (shouldStretch) {

            renderer.toggleFullscreen();
            touchpadView.toggleFullscreen();
        }

        if (shortcut != null) {
            String controlsProfile = shortcut.getExtra("controlsProfile");
            if (!controlsProfile.isEmpty()) {
                ControlsProfile profile = inputControlsManager.getProfile(Integer.parseInt(controlsProfile));
                if (profile != null)
                    showInputControls(profile);
            }

            String simTouchScreen = shortcut.getExtra("simTouchScreen");
            touchpadView.setSimTouchScreen(simTouchScreen.equals("1"));
            if (simulateTouchScreen) {
                renderer.setCursorVisible(false);
            }
        }

        AppUtils.observeSoftKeyboardVisibility(drawerLayout, renderer::setScreenOffsetYRelativeToCursor);

        setupSidebarHudControls();
        setupSidebarGraphicsControls();
    }

    private ActivityResultLauncher<Intent> controlsEditorActivityResultLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (editInputControlsCallback != null) {
                    editInputControlsCallback.run();
                    editInputControlsCallback = null;
                }
            });

    private String parseShortcutNameFromDesktopFile(File desktopFile) {
        String shortcutName = "";
        if (desktopFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(desktopFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("Name=")) {
                        shortcutName = line.split("=")[1].trim();
                        break;
                    }
                }
            } catch (IOException e) {
                Log.e("XServerDisplayActivity", "Error reading shortcut name from .desktop file", e);
            }
        }
        return shortcutName;
    }

    private void setTextColorForDialog(ViewGroup viewGroup, int color) {
        for (int i = 0; i < viewGroup.getChildCount(); i++) {
            View child = viewGroup.getChildAt(i);
            if (child instanceof ViewGroup) {

                setTextColorForDialog((ViewGroup) child, color);
            } else if (child instanceof TextView) {

                ((TextView) child).setTextColor(color);
            }
        }
    }

    private void wireSidebarListeners(boolean enableLogs) {

        View btItemLogs = findViewById(R.id.BTItemLogs);
        if (btItemLogs != null)
            btItemLogs.setVisibility(enableLogs ? View.VISIBLE : View.GONE);

        if (XrActivity.isEnabled(this)) {
            View btItemMagnifier = findViewById(R.id.BTItemMagnifier);
            if (btItemMagnifier != null)
                btItemMagnifier.setVisibility(View.GONE);
        }

        toggleOnClick(R.id.BTItemInput, R.id.LLSubInput);
        toggleOnClick(R.id.BTItemMouse, R.id.LLSubMouse);
        toggleOnClick(R.id.BTItemFPS, R.id.LLSubFPS);
        toggleOnClick(R.id.BTItemGraphics, R.id.LLSubGraphics);
        toggleOnClick(R.id.BTItemScreen, R.id.LLSubScreen);
        openSidebarPanel(R.id.BTItemFPS, R.id.LLSubFPS);

        ViewGroup btItemPause = (ViewGroup) findViewById(R.id.BTItemPause);
        if (btItemPause != null) {
            ImageView pauseIcon = (ImageView) btItemPause.getChildAt(0);
            btItemPause.setOnClickListener(v -> {
                if (isPaused) {
                    ProcessHelper.resumeAllWineProcesses();
                    if (pauseIcon != null) pauseIcon.setImageResource(R.drawable.icon_pause);
                } else {
                    ProcessHelper.pauseAllWineProcesses();
                    if (pauseIcon != null) pauseIcon.setImageResource(R.drawable.icon_play);
                }
                isPaused = !isPaused;
                drawerLayout.closeDrawers();
            });
        }

        View btSubKeyboard = findViewById(R.id.BTSubKeyboard);
        if (btSubKeyboard != null) {
            btSubKeyboard.setOnClickListener(v -> {
                AppUtils.showKeyboard(this);
                drawerLayout.closeDrawers();
            });
        }

        setupSidebarInputControls();

        View btSubVibration = findViewById(R.id.BTSubVibration);
        if (btSubVibration != null) {
            btSubVibration.setOnClickListener(v -> {
                showVibrationDialog();
                drawerLayout.closeDrawers();
            });
        }

        Switch swRelativeMouse = findViewById(R.id.SWRelativeMouse);
        if (swRelativeMouse != null) {
            swRelativeMouse.setChecked(isRelativeMouseMovement);
            swRelativeMouse.setOnCheckedChangeListener((btn, checked) -> {
                isRelativeMouseMovement = checked;
                if (xServer != null)
                    xServer.setRelativeMouseMovement(isRelativeMouseMovement);
            });
        }

        Switch swHideCursor = findViewById(R.id.SWHideCursor);
        if (swHideCursor != null) {
            swHideCursor.setChecked(isCursorHidden);
            swHideCursor.setOnCheckedChangeListener((btn, checked) -> {
                isCursorHidden = checked;
                applyCursorVisibility();
                if (shortcut != null) {
                    shortcut.putExtra("hideCursor", checked ? "1" : null);
                    shortcut.saveData();
                }
            });
        }

        Switch swDisableMouse = findViewById(R.id.SWDisableMouse);
        if (swDisableMouse != null) {
            swDisableMouse.setChecked(isMouseDisabled);
            swDisableMouse.setOnCheckedChangeListener((btn, checked) -> {
                isMouseDisabled = checked;
                if (touchpadView != null)
                    touchpadView.setMouseEnabled(!isMouseDisabled);
            });
        }

        View btItemPipMode = findViewById(R.id.BTItemPipMode);
        if (btItemPipMode != null) {
            btItemPipMode.setOnClickListener(v -> {
                enterPipMode();
                drawerLayout.closeDrawers();
            });
        }

        View btItemToggleFullscreen = findViewById(R.id.BTItemToggleFullscreen);
        if (btItemToggleFullscreen != null) {
            btItemToggleFullscreen.setOnClickListener(v -> {
                if (xServerView != null) {
                    setSidebarDisplayMode(getSidebarDisplayMode() == 0 ? 1 : 0);
                }
                drawerLayout.closeDrawers();
            });
        }

        View btItemMagnifier = findViewById(R.id.BTItemMagnifier);
        if (btItemMagnifier != null) {
            btItemMagnifier.setOnClickListener(v -> {
                if (false) {
                    showToast(this, R.string.magnifier_not_available);
                    drawerLayout.closeDrawers();
                    return;
                }
                if (xServerView != null) {
                    final XServerRendererView renderer = xServerView;
                    if (magnifierView == null) {
                        FrameLayout flContainer = findViewById(R.id.FLXServerDisplay);
                        magnifierView = new MagnifierView(this);
                        magnifierView.setZoomButtonCallback(value -> {
                            renderer.setMagnifierZoom(Mathf.clamp(renderer.getMagnifierZoom() + value, 1.0f, 3.0f));
                            magnifierView.setZoomValue(renderer.getMagnifierZoom());
                        });
                        magnifierView.setZoomValue(renderer.getMagnifierZoom());
                        magnifierView.setHideButtonCallback(() -> {
                            renderer.setMagnifierZoom(1.0f);
                            flContainer.removeView(magnifierView);
                            magnifierView = null;
                        });
                        flContainer.addView(magnifierView);
                    }
                }
                drawerLayout.closeDrawers();
            });
        }

        View btItemSoftStretch = findViewById(R.id.BTItemSoftStretch);
        if (btItemSoftStretch != null) {
            btItemSoftStretch.setOnClickListener(v -> {
                if (isSidebarSoftStretchSupported())
                    setSidebarDisplayMode(softStretchEnabled ? 1 : 2);
                drawerLayout.closeDrawers();
            });
        }

        View btItemTaskManager = findViewById(R.id.BTItemTaskManager);
        if (btItemTaskManager != null) {
            btItemTaskManager.setOnClickListener(v -> {
                openSidebarPanel(R.id.BTItemTaskManager, R.id.LLSubTaskManager);
                View taskPanel = findViewById(R.id.LLSubTaskManager);
                if (taskPanel != null) {
                    if (taskManagerSidebar == null)
                        taskManagerSidebar = new TaskManagerSidebar(this, taskPanel);
                    taskManagerSidebar.start();
                }
            });
        }

        if (btItemLogs != null) {
            btItemLogs.setOnClickListener(v -> {
                if (debugDialog != null)
                    debugDialog.show();
                drawerLayout.closeDrawers();
            });
        }

        View btItemExit = findViewById(R.id.BTItemExit);
        if (btItemExit != null) {
            btItemExit.setOnClickListener(v -> {
                drawerLayout.closeDrawers();
                exit();
            });
        }
    }

    // Read-only diagnostics adapted from squalle0nhart's Ludashi Plus.
    // The bounded probe runs away from the UI thread and stops with the Activity.
    public void cancelSidebarRuntimeStatus() {
        if (runtimeStatusProbeThread != null) runtimeStatusProbeThread.interrupt();
    }

    public void requestSidebarRuntimeStatus() {
        if (runtimeStatusProbeRunning || runtimeStatusProbeStopped || container == null) return;
        runtimeStatusProbeRunning = true;
        final java.io.File root = container.getRootDir();
        runtimeStatusProbeThread = new Thread(() -> {
            try {
                for (int i = 0; i < 15 && !runtimeStatusProbeStopped; i++) {
                    runtimeFexMode = com.winlator.cmod.core.RuntimeBackendProbe.detect(root);
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed() && modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
                    });
                    if (wineInfo == null || !wineInfo.isArm64EC()
                            || !"fexcore".equalsIgnoreCase(emulator)
                            || runtimeFexMode != com.winlator.cmod.core.RuntimeBackendProbe.FexMode.NA) break;
                    Thread.sleep(1000L);
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                runtimeStatusProbeRunning = false;
            }
        }, "runtime-status-probe");
        runtimeStatusProbeThread.setDaemon(true);
        runtimeStatusProbeThread.start();
    }

    public String getActiveRendererName() {
        return xServerView instanceof VulkanRendererControls ? "Vulkan" : "OpenGL";
    }


    public String[][] getSidebarRuntimeStatusRows() {
        boolean displayX = false;
        String renderer = getActiveRendererName();
        Switch upscaler = findViewById(R.id.SWEnableFSR);
        Spinner mode = findViewById(R.id.SPUpscalerMode);
        boolean upscalerAvailable = supportsVulkanRendererEffects();
        boolean upscalerActive = upscalerAvailable && upscaler != null && upscaler.isChecked();
        boolean arm64ec = wineInfo != null && wineInfo.isArm64EC();
        boolean fex = arm64ec && "fexcore".equalsIgnoreCase(emulator);
        String version = container == null ? "" : shortcut != null
                ? shortcut.getExtra("fexcoreVersion", container.getFEXCoreVersion()) : container.getFEXCoreVersion();
        boolean detected = runtimeFexMode != com.winlator.cmod.core.RuntimeBackendProbe.FexMode.NA;
        boolean unixlibs = runtimeFexMode == com.winlator.cmod.core.RuntimeBackendProbe.FexMode.UNIXLIB;
        return new String[][] {
                {getString(R.string.ui_renderer), xServerView == null ? getString(R.string.sidebar_starting) : renderer, xServerView == null ? "off" : "active"},
                {getString(R.string.sidebar_upscaler), !upscalerAvailable ? getString(R.string.sidebar_unavailable) : upscalerActive && mode != null ? getString(R.string.sidebar_1_s_active, mode.getSelectedItem()) : getString(R.string.ui_off), upscalerActive ? "active" : "off"},
                {"FEXCore", !arm64ec ? getString(R.string.sidebar_not_applicable) : !fex ? getString(R.string.sidebar_off_1_s, emulator)
                        : (version == null ? "" : version + " ") + (detected ? getString(R.string.sidebar_active) : getString(R.string.sidebar_not_detected)), fex ? detected ? "active" : "warning" : "off"},
                {"Unixlibs", !fex ? getString(R.string.sidebar_not_applicable) : unixlibs ? getString(R.string.sidebar_active) : detected ? getString(R.string.sidebar_off_dll_mode) : getString(R.string.sidebar_not_detected), unixlibs ? "active" : fex && !detected ? "warning" : "off"}
        };
    }

    public boolean isSidebarFullscreenStretched() {
        return xServerView != null && xServerView.isFullscreen();
    }

    public boolean isSidebarSoftStretchSupported() {
        // The 4.2 Native X11 renderer gained the same controls as Java Vulkan.
        return supportsVulkanRendererEffects();
    }

    public int getSidebarDisplayMode() {
        if (xServerView != null && xServerView.isIntegerScaling()) return 3;
        return softStretchEnabled && isSidebarSoftStretchSupported() ? 2 : isSidebarFullscreenStretched() ? 1 : 0;
    }

    public void setSidebarFullscreenStretched(boolean stretch) {
        setSidebarDisplayMode(stretch ? 1 : 0);
    }

    public void setSidebarDisplayMode(int mode) {
        if (xServerView == null || mode < 0 || mode > 3
                || (mode >= 2 && !isSidebarSoftStretchSupported())) return;
        boolean newSoft = mode == 2;
        boolean wasInteger = xServerView.isIntegerScaling();
        boolean newInteger = mode == 3;
        if (xServerView instanceof VulkanRendererControls)
            ((VulkanRendererControls) xServerView).setStretchMode(newInteger ? 2 : newSoft ? 1 : 0);
        softStretchEnabled = newSoft;
        boolean fullscreen = mode == 1 || mode == 2;
        boolean fullscreenChanged = xServerView.isFullscreen() != fullscreen;
        if (fullscreenChanged) xServerView.toggleFullscreen();
        if ((fullscreenChanged || wasInteger != newInteger) && touchpadView != null)
            touchpadView.toggleFullscreen();
        View softButton = findViewById(R.id.BTItemSoftStretch);
        if (softButton != null) softButton.setSelected(newSoft);
    }

    private int activeSidebarItemId = R.id.BTItemFPS;
    private int activeSidebarPanelId = R.id.LLSubFPS;

    private final int[] sidebarPanelIds = {
        R.id.LLSubInput,
        R.id.LLSubMouse,
        R.id.LLSubFPS,
        R.id.LLSubGraphics,
        R.id.LLSubScreen,
        R.id.LLSubTaskManager
    };

    private final int[] sidebarItemIds = {
        R.id.BTItemInput,
        R.id.BTItemMouse,
        R.id.BTItemFPS,
        R.id.BTItemGraphics,
        R.id.BTItemScreen,
        R.id.BTItemTaskManager
    };

    private void hideAllSidebarPanels() {
        if (taskManagerSidebar != null) taskManagerSidebar.stop();
        for (int panelId : sidebarPanelIds) {
            View panel = findViewById(panelId);
            if (panel != null) panel.setVisibility(View.GONE);
        }
    }

    private void setSidebarActiveItem(int activeId) {
        float density = getResources().getDisplayMetrics().density;
        for (int itemId : sidebarItemIds) {
            View item = findViewById(itemId);
            if (item == null) continue;
            if (itemId == activeId) {
                GradientDrawable background = new GradientDrawable();
                background.setColor(Color.parseColor("#0F2D42"));
                background.setStroke((int) (1.1f * density), Color.parseColor("#0288D1"));
                background.setCornerRadius(density * 15);
                item.setBackground(background);
                item.animate().scaleX(1.025f).scaleY(1.025f).setDuration(105).start();
            } else {
                TypedValue outValue = new TypedValue();
                getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outValue, true);
                item.setBackgroundResource(outValue.resourceId);
                item.animate().scaleX(1.0f).scaleY(1.0f).setDuration(90).start();
            }
        }
    }

    private void openSidebarPanel(int parentId, int subId) {
        hideAllSidebarPanels();
        View sub = findViewById(subId);
        if (sub != null) {
            sub.setVisibility(View.VISIBLE);
            if (modernSidebar != null) {
                // The old sidebar is only a binding tree under Compose. Avoid
                // invisible animations and drawing invalidations on its panels.
                sub.animate().cancel();
                sub.setAlpha(1.0f);
                sub.setTranslationX(0.0f);
            } else {
                float density = getResources().getDisplayMetrics().density;
                sub.setAlpha(0.0f);
                sub.setTranslationX(-8.0f * density);
                sub.animate().alpha(1.0f).translationX(0.0f).setDuration(130).start();
            }
        }
        // This updates hidden old rail buttons; Compose owns its own rail.
        if (modernSidebar == null) setSidebarActiveItem(parentId);
        if (parentId != R.id.BTItemMouse && parentId != R.id.BTItemPause) {
            activeSidebarItemId = parentId;
            activeSidebarPanelId = subId;
        }
    }

    private void toggleOnClick(int parentId, int subId) {
        View parent = findViewById(parentId);
        View sub = findViewById(subId);
        if (parent != null && sub != null) {
            parent.setOnClickListener(v -> openSidebarPanel(parentId, subId));
        }
    }

    private ArrayAdapter<String> createSidebarSpinnerAdapter(String[] items) {
        return createSidebarSpinnerAdapter(items, null);
    }

    private ArrayAdapter<String> createSidebarSpinnerAdapter(String[] items, int[] labels) {
        return new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            @Nullable
            @Override
            public String getItem(int position) {
                return labels != null && labels[position] != 0
                        ? getString(labels[position]) : super.getItem(position);
            }

            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                view.setTextColor(Color.parseColor("#EEF7FF"));
                view.setTextSize(14);
                view.setSingleLine(true);
                return view;
            }

            @Override
            public View getDropDownView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getDropDownView(position, convertView, parent);
                view.setTextColor(Color.parseColor("#EEF7FF"));
                view.setBackgroundColor(Color.parseColor("#0E2231"));
                view.setTextSize(14);
                return view;
            }
        };
    }

    public void refreshSidebarControls() {
        if (modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
    }

    private void setupSidebarHudControls() {
        Switch       swHudMaster     = findViewById(R.id.SWHudMaster);
        Spinner      spHudStyle      = findViewById(R.id.SPHudStyle);
        LinearLayout llHudStyleRow   = findViewById(R.id.LLHudStyleRow);
        LinearLayout llModernOptions = findViewById(R.id.LLModernHudOptions);
        CheckBox     cbFps           = findViewById(R.id.CBHudFps);
        CheckBox     cbGpu           = findViewById(R.id.CBHudGpu);
        CheckBox     cbCpuRam        = findViewById(R.id.CBHudCpuRam);
        CheckBox     cbRam           = findViewById(R.id.CBHudRam);
        CheckBox     cbBattTemp      = findViewById(R.id.CBHudBattTemp);
        CheckBox     cbRenderer      = findViewById(R.id.CBHudRenderer);
        SeekBar      sbScale         = findViewById(R.id.SBHudScale);
        SeekBar      sbAlpha         = findViewById(R.id.SBHudAlpha);
        View         btResetHud      = findViewById(R.id.BTResetHud);

        int currentMode = getHudMode();
        boolean hudOn = currentMode != 0;
        // An off HUD has no selected style yet; the first activation uses Modern.
        boolean isModern = currentMode != 1;

        if (spHudStyle != null) {
            ArrayAdapter<String> styleAdapter = createSidebarSpinnerAdapter(new String[]{"Classic", "Modern"}, new int[]{R.string.ui_classic, R.string.ui_modern});
            styleAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spHudStyle.setAdapter(styleAdapter);
            spHudStyle.setSelection(isModern ? 1 : 0, false);
        }
        if (llHudStyleRow  != null) llHudStyleRow.setVisibility(hudOn ? View.VISIBLE : View.GONE);
        if (llModernOptions != null) llModernOptions.setVisibility(hudOn && isModern ? View.VISIBLE : View.GONE);

        if (modernHud != null) {
            syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
        }
        if (sbScale != null) sbScale.setOnValueChangeListener((sb, v, isFinal) -> {
            if (modernHud != null) modernHud.setHudScale(1f + (v - 50f) / 50f, isFinal);
        });
        if (sbAlpha != null) sbAlpha.setOnValueChangeListener((sb, v, isFinal) -> {
            if (modernHud != null) modernHud.setHudAlpha(v / 100f, isFinal);
        });
        if (btResetHud != null) btResetHud.setOnClickListener(v -> {
            if (swHudMaster != null && swHudMaster.isChecked() && spHudStyle != null && spHudStyle.getSelectedItemPosition() == 1) {
                if (modernHud != null) {
                    modernHud.forceReset();
                    syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
                }
            }
        });

        if (swHudMaster != null) {
            swHudMaster.setChecked(hudOn);
            swHudMaster.setOnCheckedChangeListener((btn, checked) -> {
                int style = resolveSelectedStyle(spHudStyle);
                if (checked) {
                    enableHudLazily(style);
                    if (llHudStyleRow  != null) llHudStyleRow.setVisibility(View.VISIBLE);
                    if (llModernOptions != null)
                        llModernOptions.setVisibility(style == 2 ? View.VISIBLE : View.GONE);
                    if (style == 2 && modernHud != null) {
                        syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
                    }
                    saveHudModeToContainer(style);
                } else {
                    if (classicHud != null) classicHud.disableByUser();
                    if (modernHud  != null) modernHud.disableByUser();
                    if (llHudStyleRow  != null) llHudStyleRow.setVisibility(View.GONE);
                    if (llModernOptions != null) llModernOptions.setVisibility(View.GONE);
                    saveHudModeToContainer(0);
                }
            });
        }

        if (spHudStyle != null) {
            spHudStyle.post(() -> spHudStyle.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                        if (swHudMaster == null || !swHudMaster.isChecked()) return;
                        int newStyle = (pos == 1) ? 2 : 1;
                        if (classicHud != null) classicHud.disableByUser(false);
                        if (modernHud  != null) modernHud.disableByUser(false);
                        enableHudLazily(newStyle);
                        if (llModernOptions != null)
                            llModernOptions.setVisibility(newStyle == 2 ? View.VISIBLE : View.GONE);
                        if (newStyle == 2 && modernHud != null) {
                            syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
                        }
                        saveHudModeToContainer(newStyle);
                    }
                    @Override public void onNothingSelected(AdapterView<?> p) {}
                }
            ));
        }
    }

    private void syncModernHudSidebarUI(CheckBox cbFps, CheckBox cbGpu, CheckBox cbCpuRam,
                                        CheckBox cbRam, CheckBox cbBattTemp,
                                        CheckBox cbRenderer, SeekBar sbScale, SeekBar sbAlpha) {
        if (modernHud == null) return;
        // Detach legacy listeners before reflecting preferences into the controls.
        for (CheckBox box : new CheckBox[]{cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer}) {
            if (box != null) box.setOnCheckedChangeListener(null);
        }
        modernHud.syncCheckboxes(cbFps, cbGpu, cbCpuRam, cbBattTemp, cbRenderer, cbRam);
        bindModernHudCheckboxes(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer);
        if (sbScale != null) sbScale.setValue((modernHud.getHudScale() - 1f) * 50f + 50f);
        if (sbAlpha != null) sbAlpha.setValue(modernHud.getHudAlpha() * 100f);
    }

    private void enableHudLazily(int style) {
        FrameLayout rootView = findViewById(R.id.FLXServerDisplay);
        if (rootView == null || xServerView == null) return;
        final XServerRendererView renderer = xServerView;

        boolean rendererAlreadyActive = (activeRendererWindowId != -1);
        if (style == 2) {
            if (modernHud == null) {
                modernHud = new WinlatorHUD(this);
                modernHud.setVisibility(View.GONE);
                rootView.addView(modernHud);
                if (rendererAlreadyActive) {

                    frameRatingWindowId = activeRendererWindowId;
                    renderer.setFpsWindowId(frameRatingWindowId);

                    final String name = lastRendererName;
                    modernHud.onRendererDetected(name);
                }
            }
            renderer.setFrameRating(modernHud);
            modernHud.enableByUser();
        } else {
            if (classicHud == null) {
                classicHud = new FrameRating(this, graphicsDriverConfig);
                classicHud.setVisibility(View.GONE);
                rootView.addView(classicHud);
                if (rendererAlreadyActive) {
                    frameRatingWindowId = activeRendererWindowId;
                    renderer.setFpsWindowId(frameRatingWindowId);
                    runOnUiThread(() -> classicHud.update());
                }
            }
            renderer.setFrameRating(classicHud);
            classicHud.enableByUser();
        }
    }

    private void bindModernHudCheckboxes(CheckBox cbFps, CheckBox cbGpu, CheckBox cbCpuRam,
            CheckBox cbRam, CheckBox cbBattTemp, CheckBox cbRenderer) {
        if (modernHud == null) return;
        if (cbFps      != null) cbFps.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(0, v));
        if (cbGpu      != null) cbGpu.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(2, v));
        if (cbCpuRam   != null) cbCpuRam.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(3, v));
        if (cbRam      != null) cbRam.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(7, v));
        if (cbBattTemp != null) cbBattTemp.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(4, v));
        if (cbRenderer != null) cbRenderer.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(6, v));
    }

    private int resolveSelectedStyle(Spinner spHudStyle) {
        if (spHudStyle == null) return 2;
        return spHudStyle.getSelectedItemPosition() == 1 ? 2 : 1;
    }

    private void saveHudModeToContainer(int mode) {
        if (container == null) return;
        if (shortcut != null) {
            shortcut.putExtra("hudMode", String.valueOf(mode));
            shortcut.saveData();
        } else {
            container.putExtra("hudMode", String.valueOf(mode));
            container.setShowFPS(mode != 0);
            container.saveData();
        }
    }

    private String getGraphicsPreference(String key) {
        if ("graphicsFilterMode".equals(key) && shortcut != null)
            return String.valueOf(shortcut.getRendererFilterMode());
        String fallback = container != null ? container.getExtra(key) : "";
        return shortcut != null ? shortcut.getExtra(key, fallback) : fallback;
    }

    private void saveSidebarFrameGeneration(boolean enabled) {
        String value = enabled ? "1" : "0";
        if (shortcut != null) {
            shortcut.putExtra("frameGen", value);
            shortcut.saveData();
        } else if (container != null) {
            container.putExtra("frameGen", value);
            container.saveData();
        }
    }

    private void saveSidebarFrameGenerationEngine(String engine, boolean enabled) {
        String value = enabled ? "1" : "0";
        if (shortcut != null) {
            shortcut.putExtra("frameGenEngine", engine);
            shortcut.putExtra("frameGen", value);
            shortcut.saveData();
        } else if (container != null) {
            container.putExtra("frameGenEngine", engine);
            container.putExtra("frameGen", value);
            container.saveData();
        }
    }

    private void awaitSidebarFrameGeneration(VulkanRendererControls renderer,
            java.util.function.Consumer<Boolean> completion) {
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        final long deadline = android.os.SystemClock.uptimeMillis() + 5000L;
        handler.post(new Runnable() {
            @Override public void run() {
                if (isFinishing() || isDestroyed() || xServerView != renderer) return;
                boolean pending = false;
                if (!pending) completion.accept(true);
                else if (android.os.SystemClock.uptimeMillis() >= deadline) completion.accept(false);
                else handler.postDelayed(this, 50L);
            }
        });
    }

    private void switchSidebarFrameGeneration(VulkanRendererControls renderer, String next,
            java.util.function.Consumer<Boolean> completion) {
        final String previous = renderer.getFrameGenerationEngine();
        final boolean wasEnabled = renderer.isFrameGenerationRequested() ||
            renderer.isFrameGenerationEnabled();
        if (next.equals(previous)) {
            completion.accept(true);
            return;
        }
        // An inactive LSFG selection is allowed without shaders, just like the editor.
        if (wasEnabled && "lsfg".equals(next) &&
                LosslessScaling.getStatus(this, true) != LosslessScaling.STATUS_OK) {
            completion.accept(false);
            return;
        }

        // The old engine must be fully disabled before changing its ID. The
        // native X11 worker drains GPU submissions before acknowledging this.
        if (!renderer.setFrameGenerationEnabled(false)) {
            completion.accept(false);
            return;
        }
        awaitSidebarFrameGeneration(renderer, stopped -> {
            if (!stopped || renderer.isFrameGenerationEnabled()) {
                renderer.setFrameGenerationEnabled(false);
                completion.accept(false);
                return;
            }
            renderer.setFrameGenerationEngine(next);
            if (!next.equals(renderer.getFrameGenerationEngine())) {
                if (wasEnabled) renderer.setFrameGenerationEnabled(true);
                completion.accept(false);
                return;
            }
            if (!wasEnabled) {
                completion.accept(true);
                return;
            }
            boolean requested = renderer.setFrameGenerationEnabled(true);
            awaitSidebarFrameGeneration(renderer, applied -> {
                if (requested && applied && renderer.isFrameGenerationEnabled()) {
                    completion.accept(true);
                    return;
                }
                // Roll back only after the failed/new engine has drained.
                renderer.setFrameGenerationEnabled(false);
                awaitSidebarFrameGeneration(renderer, drained -> {
                    if (!drained || renderer.isFrameGenerationEnabled()) {
                        completion.accept(false);
                        return;
                    }
                    renderer.setFrameGenerationEngine(previous);
                    if (previous.equals(renderer.getFrameGenerationEngine()))
                        renderer.setFrameGenerationEnabled(true);
                    awaitSidebarFrameGeneration(renderer, restored -> {
                        if (!restored || !renderer.isFrameGenerationEnabled())
                            renderer.setFrameGenerationEnabled(false);
                        completion.accept(false);
                    });
                });
            });
        });
    }

    private void saveSidebarFrameGenerationSettings(int multiplier, int targetRate, int flowScale) {
        String[][] values = {
            {"frameGenMultiplier", String.valueOf(multiplier)},
            {"frameGenTargetRate", String.valueOf(targetRate)},
            {"frameGenFlowScale", String.valueOf(flowScale)}
        };
        if (shortcut != null) {
            for (String[] value : values) shortcut.putExtra(value[0], value[1]);
            shortcut.saveData();
        } else if (container != null) {
            for (String[] value : values) container.putExtra(value[0], value[1]);
            container.saveData();
        }
    }

    private void putActiveGameExtra(String key, String value) {
        if (shortcut != null) shortcut.putExtra(key, value);
        else if (container != null) container.putExtra(key, value);
    }

    private void saveSidebarGraphicsState() {
        if (!graphicsControlsReady || container == null) return;
        Switch enabled = findViewById(R.id.SWEnableFSR);
        Spinner upscaler = findViewById(R.id.SPUpscalerMode);
        Spinner postFx = findViewById(R.id.SPPostFXMode);
        Spinner fps = findViewById(R.id.SPNativeFPS);
        SeekBar sharpness = findViewById(R.id.SBSharpness);
        if (enabled == null || upscaler == null || postFx == null || sharpness == null) return;
        String[][] values = {
            {"graphicsFilterMode", enabled.isChecked()
                ? String.valueOf(Math.max(0, upscaler.getSelectedItemPosition()) + 2) : "0"},
            {"graphicsPostFXMode", String.valueOf(Math.max(0, postFx.getSelectedItemPosition()))},
            {"graphicsSharpness", String.valueOf(sharpness.getValue())},
            {"graphicsColorMode", "0"}
        };
        // The modern FPS control owns nativeFpsLimit. Its replacement spinner
        // is absent, so do not create an "Off" override of the container preset.
        if (fps != null) {
            String preset = String.valueOf(Math.max(0, fps.getSelectedItemPosition()));
            if (shortcut != null) shortcut.putExtra("graphicsFpsPreset", preset);
            else container.putExtra("graphicsFpsPreset", preset);
        }
        for (String[] value : values) {
            if (shortcut != null) shortcut.putExtra(value[0], value[1]);
            else container.putExtra(value[0], value[1]);
        }
        if (shortcut != null) shortcut.saveData();
        else container.saveData();
    }

    private boolean supportsVulkanRendererEffects() {
        return xServerView instanceof VulkanRendererControls;
    }


    private void setupSidebarGraphicsControls() {
        final boolean isVulkanRenderer = supportsVulkanRendererEffects();

        View reshadePanel = findViewById(R.id.LLSubReshade);
        View postFxDivider = findViewById(R.id.VPostFXDivider);
        View postFxOptions = findViewById(R.id.LLPostFXOptions);

        if (reshadePanel != null) {
            reshadePanel.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        }
        if (postFxDivider != null) {
            postFxDivider.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        }
        if (postFxOptions != null) {
            postFxOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        }

        final XServerRendererView renderer = xServerView;
        final VulkanRendererControls vkRenderer = renderer instanceof VulkanRendererControls ? (VulkanRendererControls) renderer : null;
        final XServerRendererView nativeRenderer = null;

        Spinner spNativeFPS        = findViewById(R.id.SPNativeFPS);
        View    llStandardOptions  = findViewById(R.id.LLStandardOptions);
        Switch  swEnableFSR        = findViewById(R.id.SWEnableFSR);
        Spinner spUpscalerMode     = findViewById(R.id.SPUpscalerMode);
        View    lblSharpnessHeader = findViewById(R.id.LBLSharpnessHeader);
        SeekBar sbSharpness        = findViewById(R.id.SBSharpness);
        Spinner spPostFXMode       = findViewById(R.id.SPPostFXMode);
        Spinner spColorMode        = findViewById(R.id.SPColorMode);
        View    btSaveGraphicsPreset = findViewById(R.id.BTSaveGraphicsPreset);
        View    llFrameGenOptions  = findViewById(R.id.LLFrameGenOptions);
        Switch  swEnableFrameGen   = findViewById(R.id.SWEnableFrameGen);
        Spinner spFrameGenEngine = findViewById(R.id.SPFrameGenEngine);
        final boolean[] switchingFrameGen = {false};
        if (swEnableFrameGen != null && vkRenderer != null) {
            swEnableFrameGen.setTag(null);
            swEnableFrameGen.setText("wfg".equals(vkRenderer.getFrameGenerationEngine())
                ? "WFG Frame Generation" : getString(R.string.sidebar_lsfg_frame_generation));
        }
        View    llFrameGenSettings = findViewById(R.id.LLFrameGenSettings);
        View    llFrameGenMultiplierSettings = findViewById(R.id.LLFrameGenMultiplierSettings);
        Spinner spFrameGenMode = findViewById(R.id.SPFrameGenMode);
        Spinner spFrameGenMultiplier = findViewById(R.id.SPFrameGenMultiplier);
        Spinner spFrameGenQuality = findViewById(R.id.SPFrameGenQuality);

        if (llFrameGenOptions != null)
            llFrameGenOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        if (spColorMode    != null) spColorMode.setVisibility(View.GONE);
        if (llStandardOptions != null) llStandardOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        if (btSaveGraphicsPreset != null) btSaveGraphicsPreset.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        if (nativeRenderer != null) {
            if (swEnableFSR        != null) swEnableFSR.setVisibility(View.GONE);
            if (spUpscalerMode     != null) spUpscalerMode.setVisibility(View.GONE);
            if (lblSharpnessHeader != null) lblSharpnessHeader.setVisibility(View.GONE);
            if (sbSharpness        != null) sbSharpness.setVisibility(View.GONE);
            if (spPostFXMode       != null) spPostFXMode.setVisibility(View.GONE);
        }

        final int[]    fpsValues = {0, 30, 60, 90, 120};
        final String[] fpsLabels = {getString(R.string.ui_off), "30 FPS", "60 FPS", "90 FPS", "120 FPS"};
        final int[] frameGenTargetValues = {-1, 0, 60, 90, 120, 144, 165};
        final String[] frameGenModeLabels = {
            getString(R.string.sidebar_automatic_display), getString(R.string.ui_fixed_multiplier), getString(R.string.sidebar_adaptive_1_d_fps, 60),
            getString(R.string.sidebar_adaptive_1_d_fps, 90), getString(R.string.sidebar_adaptive_1_d_fps, 120), getString(R.string.sidebar_adaptive_1_d_fps, 144),
            getString(R.string.sidebar_adaptive_1_d_fps, 165)
        };
        final int[] frameGenMultiplierValues = {2, 3, 4};
        final String[] frameGenMultiplierLabels = {"2x", "3x", "4x"};
        final int[] frameGenQualityValues = {40, 50, 70, 100};
        final String[] frameGenQualityLabels = {
            getString(R.string.ui_ultra_performance), getString(R.string.performance), getString(R.string.profile_balanced), getString(R.string.ui_quality)
        };

        if (spNativeFPS != null) {
            ArrayAdapter<String> a = createSidebarSpinnerAdapter(fpsLabels, new int[]{R.string.ui_off, 0, 0, 0, 0});
            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spNativeFPS.setAdapter(a);
            String savedFps = getGraphicsPreference("graphicsFpsPreset");
            int savedFpsPos = safeParseInt(savedFps);
            if (savedFpsPos < 0 || savedFpsPos >= fpsLabels.length) savedFpsPos = 0;
            spNativeFPS.setSelection(savedFpsPos);
            int initialFpsLimit = savedFpsPos < fpsValues.length ? fpsValues[savedFpsPos] : 0;
            if (vkRenderer != null) vkRenderer.setFpsLimit(initialFpsLimit);
            if (nativeRenderer != null) nativeRenderer.setFpsLimit(initialFpsLimit);
            spNativeFPS.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    if (llStandardOptions != null) llStandardOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
                    if (llFrameGenOptions != null)
                        llFrameGenOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
                    int fpsLimit = pos < fpsValues.length ? fpsValues[pos] : 0;
                    if (vkRenderer != null) vkRenderer.setFpsLimit(fpsLimit);
                    if (nativeRenderer != null) nativeRenderer.setFpsLimit(fpsLimit);
                    saveSidebarGraphicsState();
                    if (!isVulkanRenderer && container != null) {
                        if (shortcut != null) {
                            shortcut.putExtra("graphicsFpsPreset", String.valueOf(pos)); shortcut.saveData();
                        } else {
                            container.putExtra("graphicsFpsPreset", String.valueOf(pos)); container.saveData();
                        }
                    }
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }

        if (btSaveGraphicsPreset != null) {
            btSaveGraphicsPreset.setOnClickListener(v -> {
                if (container == null) return;
                putActiveGameExtra("graphicsFpsPreset",
                    String.valueOf(spNativeFPS != null ? spNativeFPS.getSelectedItemPosition() : 0));
                if (vkRenderer != null) {
                    putActiveGameExtra("graphicsFilterMode",
                        String.valueOf(swEnableFSR != null && swEnableFSR.isChecked()
                            ? (spUpscalerMode != null ? spUpscalerMode.getSelectedItemPosition() + 2 : 2) : 0));
                    putActiveGameExtra("graphicsSharpness",
                        String.valueOf(sbSharpness != null ? sbSharpness.getValue() : 50f));
                    putActiveGameExtra("graphicsPostFXMode",
                        String.valueOf(spPostFXMode != null ? spPostFXMode.getSelectedItemPosition() : 0));
                    putActiveGameExtra("graphicsColorMode", "0");
                    int modePos = spFrameGenMode != null
                        ? spFrameGenMode.getSelectedItemPosition() : 1;
                    int multiplierPos = spFrameGenMultiplier != null
                        ? spFrameGenMultiplier.getSelectedItemPosition() : 0;
                    int qualityPos = spFrameGenQuality != null
                        ? spFrameGenQuality.getSelectedItemPosition() : 2;
                    modePos = Math.max(0, Math.min(frameGenTargetValues.length - 1, modePos));
                    multiplierPos = Math.max(0,
                        Math.min(frameGenMultiplierValues.length - 1, multiplierPos));
                    qualityPos = Math.max(0,
                        Math.min(frameGenQualityValues.length - 1, qualityPos));
                    String frameGenEnabledValue =
                        vkRenderer.isFrameGenerationRequested() ? "1" : "0";
                    String frameGenMultiplierValue =
                        String.valueOf(frameGenMultiplierValues[multiplierPos]);
                    String frameGenTargetValue =
                        String.valueOf(frameGenTargetValues[modePos]);
                    String frameGenQualityValue =
                        String.valueOf(frameGenQualityValues[qualityPos]);
                    putActiveGameExtra("frameGen", frameGenEnabledValue);
                    putActiveGameExtra("frameGenEngine", vkRenderer.getFrameGenerationEngine());
                    putActiveGameExtra("frameGenMultiplier", frameGenMultiplierValue);
                    putActiveGameExtra("frameGenTargetRate", frameGenTargetValue);
                    putActiveGameExtra("frameGenFlowScale", frameGenQualityValue);
                }
                if (shortcut != null) shortcut.saveData();
                else container.saveData();
                Toast.makeText(this, getString(R.string.sidebar_preset_saved), Toast.LENGTH_SHORT).show();
            });
        }

        if (vkRenderer == null || !isVulkanRenderer) return;

        if (spFrameGenMode != null) {
            ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(frameGenModeLabels, new int[]{R.string.sidebar_automatic_display, R.string.ui_fixed_multiplier, R.string.sidebar_adaptive_60_fps, R.string.sidebar_adaptive_90_fps, R.string.sidebar_adaptive_120_fps, R.string.sidebar_adaptive_144_fps, R.string.sidebar_adaptive_165_fps});
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spFrameGenMode.setAdapter(adapter);
            int selected = 1;
            int targetRate = vkRenderer.getFrameGenerationTargetRate();
            for (int i = 0; i < frameGenTargetValues.length; i++) {
                if (frameGenTargetValues[i] == targetRate) {
                    selected = i;
                    break;
                }
            }
            spFrameGenMode.setSelection(selected, false);
        }
        if (spFrameGenMultiplier != null) {
            ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(frameGenMultiplierLabels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spFrameGenMultiplier.setAdapter(adapter);
            int multiplier = Math.max(2, Math.min(4,
                vkRenderer.getFrameGenerationMultiplier()));
            spFrameGenMultiplier.setSelection(multiplier - 2, false);
        }
        if (spFrameGenQuality != null) {
            ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(frameGenQualityLabels, new int[]{R.string.ui_ultra_performance, R.string.performance, R.string.profile_balanced, R.string.ui_quality});
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spFrameGenQuality.setAdapter(adapter);
            int flowScale = vkRenderer.getFrameGenerationFlowScale();
            int selected = 2;
            int smallestDistance = Integer.MAX_VALUE;
            for (int i = 0; i < frameGenQualityValues.length; i++) {
                int distance = Math.abs(frameGenQualityValues[i] - flowScale);
                if (distance < smallestDistance) {
                    selected = i;
                    smallestDistance = distance;
                }
            }
            spFrameGenQuality.setSelection(selected, false);
        }

        Runnable updateFrameGenVisibility = () -> {
            boolean enabled = swEnableFrameGen != null && swEnableFrameGen.isChecked();
            if (llFrameGenSettings != null)
                llFrameGenSettings.setVisibility(enabled ? View.VISIBLE : View.GONE);
            int modePos = spFrameGenMode != null
                ? spFrameGenMode.getSelectedItemPosition() : 1;
            boolean fixedMultiplier = modePos >= 0 &&
                frameGenTargetValues[Math.min(modePos, frameGenTargetValues.length - 1)] == 0;
            if (llFrameGenMultiplierSettings != null)
                llFrameGenMultiplierSettings.setVisibility(
                    enabled && fixedMultiplier ? View.VISIBLE : View.GONE);
        };
        Runnable applyFrameGenSettings = () -> {
            if (switchingFrameGen[0] || swEnableFrameGen == null || !swEnableFrameGen.isChecked()) return;
            int modePos = spFrameGenMode != null
                ? spFrameGenMode.getSelectedItemPosition() : 1;
            int multiplierPos = spFrameGenMultiplier != null
                ? spFrameGenMultiplier.getSelectedItemPosition() : 0;
            int qualityPos = spFrameGenQuality != null
                ? spFrameGenQuality.getSelectedItemPosition() : 2;
            modePos = Math.max(0, Math.min(frameGenTargetValues.length - 1, modePos));
            multiplierPos = Math.max(0,
                Math.min(frameGenMultiplierValues.length - 1, multiplierPos));
            qualityPos = Math.max(0,
                Math.min(frameGenQualityValues.length - 1, qualityPos));
            vkRenderer.setFrameGenerationSettings(
                frameGenMultiplierValues[multiplierPos], frameGenTargetValues[modePos],
                frameGenQualityValues[qualityPos]);
        };

        // Opening the sidebar must not overwrite inherited or saved preferences.
        final int[] previousFrameGenSelections = {
            spFrameGenMode != null ? spFrameGenMode.getSelectedItemPosition() : -1,
            spFrameGenMultiplier != null ? spFrameGenMultiplier.getSelectedItemPosition() : -1,
            spFrameGenQuality != null ? spFrameGenQuality.getSelectedItemPosition() : -1
        };
        Runnable onFrameGenSelectionChanged = () -> {
            int mode = spFrameGenMode != null ? spFrameGenMode.getSelectedItemPosition() : -1;
            int multiplier = spFrameGenMultiplier != null ? spFrameGenMultiplier.getSelectedItemPosition() : -1;
            int quality = spFrameGenQuality != null ? spFrameGenQuality.getSelectedItemPosition() : -1;
            if (mode == previousFrameGenSelections[0] &&
                multiplier == previousFrameGenSelections[1] &&
                quality == previousFrameGenSelections[2]) return;
            previousFrameGenSelections[0] = mode;
            previousFrameGenSelections[1] = multiplier;
            previousFrameGenSelections[2] = quality;
            if (swEnableFrameGen != null && swEnableFrameGen.isChecked()) {
                applyFrameGenSettings.run();
                saveSidebarFrameGenerationSettings(
                    vkRenderer.getFrameGenerationMultiplier(),
                    vkRenderer.getFrameGenerationTargetRate(),
                    vkRenderer.getFrameGenerationFlowScale());
            }
        };

        if (spFrameGenMode != null) {
            spFrameGenMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    updateFrameGenVisibility.run();
                    onFrameGenSelectionChanged.run();
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }
        AdapterView.OnItemSelectedListener applyFrameGenSelection =
            new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    onFrameGenSelectionChanged.run();
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            };
        if (spFrameGenMultiplier != null)
            spFrameGenMultiplier.setOnItemSelectedListener(applyFrameGenSelection);
        if (spFrameGenQuality != null)
            spFrameGenQuality.setOnItemSelectedListener(applyFrameGenSelection);

        if (swEnableFrameGen != null) {
            final boolean[] updatingFrameGenSwitch = {false};
            swEnableFrameGen.setOnCheckedChangeListener((button, checked) -> {
                if (updatingFrameGenSwitch[0] || switchingFrameGen[0]) return;
                if (checked && !"wfg".equals(vkRenderer.getFrameGenerationEngine()) && LosslessScaling.getStatus(this, true) !=
                        LosslessScaling.STATUS_OK) {
                    updatingFrameGenSwitch[0] = true;
                    swEnableFrameGen.setChecked(false);
                    updatingFrameGenSwitch[0] = false;
                    updateFrameGenVisibility.run();
                    Toast.makeText(this,
                        "Import a valid Lossless.dll in the container settings first.",
                        Toast.LENGTH_LONG).show();
                    return;
                }
                if (!vkRenderer.setFrameGenerationEnabled(checked)) {
                    updatingFrameGenSwitch[0] = true;
                    swEnableFrameGen.setChecked(false);
                    updatingFrameGenSwitch[0] = false;
                    updateFrameGenVisibility.run();
                    Toast.makeText(this,
                        "Frame generation could not be enabled with the current Vulkan driver or surface.",
                        Toast.LENGTH_LONG).show();
                    return;
                }
                updateFrameGenVisibility.run();
                if (checked) applyFrameGenSettings.run();
                saveSidebarFrameGeneration(checked);
                Log.i("XServerDisplayActivity",
                    vkRenderer.getFrameGenerationEngine() + " runtime toggle: " + (checked ? "enabled" : "disabled"));
            });
            vkRenderer.setOnFrameGenerationStateChangedListener(() -> {
                if (switchingFrameGen[0]) return;
                updatingFrameGenSwitch[0] = true;
                swEnableFrameGen.setChecked(vkRenderer.isFrameGenerationRequested());
                updatingFrameGenSwitch[0] = false;
                updateFrameGenVisibility.run();
                if (modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
            });
            updatingFrameGenSwitch[0] = true;
            swEnableFrameGen.setChecked(vkRenderer.isFrameGenerationRequested());
            updatingFrameGenSwitch[0] = false;

            if (spFrameGenEngine != null) {
                ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(new String[]{"LSFG", "WFG"});
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                spFrameGenEngine.setAdapter(adapter);
                spFrameGenEngine.setSelection("wfg".equals(vkRenderer.getFrameGenerationEngine()) ? 1 : 0, false);
                spFrameGenEngine.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                        if (switchingFrameGen[0]) return;
                        String next = pos == 1 ? "wfg" : "lsfg";
                        if (next.equals(vkRenderer.getFrameGenerationEngine())) return;
                        if (vkRenderer.isFrameGenerationRequested() && "lsfg".equals(next) &&
                                LosslessScaling.getStatus(XServerDisplayActivity.this, true) != LosslessScaling.STATUS_OK) {
                            spFrameGenEngine.setSelection(1, false);
                            Toast.makeText(XServerDisplayActivity.this,
                                "Import a valid Lossless.dll in the container settings first.",
                                Toast.LENGTH_LONG).show();
                            return;
                        }
                        switchingFrameGen[0] = true;
                        View[] controls = {spFrameGenEngine, swEnableFrameGen, spFrameGenMode,
                            spFrameGenMultiplier, spFrameGenQuality, btSaveGraphicsPreset};
                        for (View control : controls) if (control != null) control.setEnabled(false);
                        switchSidebarFrameGeneration(vkRenderer, next, success -> {
                            String selected = vkRenderer.getFrameGenerationEngine();
                            boolean requested = vkRenderer.isFrameGenerationRequested();
                            updatingFrameGenSwitch[0] = true;
                            spFrameGenEngine.setSelection("wfg".equals(selected) ? 1 : 0, false);
                            swEnableFrameGen.setText("wfg".equals(selected)
                                ? "WFG Frame Generation" : getString(R.string.sidebar_lsfg_frame_generation));
                            swEnableFrameGen.setChecked(requested);
                            updatingFrameGenSwitch[0] = false;
                            switchingFrameGen[0] = false;
                            for (View control : controls) if (control != null) control.setEnabled(true);
                            updateFrameGenVisibility.run();
                            saveSidebarFrameGenerationEngine(selected, requested);
                            if (modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
                            if (!success) Toast.makeText(XServerDisplayActivity.this,
                                R.string.sidebar_frame_generation_switch_failed, Toast.LENGTH_LONG).show();
                        });
                    }
                    @Override public void onNothingSelected(AdapterView<?> p) {}
                });
            }
        }
        updateFrameGenVisibility.run();

        final int baseFilterMode = Math.min(1, shortcut != null ? shortcut.getRendererFilterMode()
                : container != null ? container.getRendererFilterMode() : 0);
        String savedFilter = getGraphicsPreference("graphicsFilterMode");
        int initialFilter = savedFilter.isEmpty()
                ? (shortcut != null ? shortcut.getRendererFilterMode()
                    : container != null ? container.getRendererFilterMode() : 0)
                : safeParseInt(savedFilter);
        boolean fsrOn = initialFilter >= 2 && initialFilter <= 5;
        final String[] upscalerLabels = {"SGSR", "FSR", "Lanczos 2", getString(R.string.ui_color_boost)};
        if (spUpscalerMode != null) {
            ArrayAdapter<String> a = createSidebarSpinnerAdapter(upscalerLabels, new int[]{0, 0, 0, R.string.ui_color_boost});
            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spUpscalerMode.setAdapter(a);
            spUpscalerMode.setSelection(fsrOn ? initialFilter - 2 : 0, false);
            spUpscalerMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    if (swEnableFSR != null && swEnableFSR.isChecked())
                        vkRenderer.setFilterMode(pos + 2);
                    saveSidebarGraphicsState();
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }

        String savedSharp = getGraphicsPreference("graphicsSharpness");
        float initSharp = 50f;
        try {
            float value = Float.parseFloat(savedSharp);
            if (Float.isFinite(value)) initSharp = Math.max(0f, Math.min(100f, value));
        } catch (NumberFormatException ignored) {}
        if (sbSharpness != null) {
            sbSharpness.setValue(initSharp);
            vkRenderer.setSharpness(initSharp / 100f);
            sbSharpness.setOnValueChangeListener((sb, v, isFinal) -> {
                vkRenderer.setSharpness(v / 100f);
                if (isFinal) saveSidebarGraphicsState();
            });
        }

        Runnable updateSharpnessVis = () -> {
            boolean upscalerChecked = swEnableFSR != null && swEnableFSR.isChecked();
            boolean dlsOn = spPostFXMode != null && spPostFXMode.getSelectedItemPosition() == 1;
            int vis = (upscalerChecked || dlsOn) ? View.VISIBLE : View.GONE;
            if (lblSharpnessHeader != null) lblSharpnessHeader.setVisibility(vis);
            if (sbSharpness        != null) sbSharpness.setVisibility(vis);
        };

        if (swEnableFSR != null) {
            swEnableFSR.setChecked(fsrOn);
            if (spUpscalerMode != null)
                spUpscalerMode.setVisibility(fsrOn ? View.VISIBLE : View.GONE);
            vkRenderer.setFilterMode(fsrOn
                    ? (spUpscalerMode != null ? spUpscalerMode.getSelectedItemPosition() + 2 : 2)
                    : baseFilterMode);
            swEnableFSR.setOnCheckedChangeListener((btn, checked) -> {
                if (spUpscalerMode != null)
                    spUpscalerMode.setVisibility(checked ? View.VISIBLE : View.GONE);
                vkRenderer.setFilterMode(checked
                    ? (spUpscalerMode != null ? spUpscalerMode.getSelectedItemPosition() + 2 : 2)
                    : baseFilterMode);
                updateSharpnessVis.run();
                saveSidebarGraphicsState();
            });
        }

        final String[] pfxLabels = {getString(R.string.none), "DLS", "CRT", "HDR", "Natural"};
        if (spPostFXMode != null) {
            ArrayAdapter<String> a = createSidebarSpinnerAdapter(pfxLabels, new int[]{R.string.none, 0, 0, 0, 0});
            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spPostFXMode.setAdapter(a);

            String savedPFX = getGraphicsPreference("graphicsPostFXMode");
            int initPFX = safeParseInt(savedPFX);
            if (initPFX < 0 || initPFX >= pfxLabels.length) initPFX = 0;

            spPostFXMode.setSelection(initPFX, false);
            vkRenderer.setPostFXMode(initPFX);

            spPostFXMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    vkRenderer.setPostFXMode(pos);
                    updateSharpnessVis.run();
                    saveSidebarGraphicsState();
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }

        String savedPFXInit = getGraphicsPreference("graphicsPostFXMode");
        boolean dlsRestored = safeParseInt(savedPFXInit) == 1;
        int sharpVis = (fsrOn || dlsRestored) ? View.VISIBLE : View.GONE;
        if (lblSharpnessHeader != null) lblSharpnessHeader.setVisibility(sharpVis);
        if (sbSharpness        != null) sbSharpness.setVisibility(sharpVis);
        graphicsControlsReady = true;

    }

        private void setupSidebarInputControls() {
        if (inputControlsView == null || inputControlsManager == null) return;

        Spinner spInputControlsProfile = findViewById(R.id.SPInputControlsProfile);
        Switch swShowTouchscreenControls = findViewById(R.id.SWShowTouchscreenControls);
        Switch swEnableTimeout = findViewById(R.id.SWEnableTouchscreenTimeout);
        Switch swEnableHaptics = findViewById(R.id.SWEnableTouchscreenHaptics);
        View btInputControlsSettings = findViewById(R.id.BTInputControlsSettings);
        SeekBar sbControlsOpacity = findViewById(R.id.SBControlsOpacity);

        if (spInputControlsProfile == null)
            return;

        Runnable loadProfileSpinner = () -> {
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            ArrayList<String> profileItems = new ArrayList<>();
            int selectedPosition = 0;
            profileItems.add("-- " + getString(R.string.disabled) + " --");
            for (int i = 0; i < profiles.size(); i++) {
                ControlsProfile profile = profiles.get(i);
                if (inputControlsView.getProfile() != null && profile.id == inputControlsView.getProfile().id)
                    selectedPosition = i + 1;
                profileItems.add(profile.getName());
            }

            int[] profileLabels = new int[profileItems.size()];
            profileLabels[0] = R.string.sidebar_disabled_profile;
            ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(profileItems.toArray(new String[0]), profileLabels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spInputControlsProfile.setAdapter(adapter);
            spInputControlsProfile.setSelection(selectedPosition, false);
        };
        loadProfileSpinner.run();

        if (swShowTouchscreenControls != null)
            swShowTouchscreenControls.setChecked(inputControlsView.isShowTouchscreenControls());
        if (swEnableTimeout != null)
            swEnableTimeout.setChecked(preferences.getBoolean("touchscreen_timeout_enabled", false));
        if (swEnableHaptics != null)
            swEnableHaptics.setChecked(preferences.getBoolean("touchscreen_haptics_enabled", false));

        if (sbControlsOpacity != null) {
            sbControlsOpacity.setValue(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY) * 100f);
            sbControlsOpacity.setOnValueChangeListener((sb, v, isFinal) -> {
                float opacity = v / 100f;
                if (isFinal) preferences.edit().putFloat("overlay_opacity", opacity).apply();
                inputControlsView.setOverlayOpacity(opacity);
                inputControlsView.invalidate();
            });
        }

        Runnable applySidebarInputControls = () -> {
            if (swShowTouchscreenControls != null) {
                boolean showControls = swShowTouchscreenControls.isChecked();
                inputControlsView.setShowTouchscreenControls(showControls);
                preferences.edit().putBoolean("show_touchscreen_controls_enabled", showControls).apply();
            }

            boolean isTimeoutEnabled = swEnableTimeout != null && swEnableTimeout.isChecked();
            boolean isHapticsEnabled = swEnableHaptics != null && swEnableHaptics.isChecked();
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
            editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
            editor.putInt("selected_profile_index", spInputControlsProfile.getSelectedItemPosition() - 1);
            editor.apply();

            int position = spInputControlsProfile.getSelectedItemPosition();
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles();
            if (position > 0 && position - 1 < profiles.size()) {
                showInputControls(profiles.get(position - 1));
            } else {
                hideInputControls();
            }

            if (isTimeoutEnabled && inputControlsView.getVisibility() == View.VISIBLE) {
                startTouchscreenTimeout();
            } else if (touchpadView != null) {
                touchpadView.setOnTouchListener(null);
            }
        };

        spInputControlsProfile.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                applySidebarInputControls.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        if (swShowTouchscreenControls != null)
            swShowTouchscreenControls.setOnCheckedChangeListener((buttonView, isChecked) -> applySidebarInputControls.run());
        if (swEnableTimeout != null)
            swEnableTimeout.setOnCheckedChangeListener((buttonView, isChecked) -> applySidebarInputControls.run());
        if (swEnableHaptics != null)
            swEnableHaptics.setOnCheckedChangeListener((buttonView, isChecked) -> applySidebarInputControls.run());

        if (btInputControlsSettings != null) {
            btInputControlsSettings.setOnClickListener(v -> {
                int position = spInputControlsProfile.getSelectedItemPosition();
                Intent intent = new Intent(this, MainActivity.class);
                intent.putExtra("edit_input_controls", true);
                intent.putExtra("selected_profile_id",
                        position > 0 ? inputControlsManager.getProfiles().get(position - 1).id : 0);
                editInputControlsCallback = () -> {
                    hideInputControls();
                    inputControlsManager.loadProfiles(true);
                    loadProfileSpinner.run();
                    applySidebarInputControls.run();
                };
                controlsEditorActivityResultLauncher.launch(intent);
            });
        }
    }

    private void showInputControlsDialog() {
        final ContentDialog dialog = new ContentDialog(this, R.layout.input_controls_dialog);
        dialog.setTitle(R.string.input_controls);
        dialog.setIcon(R.drawable.icon_input_controls);

        final Spinner sProfile = dialog.findViewById(R.id.SProfile);

        dialog.getWindow().setBackgroundDrawableResource(
                isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);
        sProfile.setPopupBackgroundResource(
                isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);

        int textColor = ContextCompat.getColor(this, isDarkMode ? R.color.white : R.color.black);
        ViewGroup dialogViewGroup = (ViewGroup) dialog.getWindow().getDecorView().findViewById(android.R.id.content);
        setTextColorForDialog(dialogViewGroup, textColor);

        Runnable loadProfileSpinner = () -> {
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            ArrayList<String> profileItems = new ArrayList<>();
            int selectedPosition = 0;
            profileItems.add("-- " + getString(R.string.disabled) + " --");
            for (int i = 0; i < profiles.size(); i++) {
                ControlsProfile profile = profiles.get(i);
                if (inputControlsView.getProfile() != null && profile.id == inputControlsView.getProfile().id)
                    selectedPosition = i + 1;
                profileItems.add(profile.getName());
            }

            sProfile.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, profileItems));
            sProfile.setSelection(selectedPosition);
        };
        loadProfileSpinner.run();

        final CheckBox cbShowTouchscreenControls = dialog.findViewById(R.id.CBShowTouchscreenControls);
        cbShowTouchscreenControls.setChecked(inputControlsView.isShowTouchscreenControls());

        final CheckBox cbEnableTimeout = dialog.findViewById(R.id.CBEnableTimeout);
        cbEnableTimeout.setChecked(preferences.getBoolean("touchscreen_timeout_enabled", false));

        final CheckBox cbEnableHaptics = dialog.findViewById(R.id.CBEnableHaptics);
        cbEnableHaptics.setChecked(preferences.getBoolean("touchscreen_haptics_enabled", false));

        final Runnable updateProfile = () -> {
            int position = sProfile.getSelectedItemPosition();
            if (position > 0) {
                showInputControls(inputControlsManager.getProfiles().get(position - 1));
            } else
                hideInputControls();
        };

        dialog.findViewById(R.id.BTSettings).setOnClickListener((v) -> {
            int position = sProfile.getSelectedItemPosition();
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra("edit_input_controls", true);
            intent.putExtra("selected_profile_id",
                    position > 0 ? inputControlsManager.getProfiles().get(position - 1).id : 0);
            editInputControlsCallback = () -> {
                hideInputControls();
                inputControlsManager.loadProfiles(true);
                loadProfileSpinner.run();
                updateProfile.run();
            };
            controlsEditorActivityResultLauncher.launch(intent);
        });

        dialog.setOnConfirmCallback(() -> {
            inputControlsView.setShowTouchscreenControls(cbShowTouchscreenControls.isChecked());
            boolean isTimeoutEnabled = cbEnableTimeout.isChecked();
            boolean isHapticsEnabled = cbEnableHaptics.isChecked();
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
            editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
            editor.apply();

            if (isTimeoutEnabled) {
                startTouchscreenTimeout();
            } else {
                touchpadView.setOnTouchListener(null);
            }
            int position = sProfile.getSelectedItemPosition();
            if (position > 0) {
                showInputControls(inputControlsManager.getProfiles().get(position - 1));
            } else
                hideInputControls();
            updateProfile.run();
        });

        dialog.setOnCancelCallback(updateProfile::run);

        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
    }

    private void simulateConfirmInputControlsDialog() {

        boolean isShowTouchscreenControls = preferences.getBoolean("show_touchscreen_controls_enabled", false);

        inputControlsView.setShowTouchscreenControls(isShowTouchscreenControls);

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);
        boolean isHapticsEnabled = preferences.getBoolean("touchscreen_haptics_enabled", false);

        SharedPreferences.Editor editor = preferences.edit();
        editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
        editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
        editor.apply();

        int selectedProfileIndex = preferences.getInt("selected_profile_index", -1);

        if (selectedProfileIndex >= 0 && selectedProfileIndex < inputControlsManager.getProfiles().size()) {

            ControlsProfile profile = inputControlsManager.getProfiles().get(selectedProfileIndex);
            showInputControls(profile);
        } else {

            hideInputControls();
        }

        if (isTimeoutEnabled && inputControlsView.getVisibility() == View.VISIBLE) {
            startTouchscreenTimeout();
        } else {
            touchpadView.setOnTouchListener(null);
        }

        Log.d("XServerDisplayActivity", "Input controls simulated confirmation executed.");
    }

    private void startTouchscreenTimeout() {
        if (timeoutHandler != null && hideControlsRunnable != null) {
            timeoutHandler.removeCallbacks(hideControlsRunnable);
        }

        if (DISABLE_TOUCHSCREEN_AUTO_HIDE) {
            Log.d("XServerDisplayActivity", "Touchscreen auto-hide disabled; controls remain visible.");
            if (touchpadView != null) {
                touchpadView.setOnTouchListener(null);
            }
            if (inputControlsView != null && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.VISIBLE);
            }
            return;
        }

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);

        if (isTimeoutEnabled) {
            if (inputControlsView != null && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.VISIBLE);
            }
            Log.d("XServerDisplayActivity", "Timeout is enabled, setting up timeout logic.");

            touchpadView.setOnTouchListener((v, event) -> {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                    if (inputControlsView != null && inputControlsView.getProfile() != null) {
                        inputControlsView.setVisibility(View.VISIBLE);
                    }

                    timeoutHandler.removeCallbacks(hideControlsRunnable);
                    timeoutHandler.postDelayed(hideControlsRunnable, 5000);
                }

                return false;
            });

            timeoutHandler.postDelayed(hideControlsRunnable, 5000);
        } else {
            Log.d("XServerDisplayActivity", "Timeout is disabled, controls will stay visible.");

            if (inputControlsView != null && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.VISIBLE);
            }
            timeoutHandler.removeCallbacks(hideControlsRunnable);
            touchpadView.setOnTouchListener(null);
        }
    }

    private void showInputControls(ControlsProfile profile) {
        if (timeoutHandler != null && hideControlsRunnable != null) {
            timeoutHandler.removeCallbacks(hideControlsRunnable);
        }

        inputControlsView.setProfile(profile);
        inputControlsView.setVisibility(View.VISIBLE);
        inputControlsView.requestFocus();

        touchpadView.setSensitivity(profile.getCursorSpeed() * globalCursorSpeed);
        touchpadView.setPointerButtonRightEnabled(false);

        inputControlsView.invalidate();
        winHandler.sendGamepadState();
    }

    private void hideInputControls() {
        if (timeoutHandler != null && hideControlsRunnable != null) {
            timeoutHandler.removeCallbacks(hideControlsRunnable);
        }

        inputControlsView.setShowTouchscreenControls(true);
        inputControlsView.setVisibility(View.GONE);
        inputControlsView.setProfile(null);

        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setPointerButtonLeftEnabled(true);
        touchpadView.setPointerButtonRightEnabled(true);

        inputControlsView.invalidate();
        winHandler.sendGamepadState();
    }

    public String getHudGraphicsFallback() {
        String backend = getActiveRendererName();
        if ("DisplayX".equals(backend) || "DisplayX+".equals(backend)) return backend;
        return "freedreno".equalsIgnoreCase(graphicsDriver) ? "freedreno" : backend;
    }

    private String openGlLibraryPath;

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (isPaused && (drawerLayout == null || !drawerLayout.isDrawerOpen(GravityCompat.START))
                && !com.winlator.cmod.ui.ThemedAlertHost.isShowing()
                && (debugDialog == null || !debugDialog.isShowing())) return true;
        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (isSidebarOpen()) {
            return super.dispatchGenericMotionEvent(event);
        }

        if (cursorLock && touchpadView != null && hasWindowFocus() && !touchpadView.hasPointerCapture()
                && event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            touchpadView.requestFocus();
            touchpadView.requestPointerCapture();
        }

        boolean handledByWinHandler = false;
        boolean handledByTouchpadView = false;

        if (winHandler != null) {
            handledByWinHandler = winHandler.onGenericMotionEvent(event);
            if (handledByWinHandler) {

            }
        }

        if (touchpadView != null) {
            handledByTouchpadView = touchpadView.onExternalMouseEvent(event);
            if (handledByTouchpadView) {

            }
        }

        boolean handledBySuper = super.dispatchGenericMotionEvent(event);
        if (!handledBySuper) {

        }

        return handledByWinHandler || handledByTouchpadView || handledBySuper;
    }

    private static final int RECAPTURE_DELAY_MS = 10000;

    static boolean isSidebarKey(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BUTTON_MODE) return true;
        if (code == KeyEvent.KEYCODE_HOME) return ExternalController.isControllerKeyEvent(event);
        return code == KeyEvent.KEYCODE_BACK && (event.getFlags() & KeyEvent.FLAG_FALLBACK) == 0
                && ExternalController.isControllerKeyEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (isSidebarKey(event)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                onBackPressed();
            return true;
        }

        if (inputControlsView != null && inputControlsView.onKeyEvent(event)) return true;
        if (winHandler != null && winHandler.onKeyEvent(event)) return true;
        return !ExternalController.isControllerKeyEvent(event) && super.dispatchKeyEvent(event);
    }

    public InputControlsView getInputControlsView() {
        return inputControlsView;
    }

    private static final String TAG = "DXWrapperExtraction";

    private static final Pattern SEMVER_LOOSE = Pattern.compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?");

    private static int safeParseInt(String s) {
        if (s == null || s.isEmpty())
            return 0;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public com.winlator.cmod.widget.InputTarget getXServer() {
        return xServer;
    }

    public WinHandler getWinHandler() {
        return winHandler;
    }

    public XServerRendererView getXServerView() {
        return xServerView;
    }

    public Container getContainer() {
        return container;
    }

    public Shortcut getShortcut() {
        return shortcut;
    }

    public void setRefreshRate(float refreshRate) {
        this.refreshRate = refreshRate;
    }

    public float getRefreshRate() {
        return refreshRate;
    }

    private int getHudMode() {
        if (container == null) return 0;
        String base = container.getExtra("hudMode");
        String mode = shortcut != null ? shortcut.getExtra("hudMode", base) : base;
        if (mode.isEmpty()) return container.isShowFPS() ? 2 : 0;
        int parsed = safeParseInt(mode);
        return parsed == 1 || parsed == 2 ? parsed : 0;
    }

    public boolean isShowFPS() {
        return getHudMode() != 0;
    }

    private void applyCursorVisibility() {
        if (xServerView != null) xServerView.setCursorVisible(!isCursorHidden && !simulateTouchScreen);
    }

    /** Called by the Winedroid screen when it knows which renderer and GPU the game uses. */
    public void onGameRenderer(String renderer, String gpu) {
        runOnUiThread(() -> {
            if (renderer != null && !renderer.isEmpty()) {
                lastRendererName = renderer;
                if (classicHud != null) classicHud.setRenderer(renderer);
                if (modernHud != null) modernHud.setRenderer(renderer);
            }
            if (gpu != null && !gpu.isEmpty()) {
                if (classicHud != null) classicHud.setGpuName(gpu);
                if (modernHud != null) modernHud.setGpuName(gpu);
            }
            if (frameRatingWindowId == -1) {
                frameRatingWindowId = 1;
                if (classicHud != null) classicHud.update();
                if (modernHud != null) modernHud.onRendererDetected(lastRendererName);
            }
        });
    }

    /** Called by the Winedroid screen with the number of frames drawn since the last call. */
    public void onGameFrames(long frames, long elapsedMs) {
        if (classicHud != null) classicHud.updateNativeFrames(frames, elapsedMs);
        if (modernHud != null) modernHud.onNativeFrames(frames);
    }

    public String getScreenEffectProfile() {
        return screenEffectProfile;
    }

    public void setScreenEffectProfile(String screenEffectProfile) {
        this.screenEffectProfile = screenEffectProfile;
    }

}
