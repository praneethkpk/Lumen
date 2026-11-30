package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.FuzzyMatcher;
import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;
import dev.lumen.core.SearchQuery;
import dev.lumen.core.SearchText;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Quick system commands provider.
 *
 * <p>Provides common system actions like lock, sleep, restart, etc. Results appear when the user
 * types {@code cmd}, {@code run}, or {@code do} prefix, or when the query matches a command name.
 * Supports user-defined custom commands from config.
 */
public final class CommandProvider implements Provider {

    private static final int BASE_SCORE = 8000; // High enough to beat files, below calc

    private final Config config;
    private final List<Command> builtInCommands;

    public CommandProvider(Config config) {
        this.config = config;
        this.builtInCommands = buildBuiltInCommands();
    }

    private List<Command> buildBuiltInCommands() {
        return List.of(
                new Command("lock", "Lock workstation",
                        "Win+L", () -> runCmd("rundll32.exe", "user32.dll,LockWorkStation")),
                new Command("sleep", "Put computer to sleep",
                        "Sleep", () -> runCmd("rundll32.exe", "powrprof.dll,SetSuspendState", "0", "1", "0")),
                new Command("hibernate", "Hibernate computer",
                        "Hibernate", () -> runCmd("shutdown.exe", "/h")),
                new Command("restart", "Restart computer",
                        "Restart", () -> runCmd("shutdown.exe", "/r", "/t", "0")),
                new Command("shutdown", "Shut down computer",
                        "Shutdown", () -> runCmd("shutdown.exe", "/s", "/t", "0")),
                new Command("signout", "Sign out current user",
                        "Sign out", () -> runCmd("shutdown.exe", "/l")),
                new Command("updates", "Open Windows Update settings",
                        "Updates", () -> runCmd("ms-settings:windowsupdate")),
                new Command("hosts", "Edit hosts file (admin)",
                        "Hosts", () -> runAdmin("notepad.exe", "C:\\Windows\\System32\\drivers\\etc\\hosts")),
                new Command("flushdns", "Flush DNS cache",
                        "Flush DNS", () -> runAdmin("ipconfig.exe", "/flushdns")),
                new Command("recycle", "Empty Recycle Bin",
                        "Empty bin", () -> runCmd("powershell.exe", "-Command", "Clear-RecycleBin -Force -ErrorAction SilentlyContinue")),
                new Command("temp", "Open temp folder",
                        "Temp", () -> runCmd("explorer.exe", "%TEMP%")),
                new Command("prefetch", "Open prefetch folder",
                        "Prefetch", () -> runAdmin("explorer.exe", "C:\\Windows\\Prefetch")),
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
                        "Settings", () -> runCmd("ms-settings:")),
                new Command("explorer", "Restart Windows Explorer",
                        "Restart Explorer", () -> {
                            runCmd("taskkill.exe", "/f", "/im", "explorer.exe");
                            runCmd("explorer.exe");
                        }),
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
                new Command("desk", "Show Desktop",
                        "Desktop", () -> runCmd("explorer.exe", "shell:::{3080F90D-D7AD-11D9-BD98-0000947B0257}")),
                new Command("clipboard", "Open Clipboard History",
                        "Clipboard", () -> runCmd("cmd.exe", "/c", "echo off | clip"))
        );
    }

    record Command(String name, String description, String shortcut, Runnable action) {}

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

        // If explicit alias with no tokens, show all commands
        if (explicitAlias && tokens.isEmpty()) {
            return buildAllCommands();
        }

        List<Hit> hits = new ArrayList<>();

        // Built-in commands with fuzzy scoring
        for (Command cmd : builtInCommands) {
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
                int score = scoreCustomCommand(name, cmdline, tokens);
                if (score >= 0) {
                    String subtitle = "Custom command · " + cmdline;
                    IndexItem item = new IndexItem(name, subtitle, name, ItemKind.COMMAND);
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
        for (Command cmd : builtInCommands) {
            String subtitle = cmd.description() + (cmd.shortcut().isEmpty() ? "" : "  ·  " + cmd.shortcut());
            IndexItem item = new IndexItem(cmd.name(), subtitle, cmd.name(), ItemKind.COMMAND);
            hits.add(new Hit(item, BASE_SCORE));
        }
        if (config.customCommands != null) {
            for (Map.Entry<String, String> entry : config.customCommands.entrySet()) {
                String name = entry.getKey();
                String cmdline = entry.getValue();
                String subtitle = "Custom command · " + cmdline;
                IndexItem item = new IndexItem(name, subtitle, name, ItemKind.COMMAND);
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

    private static void runCmd(String... args) {
        try {
            new ProcessBuilder(args).start();
        } catch (Exception e) {
            System.err.println("[command] failed to run " + String.join(" ", args) + ": " + e.getMessage());
        }
    }

    private static void runAdmin(String... args) {
        try {
            String[] rest = args.length > 1 ? java.util.Arrays.copyOfRange(args, 1, args.length) : new String[0];
            ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-Command",
                    "Start-Process -FilePath '" + args[0] + "' -ArgumentList '" +
                            String.join(" ", rest).replace("'", "''") +
                            "' -Verb RunAs");
            pb.start();
        } catch (Exception e) {
            System.err.println("[command] failed to run admin " + String.join(" ", args) + ": " + e.getMessage());
        }
    }
}