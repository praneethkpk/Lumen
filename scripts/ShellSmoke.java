package dev.lumen.platform;

public class ShellSmoke {
    public static void main(String[] args) {
        var apps = ShellApps.discover();
        int icons = 0;
        for (var item : apps) {
            var icon = ShellIcons.extract(item.path());
            if (icon != null && icon.getWidth() > 0) icons++;
        }
        System.out.println("AppsFolder entries: " + apps.size() + ", icons: " + icons);
        if (icons == 0) throw new AssertionError("No Store app icons resolved");
    }
}
