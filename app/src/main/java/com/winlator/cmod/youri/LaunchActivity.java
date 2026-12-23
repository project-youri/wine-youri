package com.winlator.cmod.youri;

import android.app.Activity;
import android.os.Bundle;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;

import java.io.File;

/** Entry for every way of starting a game or a container (store pages, pinned icons, app shortcuts): hands over to Winedroid. */
public class LaunchActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        int containerId = getIntent().getIntExtra("container_id", 0);
        String path = getIntent().getStringExtra("shortcut_path");
        Container container = new ContainerManager(this).getContainerById(containerId);
        if (container != null && path != null && new File(path).isFile()) new Shortcut(container, new File(path)).runOnWinedroid(this);
        else org.projectyouri.winehost.Launch.desktop(this, container);
        finish();
    }
}
