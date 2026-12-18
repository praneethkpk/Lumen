package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.FuzzyMatcher;
import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;
import dev.lumen.core.SearchQuery;
import dev.lumen.core.SearchText;
import dev.lumen.platform.ShellLauncher;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Quick system commands provider.
 *
 * <p>Provides common system actions like lock, sleep, restart, etc. Results appear when the user
 * types a command prefix such as {@code cmd}, {@code run}, or {@code do}.
 * Supports user-defined custom commands from config.
 */
public final class CommandProvider implements Provider {

    private static final int BASE_SCORE = 8000; // High enough to beat files, below calc

    private final Config config;
    private static final Path WINDOWS = Path.of(System.getenv("SystemRoot"));
    private static final Path SYSTEM = WINDOWS.resolve("System32");
    private static final List<Command> BUILT_INS = buildBuiltInCommands();

    public CommandProvider(Config config) {
        this.config = config;
    }

    private static List<Command> buildBuiltInCommands() {
        var list = new ArrayList<>(List.of(
                new Command("lock", "Lock workstation", "Win+L",
                        () -> Session.INSTANCE.LockWorkStation()),
                new Command("sleep", "Put computer to sleep", "Sleep",
                        () -> Power.INSTANCE.SetSuspendState((byte) 0, (byte) 0, (byte) 0) != 0),
                new Command("hibernate", "Hibernate computer",
                        "Hibernate", () -> runCmd("shutdown.exe", "/h")),
                new Command("restart", "Restart computer",
                        "Restart", () -> runCmd("shutdown.exe", "/r", "/t", "0")),
                new Command("shutdown", "Shut down computer",
                        "Shutdown", () -> runCmd("shutdown.exe", "/s", "/t", "0")),
                new Command("signout", "Sign out current user",
                        "Sign out", () -> runCmd("shutdown.exe", "/l")),
                new Command("updates", "Open Windows Update settings",
                        "Updates", () -> ShellLauncher.open("ms-settings:windowsupdate")),
                new Command("hosts", "Edit hosts file (admin)",
                        "Hosts", () -> runAdmin("notepad.exe", "\"" + SYSTEM.resolve("drivers/etc/hosts") + "\"")),
                new Command("flushdns", "Flush DNS cache",
                        "Flush DNS", () -> runAdmin("ipconfig.exe", "/flushdns")),
                new Command("recycle", "Empty Recycle Bin", "Empty bin",
                        () -> Recycle.INSTANCE.SHEmptyRecycleBinW(null, null, 1) == 0),
                new Command("temp", "Open temp folder",
                        "Temp", () -> ShellLauncher.open(System.getProperty("java.io.tmpdir"))),
                new Command("prefetch", "Open prefetch folder",
                        "Prefetch", () -> ShellLauncher.open(WINDOWS.resolve("Prefetch").toString())),
                new Command("cmd", "Open Command Prompt",
                        "CMD", () -> runCmd("cmd.exe")),
                new Command("admin", "Open Command Prompt (Admin)",
                        "Admin", () -> runAdmin("cmd.exe")),
                new Command("powershell", "Open PowerShell",
                        "PowerShell", () -> runCmd("powershell.exe")),
                new Command("psadmin", "Open PowerShell (Admin)",
                        "PS Admin", () -> runAdmin("powershell.exe")),
                new Command("taskmgr", "Open Task Manager",
                        "TaskMgr", () -> runCmd("taskmgr.exe")),
                new Command("control", "Open Control Panel",
                        "Control", () -> runCmd("control.exe")),
                new Command("settings", "Open Windows Settings",
                        "Settings", () -> ShellLauncher.open("ms-settings:")),
                new Command("explorer", "Open File Explorer", "Explorer",
                        () -> ShellLauncher.open(WINDOWS.resolve("explorer.exe").toString())),
                new Command("network", "Open Network Connections",
                        "Network", () -> runCmd("ncpa.cpl")),
                new Command("firewall", "Open Windows Firewall",
                        "Firewall", () -> runCmd("firewall.cpl")),
                new Command("devices", "Open Device Manager",
                        "Devices", () -> runCmd("devmgmt.msc")),
                new Command("services", "Open Services",
                        "Services", () -> runCmd("services.msc")),
                new Command("diskmgmt", "Open Disk Management",
                        "Disk Mgmt", () -> runCmd("diskmgmt.msc")),
                new Command("eventvwr", "Open Event Viewer",
                        "Events", () -> runCmd("eventvwr.msc")),
                new Command("regedit", "Open Registry Editor",
                        "RegEdit", () -> runAdmin("regedit.exe")),
                new Command("gpedit", "Open Group Policy Editor",
                        "GPO", () -> runCmd("gpedit.msc")),
                new Command("sysdm", "Open System Properties",
                        "System", () -> runCmd("sysdm.cpl")),
                new Command("appwiz", "Open Programs and Features",
                        "Programs", () -> runCmd("appwiz.cpl")),
                new Command("desk", "Show Desktop", "Desktop",
                        () -> ShellLauncher.open("shell:::{3080F90D-D7AD-11D9-BD98-0000947B0257}")),
                new Command("clipboard", "Open Windows clipboard settings", "Clipboard",
                        () -> ShellLauncher.open("ms-settings:clipboard"))
        ));
        try (var in = CommandProvider.class.getResourceAsStream("/commands.json")) {
            for (var spec : dev.lumen.util.Json.mapper().readTree(in)) {
                String name = spec.required("name").asText();
                String action = spec.required("action").asText();
                var aliases = new ArrayList<String>();
                spec.path("aliases").forEach(a -> aliases.add(a.asText()));
                list.add(new Command(name, spec.required("description").asText(), String.join(" · ", aliases),
                        () -> dev.lumen.platform.DesktopActions.run(action), spec.path("confirm").asBoolean(),
                        spec.path("icon").asText(), action));
            }
        } catch (java.io.IOException | RuntimeException e) {
            System.err.println("[commands] Could not load command registry");
        }
        return List.copyOf(list);
    }

    private interface Session extends com.sun.jna.win32.StdCallLibrary {
        Session INSTANCE = com.sun.jna.Native.load("user32", Session.class);
        boolean LockWorkStation();
    }

    private interface Power extends com.sun.jna.win32.StdCallLibrary {
        Power INSTANCE = com.sun.jna.Native.load("powrprof", Power.class);
        byte SetSuspendState(byte hibernate, byte force, byte disableWake);
    }

    private interface Recycle extends com.sun.jna.win32.StdCallLibrary {
        Recycle INSTANCE = com.sun.jna.Native.load("shell32", Recycle.class);
        int SHEmptyRecycleBinW(com.sun.jna.Pointer window, com.sun.jna.WString root, int flags);
    }

    public record Command(String name, String description, String shortcut, BooleanSupplier action,
                          boolean confirm, String icon, String actionId) {
        public Command(String name, String description, String shortcut, BooleanSupplier action) {
            this(name, description, shortcut, action, false, "", name);
        }
        public boolean requiresConfirmation() {
            return confirm || switch (name) {
                case "lock", "sleep", "hibernate", "restart", "shutdown", "signout", "recycle",
                        "flushdns", "admin", "psadmin", "hosts", "regedit" -> true;
                default -> false;
            };
        }
    }

    public static java.util.Optional<Command> find(String id) {
        return BUILT_INS.stream().filter(command -> command.name().equals(id)).findFirst();
    }

    @Override
    public String id() {
        return "commands";
    }

    @Override
    public List<String> aliases() {
        return List.of("cmd", "run", "do", "action", "actions", "command", "commands", "sys", "system");
    }

    @Override
    public Set<ItemKind> aliasKinds(String alias) {
        return Set.of(ItemKind.COMMAND);
    }

    @Override
    public int minQueryLength() {
        return 1;
    }

    @Override
    public int order() {
        return 25; // Between WindowProvider (30) and EverythingProvider (20)
    }

    @Override
    public List<Hit> search(String query) {
        return search(SearchQuery.parse(query));
    }

    @Override
    public List<Hit> search(SearchQuery query) {
        List<String> tokens = query.tokens();
        boolean explicitAlias = query.kinds().contains(ItemKind.COMMAND);

        if (!explicitAlias) return List.of();
        // If explicit alias with no tokens, show all commands
        if (explicitAlias && tokens.isEmpty()) {
            return buildAllCommands();
        }

        List<Hit> hits = new ArrayList<>();

        // Built-in commands with fuzzy scoring
        for (Command cmd : BUILT_INS) {
            int score = scoreCommand(cmd, tokens);
            if (score >= 0) {
                String subtitle = cmd.description() + (cmd.shortcut().isEmpty() ? "" : "  ·  " + cmd.shortcut());
                IndexItem item = new IndexItem(cmd.name(), subtitle, cmd.name(), ItemKind.COMMAND);
                hits.add(new Hit(item, BASE_SCORE + score));
            }
        }

        // Custom user-defined commands with fuzzy scoring
        if (config.customCommands != null) {
            for (Map.Entry<String, String> entry : config.customCommands.entrySet()) {
                String name = entry.getKey();
                String cmdline = entry.getValue();
                if (name == null || name.isBlank() || cmdline == null || cmdline.isBlank()) continue;
                int score = scoreCustomCommand(name, cmdline, tokens);
                if (score >= 0) {
                    String subtitle = "Custom command · " + cmdline;
                    IndexItem item = new IndexItem(name, subtitle, "custom:" + cmdline, ItemKind.COMMAND);
                    hits.add(new Hit(item, BASE_SCORE + score));
                }
            }
        }

        // Sort by score descending
        hits.sort((a, b) -> Integer.compare(b.score(), a.score()));

        return hits.size() > 20 ? hits.subList(0, 20) : hits;
    }

    private List<Hit> buildAllCommands() {
        List<Hit> hits = new ArrayList<>();
        for (Command cmd : BUILT_INS) {
            String subtitle = cmd.description() + (cmd.shortcut().isEmpty() ? "" : "  ·  " + cmd.shortcut());
            IndexItem item = new IndexItem(cmd.name(), subtitle, cmd.name(), ItemKind.COMMAND);
            hits.add(new Hit(item, BASE_SCORE));
        }
        if (config.customCommands != null) {
            for (Map.Entry<String, String> entry : config.customCommands.entrySet()) {
                String name = entry.getKey();
                String cmdline = entry.getValue();
                if (name == null || name.isBlank() || cmdline == null || cmdline.isBlank()) continue;
                String subtitle = "Custom command · " + cmdline;
                IndexItem item = new IndexItem(name, subtitle, "custom:" + cmdline, ItemKind.COMMAND);
                hits.add(new Hit(item, BASE_SCORE));
            }
        }
        return hits;
    }

    private int scoreCommand(Command cmd, List<String> tokens) {
        if (tokens.isEmpty()) {
            return 0;
        }

        int totalScore = 0;
        String nameLower = cmd.name().toLowerCase();
        String descLower = cmd.description().toLowerCase();
        String shortcutLower = cmd.shortcut().toLowerCase();
        String nameAcronym = SearchText.acronym(nameLower);

        for (String token : tokens) {
            String t = token.toLowerCase();

            // Try exact matches first
            if (nameLower.equals(t) || descLower.equals(t) || shortcutLower.equals(t)) {
                totalScore += 5000;
                continue;
            }

            // Check prefixes
            if (nameLower.startsWith(t) || descLower.startsWith(t) || shortcutLower.startsWith(t)) {
                totalScore += 2000;
                continue;
            }

            // Check word prefixes
            boolean wordPrefix = false;
            for (String field : new String[]{nameLower, descLower, shortcutLower}) {
                int idx = field.indexOf(t);
                while (idx >= 0) {
                    if (idx == 0 || !Character.isLetterOrDigit(field.charAt(idx - 1))) {
                        wordPrefix = true;
                        break;
                    }
                    idx = field.indexOf(t, idx + 1);
                }
                if (wordPrefix) break;
            }
            if (wordPrefix) {
                totalScore += 1000;
                continue;
            }

            // Check contains
            if (nameLower.contains(t) || descLower.contains(t) || shortcutLower.contains(t)) {
                totalScore += 500;
                continue;
            }

            // Try fuzzy match on name and description
            int fuzzy = FuzzyMatcher.scoreToken(t, nameLower, nameAcronym, "");
            if (fuzzy < 0) {
                fuzzy = FuzzyMatcher.scoreToken(t, descLower, SearchText.acronym(descLower), "");
            }
            if (fuzzy < 0) {
                return -1; // Token doesn't match
            }
            totalScore += fuzzy;
        }

        return totalScore;
    }

    private int scoreCustomCommand(String name, String cmdline, List<String> tokens) {
        if (tokens.isEmpty()) {
            return 0;
        }

        int totalScore = 0;
        String nameLower = name.toLowerCase();
        String nameAcronym = SearchText.acronym(nameLower);

        for (String token : tokens) {
            String t = token.toLowerCase();

            if (nameLower.equals(t)) {
                totalScore += 5000;
                continue;
            }

            if (nameLower.startsWith(t)) {
                totalScore += 2000;
                continue;
            }

            // Word prefix check
            int idx = nameLower.indexOf(t);
            boolean wordPrefix = false;
            while (idx >= 0) {
                if (idx == 0 || !Character.isLetterOrDigit(nameLower.charAt(idx - 1))) {
                    wordPrefix = true;
                    break;
                }
                idx = nameLower.indexOf(t, idx + 1);
            }
            if (wordPrefix) {
                totalScore += 1000;
                continue;
            }

            if (nameLower.contains(t)) {
                totalScore += 500;
                continue;
            }

            int fuzzy = FuzzyMatcher.scoreToken(t, nameLower, nameAcronym, "");
            if (fuzzy < 0) {
                return -1;
            }
            totalScore += fuzzy;
        }

        return totalScore;
    }

    @Override
    public List<Hit> initial() {
        return List.of();
    }

    private static Path executable(String target) {
        return switch (target) {
            case "powershell.exe" -> SYSTEM.resolve("WindowsPowerShell/v1.0/powershell.exe");
            case "regedit.exe" -> WINDOWS.resolve(target);
            default -> SYSTEM.resolve(target);
        };
    }

    private static boolean runCmd(String target, String... args) {
        return ShellLauncher.open(executable(target).toString(), String.join(" ", args));
    }

    private static boolean runAdmin(String target, String... args) {
        return ShellLauncher.openAsAdmin(executable(target).toString(), String.join(" ", args));
    }
}
