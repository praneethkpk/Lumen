package dev.lumen.platform;

import dev.lumen.core.IndexItem;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Runs on the indexer thread. Never resolve a shortcut synchronously on Enter. */
public final class ShellApps {
    private ShellApps() {}
    private static volatile Map<String, String> links = Map.of();

    private static final String ENUMERATE = """
            [Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
            $shell = New-Object -ComObject Shell.Application
            $apps = $shell.NameSpace('shell:AppsFolder')
            if ($apps) {
                foreach ($app in $apps.Items()) {
                    if ($app.Path -like '*!*') { 'A' + $app.Name + [char]9 + $app.Path }
                }
            } else {
                Get-StartApps | ForEach-Object { 'A' + $_.Name + [char]9 + $_.AppID }
            }
            $ws = New-Object -ComObject WScript.Shell
            foreach ($dir in 'Programs','CommonPrograms') {
                Get-ChildItem -LiteralPath ([Environment]::GetFolderPath($dir)) -Filter '*.lnk' -File -Recurse -ErrorAction SilentlyContinue |
                    ForEach-Object {
                        try {
                            $link = $ws.CreateShortcut($_.FullName)
                            if (!$link.Arguments -and $link.TargetPath -like '*.exe') {
                                'L' + $_.FullName + [char]9 + $link.TargetPath
                            }
                        } catch {}
                    }
            }
            """;

    public static List<IndexItem> discover() {
        var results = new ArrayList<IndexItem>();
        var targets = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        Process process = null;
        try {
            String exe = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell",
                    "v1.0", "powershell.exe").toString();
            process = new ProcessBuilder(exe, "-NoProfile", "-NonInteractive", "-Command", ENUMERATE)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Process child = process;
            var timeout = java.util.concurrent.CompletableFuture.delayedExecutor(12, TimeUnit.SECONDS);
            timeout.execute(() -> { if (child.isAlive()) child.destroyForcibly(); });
            try (var reader = child.inputReader(StandardCharsets.UTF_8)) {
                for (String line; (line = reader.readLine()) != null;) {
                    int tab = line.indexOf('\t');
                    if (tab <= 1) continue;
                    String name = line.substring(1, tab).trim();
                    String value = line.substring(tab + 1).trim();
                    if (line.startsWith("L")) targets.put(name, value);
                    else if (line.startsWith("A") && !name.isBlank()
                            && value.matches("[\\w.\\-]+![\\w.\\-]+")) {
                        results.add(IndexItem.app(name, "shell:AppsFolder\\" + value));
                    }
                }
            }
            if (child.waitFor() != 0) System.err.println("[index] Shell app discovery incomplete");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException | RuntimeException e) {
            System.err.println("[index] Shell app discovery unavailable");
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
        links = Collections.unmodifiableMap(targets);
        return results;
    }

    public static boolean focusExisting(String path) {
        String exe = links.getOrDefault(path, path);
        if (!exe.toLowerCase(Locale.ROOT).endsWith(".exe")) return false;
        long handle = match(exe, OpenWindows.list());
        return handle != 0 && OpenWindows.focus(handle);
    }

    static long match(String exe, List<OpenWindows.Window> windows) {
        for (var window : windows) {
            if (exe.equalsIgnoreCase(window.processPath())) return window.handle();
        }
        return 0;
    }
}
