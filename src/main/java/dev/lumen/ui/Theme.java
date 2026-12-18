package dev.lumen.ui;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import javafx.css.PseudoClass;
import javafx.scene.Parent;

final class Theme {
    private Theme() {}

    static void apply(Parent root, String preference) {
        boolean light = "Light".equals(preference);
        if ("System".equals(preference)) {
            try {
                light = Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER,
                        "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                        "AppsUseLightTheme") != 0;
            } catch (RuntimeException | LinkageError ignored) {
                // Missing personalization settings fall back to the dark palette.
            }
        }
        root.pseudoClassStateChanged(PseudoClass.getPseudoClass("contrast"), "High contrast".equals(preference));
        root.pseudoClassStateChanged(PseudoClass.getPseudoClass("light"), light);
    }
}
