package org.projectyouri.winehost;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;

import java.io.File;

/** Runs in the ":wine" process: Wine lives (and dies) here. */
public class WineActivity extends Activity implements SurfaceHolder.Callback {
    private boolean started;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SurfaceView v = new SurfaceView(this);
        v.getHolder().addCallback(this);
        setContentView(v);
        v.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override public void surfaceCreated(SurfaceHolder h) {
        if (started) return;
        started = true;
        String abi = Installer.abi();
        File root = new File(getFilesDir(), "winedroid-" + abi + "/" + abi);
        File prefix = new File(getFilesDir(), "prefix");
        File tmp = new File(getFilesDir(), "tmp");
        prefix.mkdirs(); tmp.mkdirs();
        String exe = getIntent().getStringExtra("exe");
        int hz = (int) getWindowManager().getDefaultDisplay().getRefreshRate();
        Native.start(h.getSurface(), root.getPath(), prefix.getPath(), tmp.getPath(), exe == null ? "notepad" : exe, hz);
    }

    @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {}
    @Override public void surfaceDestroyed(SurfaceHolder h) {}

    @Override public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked(), i = e.getActionIndex();
        int act = (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) ? 0
                : (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_POINTER_UP) ? 1
                : a == MotionEvent.ACTION_CANCEL ? 3 : 2;
        if (act == 2) { for (int p = 0; p < e.getPointerCount(); p++) Native.touch(2, e.getPointerId(p), e.getX(p), e.getY(p)); }
        else Native.touch(act, e.getPointerId(i), e.getX(i), e.getY(i));
        return true;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getRepeatCount() == 0 || e.getAction() == KeyEvent.ACTION_UP)
            Native.key(e.getKeyCode(), e.getAction() == KeyEvent.ACTION_DOWN ? 1 : 0);
        return true;
    }
}
