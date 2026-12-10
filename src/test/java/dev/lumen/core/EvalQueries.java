package dev.lumen.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Labeled judgment set for the synthetic corpus.
 *
 * <p>Each judgment has a query, the set of relevant paths (matched by containment against
 * the lowercased entry path) and relevant titles (matched by containment against the
 * lowercased entry title). These are hand-labeled against {@link SyntheticCorpus#build()}.
 *
 * <p>The corpus contains:
 * <ul>
 *   <li>240 apps: "Visual Studio Code", "Google Chrome", "Firefox", "Notifier", "Calculator",
 *       "Terminal", "PowerShell", "Spotify", "Slack", "Discord", "Steam", "Task Manager",
 *       "Settings", "Paint", "Snipping Tool" (each with version 0-15)</li>
 *   <li>119,760 files: "report X.txt" (X >= 240) in 200 folders</li>
 * </ul>
 */
public final class EvalQueries {

    private EvalQueries() {
    }

    /** Returns the full query set for synthetic-corpus evaluation. ~100 labeled queries for ranking evaluation. */
    public static List<QueryJudgment> synthetic() {
        return List.of(
                // --- app queries (18 apps) ---
                QueryJudgment.byTitle("chrome", List.of("google chrome")),
                QueryJudgment.byTitle("vsc", List.of("visual studio code")),
                QueryJudgment.byTitle("notepad", List.of("notepad")),
                QueryJudgment.byTitle("calculator", List.of("calculator")),
                QueryJudgment.byTitle("calc", List.of("calculator")),
                QueryJudgment.byTitle("terminal", List.of("terminal")),
                QueryJudgment.byTitle("powershell", List.of("powershell")),
                QueryJudgment.byTitle("slack", List.of("slack")),
                QueryJudgment.byTitle("spotify", List.of("spotify")),
                QueryJudgment.byTitle("discord", List.of("discord")),
                QueryJudgment.byTitle("steam", List.of("steam")),
                QueryJudgment.byTitle("firefox", List.of("firefox")),
                QueryJudgment.byTitle("paint", List.of("paint")),
                QueryJudgment.byTitle("snip", List.of("snipping tool")),
                QueryJudgment.byTitle("task manager", List.of("task manager")),
                QueryJudgment.byTitle("settings", List.of("settings")),
                QueryJudgment.byTitle("google chrome", List.of("google chrome")),
                QueryJudgment.byTitle("vs code", List.of("visual studio code")),

                // --- partial / typo queries ---
                QueryJudgment.byTitle("chr", List.of("google chrome")),
                QueryJudgment.byTitle("vis", List.of("visual studio code")),
                QueryJudgment.byTitle("fire", List.of("firefox")),
                QueryJudgment.byTitle("not", List.of("notepad")),
                QueryJudgment.byTitle("calcul", List.of("calculator")),
                QueryJudgment.byTitle("calc", List.of("calculator")),
                QueryJudgment.byTitle("term", List.of("terminal")),
                QueryJudgment.byTitle("pows", List.of("powershell")),
                QueryJudgment.byTitle("slk", List.of("slack")),
                QueryJudgment.byTitle("chrom", List.of("google chrome")),
                QueryJudgment.byTitle("notpad", List.of("notepad")),
                QueryJudgment.byTitle("discrd", List.of("discord")),
                QueryJudgment.byTitle("firefo", List.of("firefox")),
                QueryJudgment.byTitle("terminl", List.of("terminal")),

                // --- short queries ---
                QueryJudgment.byTitle("c", List.of("calculator")),
                QueryJudgment.byTitle("g", List.of("google chrome")),
                QueryJudgment.byTitle("v", List.of("visual studio code")),
                QueryJudgment.byTitle("n", List.of("notepad")),
                QueryJudgment.byTitle("s", List.of("slack", "spotify")),

                // --- file queries (report files exist in corpus) ---
                QueryJudgment.byTitle("report", List.of("report")),

                // --- extension filter queries (report*.pdf and report*.txt exist) ---
                QueryJudgment.byTitle("report ext:pdf", List.of("report")),
                QueryJudgment.byTitle("report ext:txt", List.of("report")),

                // --- path hint queries (folder items exist in corpus) ---
                QueryJudgment.byTitle("in:folder1 report", List.of("report")),
                QueryJudgment.byTitle("in:folder50 report", List.of("report")),
                QueryJudgment.byTitle("in:folder100 report", List.of("report")),
                QueryJudgment.byTitle("in:folder199 report", List.of("report")),

                // --- complex queries with exclusions ---
                QueryJudgment.byTitle("report -draft", List.of("report")),

                // --- multi-token queries ---
                QueryJudgment.byTitle("visual studio", List.of("visual studio code")),
                QueryJudgment.byTitle("google chrome", List.of("google chrome")),
                QueryJudgment.byTitle("task manager", List.of("task manager")),
                QueryJudgment.byTitle("snipping tool", List.of("snipping tool")),
                QueryJudgment.byTitle("power shell", List.of("powershell")),

                // --- app alias routing (matches paths with "app" in them) ---
                QueryJudgment.of("apps chrome", List.of("c:\\apps\\app"), List.of("google chrome")),
                QueryJudgment.of("apps terminal", List.of("c:\\apps\\app"), List.of("terminal")),
                QueryJudgment.of("apps powershell", List.of("c:\\apps\\app"), List.of("powershell")),
                QueryJudgment.of("apps slack", List.of("c:\\apps\\app"), List.of("slack")),
                QueryJudgment.of("apps spotify", List.of("c:\\apps\\app"), List.of("spotify")),
                QueryJudgment.of("apps calculator", List.of("c:\\apps\\app"), List.of("calculator")),
                QueryJudgment.of("apps firefox", List.of("c:\\apps\\app"), List.of("firefox")),
                QueryJudgment.of("apps discord", List.of("c:\\apps\\app"), List.of("discord")),
                QueryJudgment.of("apps steam", List.of("c:\\apps\\app"), List.of("steam")),
                QueryJudgment.of("apps notepad", List.of("c:\\apps\\app"), List.of("notepad")),

                // --- additional edge cases ---
                QueryJudgment.byTitle("vscode", List.of("visual studio code")),
                QueryJudgment.byTitle("snipping", List.of("snipping tool")),
                QueryJudgment.byTitle("task", List.of("task manager")),
                QueryJudgment.byTitle("manager", List.of("task manager")),
                QueryJudgment.byTitle("paint app", List.of("paint")),
                QueryJudgment.byTitle("spotify app", List.of("spotify")),
                QueryJudgment.byTitle("discord app", List.of("discord")),
                QueryJudgment.byTitle("slack app", List.of("slack")),
                QueryJudgment.byTitle("task mgr", List.of("task manager")),

                // --- alias routing more ---
                QueryJudgment.of("apps vsc", List.of("c:\\apps\\app"), List.of("visual studio code")),
                QueryJudgment.of("apps paint", List.of("c:\\apps\\app"), List.of("paint")),
                QueryJudgment.of("apps snip", List.of("c:\\apps\\app"), List.of("snipping tool")),
                QueryJudgment.of("apps settings", List.of("c:\\apps\\app"), List.of("settings"))
        );
    }

    /** Smaller set for quick smoke-test runs. */
    public static List<QueryJudgment> smoke() {
        return List.of(
                QueryJudgment.byTitle("chrome", List.of("google chrome")),
                QueryJudgment.byTitle("vsc", List.of("visual studio code")),
                QueryJudgment.byTitle("report", List.of("report")),
                QueryJudgment.of("apps chrome", List.of("c:\\apps\\app"), List.of("google chrome")),
                QueryJudgment.byTitle("visual studio", List.of("visual studio code"))
        );
    }

    /** Loads queries from the JSON file as an alternative source. */
    public static List<QueryJudgment> fromJson() {
        List<QueryJudgment> result = new ArrayList<>();
        // Note: JSON loading requires Jackson dependency at runtime.
        // This method can be implemented when JSON loading is needed.
        return result;
    }
}