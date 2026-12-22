package org.projectyouri.winehost;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class LaunchTest {
    @Test
    public void configuredShortcutArgumentsOverrideExecArguments() {
        assertEquals("-dx11 -screen-fullscreen 1",
                Launch.argumentsForShortcut("Exec=wine \"C:\\\\Games\\\\game.exe\" -windowed",
                        "-dx11 -screen-fullscreen 1"));
    }

    @Test
    public void emptyConfiguredArgumentsFallBackToExecLineArguments() {
        assertEquals("-windowed",
                Launch.argumentsForShortcut("Exec=wine \"C:\\\\Games\\\\game.exe\" -windowed", "  "));
    }
}
