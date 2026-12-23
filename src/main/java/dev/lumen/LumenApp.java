package dev.lumen;

import dev.lumen.config.Config;
import dev.lumen.core.IndexStore;
import dev.lumen.core.IndexWatcher;
import dev.lumen.core.Indexer;
import dev.lumen.core.SearchEngine;
import dev.lumen.core.UsageStore;
import dev.lumen.platform.HotkeyManager;
import dev.lumen.platform.InstanceGuard;
import dev.lumen.platform.ShellLauncher;
import dev.lumen.platform.SingleInstance;
import dev.lumen.platform.TrayManager;
import dev.lumen.providers.CalculatorProvider;
import dev.lumen.providers.ClipboardProvider;
import dev.lumen.providers.CommandProvider;
import dev.lumen.providers.DiskProvider;
import dev.lumen.providers.IndexProvider;
import dev.lumen.providers.Provider;
import dev.lumen.providers.TerminalProvider;
import dev.lumen.providers.WebSearchProvider;
import dev.lumen.providers.WindowProvider;
import dev.lumen.providers.FreeLLMProvider;
import dev.lumen.ui.Overlay;
import dev.lumen.ui.SettingsWindow;
import dev.lumen.util.Log;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Wires the pieces together: config, index, providers, overlay, tray and hotkey.
 *
 * <p>Startup order matters for perceived speed — the snapshot index is loaded before the
 * window is created, so the first summon already has results even though the background
 * reindex is still running.
 */
public final class LumenApp extends Application {

    private Config config;
    private final dev.lumen.content.ContentProvider content =
            new dev.lumen.content.ContentProvider(Config.dataDir().resolve("content.db"));
    private DiskProvider disk;
    private ClipboardProvider clipboardProvider;
    private FreeLLMProvider aiProvider;
    private IndexStore index;
    private UsageStore usage;
    private Indexer indexer;
    private IndexWatcher watcher;
    private Stage owner;
    private SearchEngine engine;
    private boolean rebuilding, rebuildQueued, stopped;
    private boolean firstRun;
    private record Locations(List<String> roots, List<String> exclusions, int depth) {}
    private Locations indexed;

    private Locations locations() {
        return new Locations(config.roots, config.excludedDirs, config.maxDepth);
    }
    private Overlay overlay;
    private SettingsWindow settingsWindow;

    @Override
    public void start(Stage stage) {
        Platform.setImplicitExit(false);

        owner = stage;
        config = Config.load();
        Log.errorsOnly(config.errorsOnly);
        indexed = locations();
        firstRun = !Files.exists(Config.dataDir().resolve("first-run"));
        mark("config");

        index = new IndexStore(config.indexPath());
        index.load();
        mark("snapshot");

        usage = new UsageStore(config.usagePath());

        List<Provider> providers = new ArrayList<>();
        var aliases = new dev.lumen.providers.AliasProvider(Config.dataDir().resolve("aliases.json"));
        if (!aliases.empty()) providers.add(aliases);
        providers.add(new CalculatorProvider(new dev.lumen.calc.Rates(Config.dataDir().resolve("ecb.xml"))));
        providers.add(new IndexProvider(index, usage, config));
        providers.add(new WindowProvider());
        providers.add(content);
        if (config.contentEnabled) content.configure(config, false);
        clipboardProvider = new ClipboardProvider(config);
        providers.add(clipboardProvider);
        providers.add(new CommandProvider(config));
        providers.add(new TerminalProvider());
        if (config.diskSearch && !firstRun) {
            disk = new DiskProvider(config, usage);
            providers.add(disk);
        }
        aiProvider = new FreeLLMProvider(config);
        providers.add(aiProvider);
        providers.add(new dev.lumen.providers.ToolProvider(config));
        providers.add(new WebSearchProvider(config));

        // The hotkey goes live before anything expensive (AWT tray init is the slow one),
        // so the launcher is summonable as early as the JVM allows.
        HotkeyManager.setStatusListener(status -> TrayManager.setStatus(status.detail()));
        HotkeyManager.install(config.hotkey, () -> {
            if (overlay != null) {
                overlay.toggle();
            }
        }, this::onHotkeyReady);
        mark("hotkey");

        engine = new SearchEngine(providers, config, usage);
        overlay = new Overlay(stage, engine, usage, index::size,
                () -> indexer != null && indexer.isRebuilding(),
                () -> indexer != null && indexer.isTruncated(),
                config.hideOnFocusLoss);
        overlay.configure(config, this::openSettings);
        overlay.setAliases(aliases);
        overlay.install();
        // AI answers arrive on a worker thread; refresh the open overlay when one lands.
        aiProvider.setOnAnswer(ignored -> Platform.runLater(overlay::refreshIfVisible));
        HotkeyManager.setDisplayChangeListener(overlay::onDisplayChange);
        mark("overlay");

        // Launching the exe again (or double-clicking it) opens this instance instead of
        // failing silently.
        SingleInstance.listen(() -> {
            if (overlay != null) {
                overlay.show();
            }
        });

        indexer = new Indexer(config, index, usage, null);
        overlay.onRebuild(this::rebuild);
        if (firstRun) {
            Platform.runLater(this::openSettings);
        } else {
            rebuild();
            if (config.showOnStartup) Platform.runLater(overlay::show);
        }

        // AWT (SystemTray) pulls in its own toolkit; keep it off the critical path.
        // Restart needs the packaged app image; in a development run the item stays disabled.
        boolean packaged = System.getProperty("jpackage.app-path") != null;
        TrayManager.install(
                () -> Platform.runLater(overlay::show),
                () -> Platform.runLater(this::rebuild),
                packaged ? this::restart : null,
                () -> Platform.runLater(this::openSettings),
                () -> ShellLauncher.open(Config.dataDir().resolve("lumen.log").toString()),
                () -> ShellLauncher.open(Config.dataDir().toString()),
                this::quit, clipboardProvider::pause
        );
        mark("tray requested");

        // One line that says whether this launch is healthy, after the tray has settled.
        PauseTransition settle = new PauseTransition(Duration.seconds(1.2));
        settle.setOnFinished(e -> selfTest());
        settle.play();
        if (dev.lumen.platform.StorePackage.active()) return;
        // Keep JavaFX pulses asleep while the overlay is hidden.
        Thread.startVirtualThread(() -> {
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    Thread.sleep(java.time.Duration.ofHours(1));
                    Platform.runLater(this::checkForUpdates);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        checkForUpdates();
    }

    private boolean checkingUpdates;

    private void checkForUpdates() {
        if (checkingUpdates || !config.shouldCheckUpdates()) return;
        checkingUpdates = true;
        boolean beta = config.betaUpdates;
        Thread.startVirtualThread(() -> {
            try {
                var last = Config.dataDir().resolve(beta ? "last-beta-check" : "last-update-check");
                if (Files.exists(last)) {
                    long age = System.currentTimeMillis() - Files.getLastModifiedTime(last).toMillis();
                    if (age >= 0 && age < java.time.Duration.ofDays(1).toMillis()) return;
                }
                String next = dev.lumen.release.Updates.check(beta);
                Files.writeString(last, "");
                if (next != null) Platform.runLater(() -> {
                    if (config.shouldCheckUpdates() && beta == config.betaUpdates)
                        TrayManager.notify("Lumen " + next + " available",
                                "Open Settings → Advanced to review the update.");
                });
            } catch (Exception ignored) { /* Offline: retry on the next hourly tick. */ }
            finally { Platform.runLater(() -> checkingUpdates = false); }
        });
    }

    /**
     * Verifies the promises the launcher makes, once per launch: the shortcut is live, the
     * tray exists, the index loaded and the overlay is constructed. The marker is the first
     * thing to look at when someone reports "it didn't work".
     */
    private void selfTest() {
        HotkeyManager.Status hotkey = HotkeyManager.currentStatus();
        boolean tray = TrayManager.isInstalled();
        boolean overlayReady = overlay != null && overlay.isReady();
        boolean indexLoaded = index != null;
        boolean ok = hotkey.registered() && tray && overlayReady && indexLoaded;

        String line = "[self-test] " + (ok ? "ok" : "fail")
                + " hotkey=" + (hotkey.registered() ? hotkey.label() : "unavailable")
                + " tray=" + tray
                + " index=" + (index == null ? "none" : index.size())
                + " overlay=" + overlayReady;
        if (ok) {
            System.out.println(line);
        } else {
            System.err.println(line);
            if (!hotkey.registered()) {
                System.err.println("[self-test] no shortcut is live; use the tray icon");
            }
        }
    }

    /** Confirms the shortcut once, and always explains when the requested one was taken. */
    private void onHotkeyReady(String effective) {
        if (effective == null) {
            TrayManager.notify("Hotkey not available",
                    "Another app owns " + config.hotkey + ". Right-click the tray icon to open Lumen.");
            return;
        }

        boolean fellBack = !effective.replace(" ", "").equalsIgnoreCase(config.hotkey.replace(" ", ""));
        Path marker = Config.dataDir().resolve("hotkey-notified");
        if (fellBack || !Files.exists(marker)) {
            TrayManager.notify("Lumen is ready", effective + " opens the search bar");
            try {
                Files.writeString(marker, effective);
            } catch (IOException ignored) {
                // cosmetic only
            }
        }
    }

    private static void mark(String step) {
        if (System.getenv("LUMEN_TRACE") == null) {
            return;
        }
        long ms = ProcessHandle.current().info().startInstant()
                .map(start -> java.time.Duration.between(start, java.time.Instant.now()).toMillis())
                .orElse(-1L);
        System.out.println("[startup] " + step + " +" + ms + " ms");
    }

    // Serialize scans and coalesce changes made while a rebuild is already underway.
    private void rebuild() {
        if (stopped || firstRun) return;
        if (rebuilding) {
            rebuildQueued = true;
            return;
        }
        if (watcher != null) watcher.stop();
        rebuilding = true;
        indexed = locations();
        Thread.ofVirtual().name("reindex").start(() -> {
            try {
                indexer.rebuild();
            } finally {
                Platform.runLater(() -> {
                    rebuilding = false;
                    if (stopped) return;
                    if (rebuildQueued || !indexed.equals(locations())) {
                        rebuildQueued = false;
                        rebuild();
                        return;
                    }
                    watcher = new IndexWatcher(config, index,
                            () -> Platform.runLater(overlay::refreshIfVisible),
                            () -> Platform.runLater(this::rebuild));
                    watcher.start();
                    overlay.scheduleIdle();
                    overlay.refreshIfVisible();
                });
            }
        });
    }

    private void applySettings() {
        boolean setup = firstRun;
        if (firstRun) {
            firstRun = false;
            try {
                Files.writeString(Config.dataDir().resolve("first-run"), java.time.Instant.now().toString());
            } catch (IOException ignored) {}
        }
        Log.errorsOnly(config.errorsOnly);
        if (config.diskSearch != (disk != null)) {
            if (disk != null) disk.close();
            disk = config.diskSearch ? new DiskProvider(config, usage) : null;
            engine.replaceDisk(disk);
        }
        var aliases = new dev.lumen.providers.AliasProvider(Config.dataDir().resolve("aliases.json"));
        engine.replaceAliases(aliases);
        overlay.setAliases(aliases);
        if (setup || !indexed.equals(locations())) rebuild();
        overlay.refreshIfVisible();
        if (setup) Platform.runLater(overlay::show);
    }

    private void openSettings() {
        if (settingsWindow == null) {
            settingsWindow = new SettingsWindow(owner, config, index, usage, clipboardProvider);
            settingsWindow.onUpdateExit(this::quit);
            settingsWindow.contentProvider(content);
            settingsWindow.onSettingsChanged(overlay::updateAppearance, overlay::toggle);
            settingsWindow.indexStatus(() -> (rebuilding ? "Rebuilding…" : indexer.isTruncated()
                    ? "Item limit reached" : "Ready") + "\nDisk search · "
                    + (disk == null ? "Disabled" : disk.status()));
            settingsWindow.callbacks(this::rebuild, () -> {
                settingsWindow = null;
                overlay.scheduleIdle();
                applySettings();
            });
            if (firstRun) settingsWindow.welcome();
        }
        settingsWindow.show();
    }

    private void quit() {
        if (watcher != null) {
            watcher.stop();
        }
        HotkeyManager.uninstall();
        TrayManager.uninstall();
        stopProviders();
        usage.shutdown();
        index.flush();
        InstanceGuard.release();
        Platform.exit();
        System.exit(0);
    }

    /**
     * Relaunch through the app image. The instance lock is released first so the new process
     * can acquire it; in a development run there is no app image, so the tray item stays
     * disabled.
     */
    private void restart() {
        if (watcher != null) {
            watcher.stop();
        }
        String appPath = System.getProperty("jpackage.app-path");
        HotkeyManager.uninstall();
        TrayManager.uninstall();
        stopProviders();
        usage.shutdown();
        index.flush();
        InstanceGuard.release();
        if (appPath != null && !appPath.isBlank()) {
            try {
                new ProcessBuilder(appPath).start();
                System.out.println("[app] restarting from " + appPath);
            } catch (IOException e) {
                System.err.println("[app] restart failed: " + e.getMessage());
            }
        }
        Platform.exit();
        System.exit(0);
    }

    private void stopProviders() {
        stopped = true;
        content.close();
        if (watcher != null) watcher.stop();
        if (overlay != null) overlay.shutdown();
        if (disk != null) disk.close();
        if (clipboardProvider != null) clipboardProvider.shutdown();
        if (aiProvider != null) aiProvider.shutdown();
    }

    @Override
    public void stop() {
        HotkeyManager.uninstall();
        stopProviders();
        usage.shutdown();
        index.flush();
        InstanceGuard.release();
    }

    public static void main(String[] args) {
        Log.install();
        Log.setCrashListener(error -> TrayManager.notify("Lumen hit an error",
                "It is still running. Open the log or restart from the tray icon."));

        if (!InstanceGuard.tryAcquire()) {
            boolean opened = SingleInstance.requestShow();
            System.out.println(opened
                    ? "[instance] already running; asked it to show the search bar"
                    : "[instance] already running but did not respond (see lumen.log)");
            return;
        }

        launch(args);
    }
}
