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
 * Terminal launcher provider.
 *
 * <p>Launches terminals (Windows Terminal, cmd, PowerShell, Git Bash, etc.) and optionally
 * runs commands in them. Results appear when the user types {@code term}, {@code terminal},
 * {@code shell}, or {@code wt} prefix, or when the query matches a terminal name.
 */
public final class TerminalProvider implements Provider {

    private static final int BASE_SCORE = 7500; // Below commands, above web

    private final Config config;
    private final List<Terminal> terminals;

    public TerminalProvider(Config config) {
        this.config = config;
        this.terminals = buildTerminals();
    }

    private List<Terminal> buildTerminals() {
        List<Terminal> list = new ArrayList<>();

        // Windows Terminal (modern, recommended)
        if (isWindowsTerminalAvailable()) {
            list.add(new Terminal(
                    "wt",
                    "Windows Terminal",
                    "Modern terminal with tabs, panes, profiles",
                    "wt",
                    List.of("wt", "windows terminal", "terminal"),
                    () -> runCmd(List.of("wt.exe")),
                    (cmd) -> runWindowsTerminalCommand(cmd)
            ));
        }

        // Command Prompt
        list.add(new Terminal(
                "cmd",
                "Command Prompt",
                "Classic Windows command interpreter",
                "cmd.exe",
                List.of("cmd", "command prompt", "dos"),
                () -> runCmd(List.of("cmd.exe")),
                (cmd) -> runCmd(List.of("cmd.exe", "/k", cmd))
        ));

        // PowerShell
        list.add(new Terminal(
                "powershell",
                "PowerShell",
                "Windows PowerShell 5.1",
                "powershell.exe",
                List.of("ps", "powershell", "ps5"),
                () -> runCmd(List.of("powershell.exe")),
                (cmd) -> runCmd(List.of("powershell.exe", "-NoExit", "-Command", cmd))
        ));

        // PowerShell 7+ (if installed)
        if (isPowerShell7Available()) {
            list.add(new Terminal(
                    "pwsh",
                    "PowerShell 7+",
                    "Cross-platform PowerShell (Core)",
                    "pwsh.exe",
                    List.of("pwsh", "ps7", "powershell 7", "powershell core"),
                    () -> runCmd(List.of("pwsh.exe")),
                    (cmd) -> runCmd(List.of("pwsh.exe", "-NoExit", "-Command", cmd))
            ));
        }

        // Git Bash (if installed)
        if (isGitBashAvailable()) {
            list.add(new Terminal(
                    "gitbash",
                    "Git Bash",
                    "Bash terminal from Git for Windows",
                    "bash.exe",
                    List.of("bash", "git bash", "git-bash"),
                    () -> {
                        String programFiles = System.getenv("ProgramFiles");
                        String bashPath = programFiles != null ? programFiles + "\\Git\\bin\\bash.exe" : "bash.exe";
                        return runCmd(List.of(bashPath, "--login", "-i"));
                    },
                    (cmd) -> runGitBashCommand(cmd)
            ));
        }

        // WSL (if installed)
        if (isWslAvailable()) {
            list.add(new Terminal(
                    "wsl",
                    "WSL",
                    "Windows Subsystem for Linux",
                    "wsl.exe",
                    List.of("wsl", "ubuntu", "linux"),
                    () -> runCmd(List.of("wsl.exe")),
                    (cmd) -> runCmd(List.of("wsl.exe", "-e", "bash", "-c", cmd))
            ));
        }

        return list;
    }

    record Terminal(
            String id,
            String name,
            String description,
            String executable,
            List<String> aliases,
            java.util.function.Supplier<Runnable> launcher,
            java.util.function.Function<String, Runnable> commandRunner
    ) {}

    @Override
    public String id() {
        return "terminal";
    }

    @Override
    public List<String> aliases() {
        return List.of("term", "terminal", "shell", "wt", "cmd", "ps", "powershell", "bash", "wsl");
    }

    @Override
    public Set<ItemKind> aliasKinds(String alias) {
        return Set.of(ItemKind.TERMINAL);
    }

    @Override
    public int minQueryLength() {
        return 1;
    }

    @Override
    public int order() {
        return 20; // Between CommandProvider (25) and WindowProvider (30)
    }

    @Override
    public List<Hit> search(String query) {
        return search(SearchQuery.parse(query));
    }

    @Override
    public List<Hit> search(SearchQuery query) {
        List<String> tokens = query.tokens();
        boolean explicitAlias = query.kinds().contains(ItemKind.TERMINAL);

        // If explicit alias with no tokens, show all terminals
        if (explicitAlias && tokens.isEmpty()) {
            return buildAllTerminals();
        }

        List<Hit> hits = new ArrayList<>();

        for (Terminal term : terminals) {
            int score = scoreTerminal(term, tokens);
            if (score >= 0) {
                String subtitle = term.description();
                IndexItem item = new IndexItem(term.name(), subtitle, term.id(), ItemKind.TERMINAL);
                hits.add(new Hit(item, BASE_SCORE + score));
            }
        }

        // Sort by score descending
        hits.sort((a, b) -> Integer.compare(b.score(), a.score()));

        return hits.size() > 10 ? hits.subList(0, 10) : hits;
    }

    private List<Hit> buildAllTerminals() {
        List<Hit> hits = new ArrayList<>();
        for (Terminal term : terminals) {
            String subtitle = term.description();
            IndexItem item = new IndexItem(term.name(), subtitle, term.id(), ItemKind.TERMINAL);
            hits.add(new Hit(item, BASE_SCORE));
        }
        return hits;
    }

    private int scoreTerminal(Terminal term, List<String> tokens) {
        if (tokens.isEmpty()) {
            return 0;
        }

        int totalScore = 0;
        String nameLower = term.name().toLowerCase();
        String idLower = term.id().toLowerCase();
        String descLower = term.description().toLowerCase();
        String nameAcronym = SearchText.acronym(nameLower);

        for (String token : tokens) {
            String t = token.toLowerCase();

            // Exact matches
            if (nameLower.equals(t) || idLower.equals(t)) {
                totalScore += 5000;
                continue;
            }

            // Check aliases
            boolean aliasMatch = false;
            for (String alias : term.aliases()) {
                if (alias.toLowerCase().equals(t) || alias.toLowerCase().startsWith(t)) {
                    aliasMatch = true;
                    break;
                }
            }
            if (aliasMatch) {
                totalScore += 3000;
                continue;
            }

            // Prefix matches
            if (nameLower.startsWith(t) || idLower.startsWith(t)) {
                totalScore += 2000;
                continue;
            }

            // Word prefix in name or description
            boolean wordPrefix = false;
            for (String field : new String[]{nameLower, descLower}) {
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

            // Contains
            if (nameLower.contains(t) || idLower.contains(t) || descLower.contains(t)) {
                totalScore += 500;
                continue;
            }

            // Fuzzy match
            int fuzzy = FuzzyMatcher.scoreToken(t, nameLower, nameAcronym, "");
            if (fuzzy < 0) {
                fuzzy = FuzzyMatcher.scoreToken(t, descLower, SearchText.acronym(descLower), "");
            }
            if (fuzzy < 0) {
                return -1;
            }
            totalScore += fuzzy;
        }

        return totalScore;
    }

    private boolean isWindowsTerminalAvailable() {
        try {
            // Check for Windows Terminal in common locations
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null) {
                String wtPath = localAppData + "\\Microsoft\\WindowsApps\\wt.exe";
                if (java.nio.file.Files.exists(java.nio.file.Path.of(wtPath))) {
                    return true;
                }
            }
            // Also check via where command
            Process p = new ProcessBuilder("where", "wt.exe").start();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isPowerShell7Available() {
        try {
            Process p = new ProcessBuilder("where", "pwsh.exe").start();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isGitBashAvailable() {
        try {
            String programFiles = System.getenv("ProgramFiles");
            if (programFiles != null) {
                String bashPath = programFiles + "\\Git\\bin\\bash.exe";
                if (java.nio.file.Files.exists(java.nio.file.Path.of(bashPath))) {
                    return true;
                }
            }
            String programFilesX86 = System.getenv("ProgramFiles(x86)");
            if (programFilesX86 != null) {
                String bashPath = programFilesX86 + "\\Git\\bin\\bash.exe";
                if (java.nio.file.Files.exists(java.nio.file.Path.of(bashPath))) {
                    return true;
                }
            }
            Process p = new ProcessBuilder("where", "bash.exe").start();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isWslAvailable() {
        try {
            Process p = new ProcessBuilder("where", "wsl.exe").start();
            return p.waitFor() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static Runnable runCmd(List<String> args) {
        return () -> {
            try {
                new ProcessBuilder(args).start();
            } catch (Exception e) {
                System.err.println("[terminal] failed to run " + String.join(" ", args) + ": " + e.getMessage());
            }
        };
    }

    private void runWindowsTerminal(List<String> args) {
        runCmd(List.of("wt.exe")).run();
    }

    private Runnable runWindowsTerminalCommand(String cmd) {
        return runCmd(List.of("wt.exe", "-d", ".", "powershell.exe", "-NoExit", "-Command", cmd));
    }

    private void runGitBash(List<String> args) {
        String programFiles = System.getenv("ProgramFiles");
        String bashPath = programFiles != null ? programFiles + "\\Git\\bin\\bash.exe" : "bash.exe";
        runCmd(List.of(bashPath)).run();
    }

    private Runnable runGitBashCommand(String cmd) {
        String programFiles = System.getenv("ProgramFiles");
        String bashPath = programFiles != null ? programFiles + "\\Git\\bin\\bash.exe" : "bash.exe";
        return runCmd(List.of(bashPath, "--login", "-i", "-c", cmd + "; exec bash"));
    }
}