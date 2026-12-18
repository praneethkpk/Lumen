package dev.lumen.platform;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ShellAppsTest {
    @Test void matchesExactExecutableInZOrder() {
        var windows = List.of(
                new OpenWindows.Window(1, "Editor", "editor", "C:\\Other\\editor.exe", false),
                new OpenWindows.Window(2, "Document", "editor", "C:\\Apps\\Editor.exe", true),
                new OpenWindows.Window(3, "Document 2", "editor", "C:\\Apps\\Editor.exe", false));
        assertEquals(2, ShellApps.match("c:\\apps\\editor.exe", windows));
        assertEquals(0, ShellApps.match("D:\\editor.exe", windows));
    }
}
