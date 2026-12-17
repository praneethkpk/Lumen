package dev.lumen.providers;

import dev.lumen.core.FuzzyMatcher;
import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;
import dev.lumen.core.SearchQuery;
import dev.lumen.core.SearchText;
import dev.lumen.platform.ShellLauncher;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Terminal launcher provider.
 *
 * <p>Search installed terminals by name or browse them with term, terminal or shell.
 * Only known executable IDs can be launched. Query text is never passed to a shell.
 */
public final class TerminalProvider implements Provider {

    private static final int BASE_SCORE = 7500; // Below commands, above web

    private static final List<Terminal> terminals = buildTerminals();

    record Terminal(String id, String name, String description, Path executable, List<String> aliases) {}

    private static List<Terminal> buildTerminals() {
        List<Terminal> list = new ArrayList<>();
        Path system = Path.of(System.getenv("SystemRoot"), "System32");
        list.add(new Terminal("cmd", "Command Prompt", "Windows command interpreter",
                system.resolve("cmd.exe"), List.of("cmd", "dos")));
        list.add(new Terminal("powershell", "PowerShell", "Windows PowerShell",
                system.resolve("WindowsPowerShell/v1.0/powershell.exe"), List.of("ps", "ps5")));
        addInstalled(list, "wt", "Windows Terminal", "LOCALAPPDATA", "Microsoft/WindowsApps/wt.exe");
        addInstalled(list, "pwsh", "PowerShell 7", "ProgramFiles", "PowerShell/7/pwsh.exe", "ps7");
        addInstalled(list, "gitbash", "Git Bash", "ProgramFiles", "Git/git-bash.exe", "bash");
        addInstalled(list, "gitbash", "Git Bash", "ProgramFiles(x86)", "Git/git-bash.exe", "bash");
        addInstalled(list, "gitbash", "Git Bash", "LOCALAPPDATA", "Programs/Git/git-bash.exe", "bash");
        addInstalled(list, "wsl", "WSL", "SystemRoot", "System32/wsl.exe", "linux", "ubuntu");
        return List.copyOf(list);
    }

    private static void addInstalled(List<Terminal> list, String id, String name, String base,
                                     String relative, String... aliases) {
        String root = System.getenv(base);
        if (root == null || list.stream().anyMatch(t -> t.id().equals(id))) return;
        Path executable = Path.of(root, relative);
        if (Files.exists(executable, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            list.add(new Terminal(id, name, "Terminal", executable, List.of(aliases)));
        }
    }

    public static java.util.Optional<Path> executable(String id) {
        return terminals.stream().filter(t -> t.id().equals(id)).map(Terminal::executable).findFirst();
    }

    public static boolean launch(String id) {
        return executable(id).map(path -> ShellLauncher.open(path.toString())).orElse(false);
    }

    @Override
    public boolean background() { return false; }

    @Override
    public String id() {
        return "terminal";
    }

    @Override
    public List<String> aliases() {
        return List.of("term", "terminal", "shell");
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

        if (!explicitAlias && (!query.kinds().isEmpty() || tokens.isEmpty())) return List.of();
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

}
