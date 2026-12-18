package dev.lumen.platform;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.*;
import com.sun.jna.win32.StdCallLibrary;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Fixed action vocabulary. Registry strings never become command lines. */
public final class DesktopActions {
    private DesktopActions() {}
    private interface Keys extends StdCallLibrary {
        void keybd_event(byte vk, byte scan, int flags, com.sun.jna.platform.win32.BaseTSD.ULONG_PTR extra);
        int GetClipboardSequenceNumber();
    }
    private static final Keys KEYS = Native.load("user32", Keys.class);

    public static int clipboardVersion() { return KEYS.GetClipboardSequenceNumber(); }

    public static long foreground() {
        var hwnd = User32.INSTANCE.GetForegroundWindow();
        return hwnd == null ? 0 : Pointer.nativeValue(hwnd.getPointer());
    }

    public static boolean restore(long hwnd) {
        return hwnd != 0 && (foreground() == hwnd || WindowFocus.claimHandle(hwnd)) && foreground() == hwnd;
    }

    public static void chord(int... keys) throws java.awt.AWTException {
        Robot robot = new Robot();
        int pressed = 0;
        try {
            for (int key : keys) { robot.keyPress(key); pressed++; }
        } finally {
            while (pressed > 0) robot.keyRelease(keys[--pressed]);
        }
    }

    public static boolean run(String action) {
        try {
            switch (action) {
                case "mute", "volume-down", "volume-up" -> {
                    byte key = (byte)(action.equals("mute") ? 0xAD : action.endsWith("up") ? 0xAF : 0xAE);
                    KEYS.keybd_event(key, (byte)0, 0, null);
                    KEYS.keybd_event(key, (byte)0, 2, null);
                }
                case "minimize-all" -> chord(KeyEvent.VK_WINDOWS, KeyEvent.VK_M);
                case "tile-left" -> chord(KeyEvent.VK_WINDOWS, KeyEvent.VK_LEFT);
                case "tile-right" -> chord(KeyEvent.VK_WINDOWS, KeyEvent.VK_RIGHT);
                case "next-monitor" -> chord(KeyEvent.VK_WINDOWS, KeyEvent.VK_SHIFT, KeyEvent.VK_RIGHT);
                case "night-light" -> { return ShellLauncher.open("ms-settings:nightlight"); }
                case "dark-mode" -> {
                    String key = "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize";
                    int light = Advapi32Util.registryGetIntValue(WinReg.HKEY_CURRENT_USER, key, "AppsUseLightTheme");
                    Advapi32Util.registrySetIntValue(WinReg.HKEY_CURRENT_USER, key, "AppsUseLightTheme", light == 0 ? 1 : 0);
                    try (var text = new com.sun.jna.Memory(64)) {
                        text.setWideString(0, "ImmersiveColorSet");
                        User32.INSTANCE.SendMessageTimeout(WinUser.HWND_BROADCAST, 0x1A,
                                new WinDef.WPARAM(0), new WinDef.LPARAM(Pointer.nativeValue(text)),
                                2, 200, new WinDef.DWORDByReference());
                    }
                }
                case "wifi", "bluetooth" -> { return radio(action.equals("wifi") ? "WiFi" : "Bluetooth"); }
                default -> { return false; }
            }
            return true;
        } catch (Exception ex) { return false; }
    }

    private static boolean radio(String kind) throws Exception {
        String script = """
                $ErrorActionPreference='Stop'
                Add-Type -AssemblyName System.Runtime.WindowsRuntime
                [Windows.Devices.Radios.Radio,Windows.System.Devices,ContentType=WindowsRuntime] | Out-Null
                $method = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
                    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
                    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
                } | Select-Object -First 1
                function Wait-RadioOperation($operation,$type) {
                    $task=$method.MakeGenericMethod($type).Invoke($null,@($operation))
                    $task.GetAwaiter().GetResult()
                }
                $access=Wait-RadioOperation ([Windows.Devices.Radios.Radio]::RequestAccessAsync()) ([Windows.Devices.Radios.RadioAccessStatus])
                if ($access -ne 'Allowed') { exit 1 }
                $radios=Wait-RadioOperation ([Windows.Devices.Radios.Radio]::GetRadiosAsync()) ([System.Collections.Generic.IReadOnlyList[Windows.Devices.Radios.Radio]])
                $device=$radios | Where-Object Kind -eq $env:LUMEN_RADIO | Select-Object -First 1
                if (!$device -or $device.State -eq 'Disabled') { exit 1 }
                $state=if ($device.State -eq 'On') { 'Off' } else { 'On' }
                $status=Wait-RadioOperation ($device.SetStateAsync($state)) ([Windows.Devices.Radios.RadioAccessStatus])
                if ($status -ne 'Allowed') { exit 1 }
                """;
        var pb = new ProcessBuilder(Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell",
                "v1.0", "powershell.exe").toString(), "-NoProfile", "-NonInteractive", "-Command", script);
        pb.environment().put("LUMEN_RADIO", kind);
        var process = pb.start();
        if (!process.waitFor(12, TimeUnit.SECONDS)) { process.destroyForcibly(); return false; }
        return process.exitValue() == 0;
    }
}
