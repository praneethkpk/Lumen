package dev.lumen.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.lumen.util.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * User-editable settings, stored as JSON next to the index.
 *
 * <p>Loaded lazily and never fatal: a missing or broken config falls back to defaults.
 */
public final class Config {

    public String hotkey = "ALT+SPACE";

    /** Folders that are scanned for files and applications. */
    public List<String> roots = defaultRoots();

    /** Allow external local indexes in addition to configured roots. Restart to change. */
    public boolean diskSearch = true;

    /** Directory names that are never scanned (compared case-insensitively, per segment). */
    public List<String> excludedDirs = List.of(
            "node_modules", ".git", ".svn", "target", ".venv", "venv",
            "__pycache__", ".gradle", ".idea", "AppData", "$Recycle.Bin",
            "System Volume Information", "Windows", "ProgramData",
            "Program Files", "Program Files (x86)"
    );

    /** Maximum number of files kept in the index. Keeps memory and scan time predictable. */
    public int maxIndexedFiles = 120_000;

    /** How deep to walk each root. */
    public int maxDepth = 8;

    /** Maximum number of rows shown in the overlay. */
    public volatile int maxResults = 40;

    public String theme = "Dark";
    public int overlayWidth = 760;
    public int verticalPercent = 18;
    public int opacityPercent = 100;
    public int rowHeight = 56;
    public boolean reduceMotion = false;
    public boolean autoCheckUpdates = dev.lumen.release.Updates.VERSION.contains("-beta.");
    public boolean holdUpdates;

    public boolean shouldCheckUpdates() { return !dev.lumen.platform.StorePackage.active() && autoCheckUpdates && !holdUpdates; }
    public boolean betaUpdates = dev.lumen.release.Updates.VERSION.contains("-beta.");
    public boolean contentEnabled;
    public List<String> contentRoots = List.of();
    public List<String> contentExclusions = List.of();
    public String contentExtensions = "txt,md,json,java,py,js,ts,cs,cpp,html,xml,csv,pdf,doc,docx,xls,xlsx,ppt,pptx";
    public int contentDutyPercent = 20;
    public int contentKiBPerSecond = 2048;

    public boolean releaseIdleMemory = true;
    public boolean errorsOnly = false;
    public String language = "English";
    public java.util.Map<String, double[]> monitorPositions = new java.util.HashMap<>();
    public volatile java.util.Set<String> disabledProviders = java.util.Set.of();
    public volatile java.util.Map<String,String> snippets = java.util.Map.of();
    public volatile java.util.Map<String,String> bangs = java.util.Map.of();
    public boolean compactMode = false;

    /** When true the overlay opens once at startup so a fresh install is obviously working. */
    public boolean showOnStartup = false;

    /**
     * When true (the default) the overlay hides as soon as Windows gives the foreground to
     * another window — clicking away, Alt+Tab, or a UAC prompt — so it never sits on top of
     * an application you are trying to use. Set to false to keep it open until Esc or the
     * hotkey instead.
     *
     * <p>A short settling period keeps the opposite failure away: Windows can pull activation
     * away for a moment while a global hotkey is released, and that must not be treated as a
     * real click-away. Only a focus loss after the overlay has been focused for a moment
     * closes it.
     */
    public boolean hideOnFocusLoss = true;

    /** %s is replaced with the URL-encoded query. */
    public volatile String webSearchUrl = "https://www.google.com/search?q=%s";

    /** API key for the AI search endpoint (optional; leave blank for keyless endpoints). */
    public String freeLLMApiKey = "";

    /** Enable AI search (routes `llm`/`ai`/`chat`/`ask` queries to the configured model). */
    public volatile boolean enableAISearch = false;
    // Older releases serialized true even when the user never opted in.
    public int privacyVersion = 1;

    /**
     * OpenAI-compatible chat-completions endpoint used by AI search.
     *
     * <p>The default is a keyless public endpoint so AI search works out of the box.
     * Point this at any OpenAI-compatible server (OpenAI, Groq, Ollama, LiteLLM, ...)
     * and set {@link #freeLLMApiKey} if that server needs a key.
     */
    public String aiSearchBaseUrl = "https://text.pollinations.ai/openai";

    /** Model name sent to {@link #aiSearchBaseUrl}. */
    public String aiSearchModel = "openai";

    /**
     * Which backend answers AI queries: {@code auto}, {@code codex}, {@code claude} or
     * {@code free}. {@code auto} prefers a signed-in Codex CLI, then Claude Code, then the
     * HTTP endpoint.
     */
    public String aiBackend = "auto";

    /** Optional explicit path to the Codex CLI executable/script (blank = auto-detect). */
    public String aiCodexPath = "";

    /** Optional explicit path to the Claude Code CLI executable/script (blank = auto-detect). */
    public String aiClaudePath = "";

    /** How long a CLI AI answer may take before the process is stopped. */
    public int aiTimeoutSeconds = 60;

    /** Longest AI answer kept and shown in the result preview. */
    public int aiMaxOutputChars = 1200;

    /** Maximum clipboard history entries to keep. */
    public volatile int maxClipboardHistory = 50;

    /** Reading copied text and persisting history require separate consent. */
    public volatile boolean enableClipboardHistory = false;
    public volatile boolean clipboardImages = false;
    public volatile boolean persistClipboardHistory = false;

    /** User-defined custom commands (name -> command line). */
    public java.util.Map<String, String> customCommands = new java.util.LinkedHashMap<>();

    public static Path dataDir() {
        if (dev.lumen.platform.StorePackage.active()) return dev.lumen.platform.StorePackage.dataDir();
        String localAppData = System.getenv("LOCALAPPDATA");
        Path base = (localAppData == null || localAppData.isBlank())
                ? Path.of(System.getProperty("user.home"), ".lumen")
                : Path.of(localAppData, "Lumen");
        return base;
    }

    public Path indexPath() {
        return dataDir().resolve("index.json");
    }

    public Path usagePath() {
        return dataDir().resolve("usage.json");
    }

    public Path configPath() {
        return dataDir().resolve("config.json");
    }

    static Config readSettings(Path file) throws IOException {
        var mapper = Json.mapper();
        var node = mapper.readTree(file.toFile());
        Config loaded = mapper.treeToValue(node, Config.class);
        if (node.path("privacyVersion").asInt() < 1) {
            loaded.enableAISearch = false;
            loaded.enableClipboardHistory = false;
            loaded.persistClipboardHistory = false;
            loaded.privacyVersion = 1;
        }
        return loaded;
    }

    public static Config load() {
        if (dev.lumen.platform.StorePackage.active()) {
            try {
                dev.lumen.platform.StorePackage.migrate(Path.of(System.getenv("LOCALAPPDATA"), "Lumen"), dataDir());
            } catch (IOException ignored) {
                System.err.println("[config] Desktop preferences unavailable");
            }
        } else migrateLegacyDataDir();
        Path file = new Config().configPath();
        ObjectMapper mapper = Json.mapper();
        try {
            if (Files.isRegularFile(file)) {
                Config loaded = readSettings(file);
                loaded.sanitize();
                return loaded;
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[config] could not read " + file + ": " + e.getMessage());
            try {
                Path backup = file.resolveSibling(file.getFileName() + ".bak");
                if (Files.isRegularFile(file) && !Files.exists(backup)) {
                    Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
                    System.err.println("[config] backed up broken config to " + backup);
                }
            } catch (IOException ignored) {
                // best effort
            }
        }
        Config fresh = new Config();
        fresh.save();
        return fresh;
    }

    /**
     * Copies data from the pre-rename Spotlight directory once, so settings, usage history and
     * the index survive the Lumen rename instead of forcing a fresh reindex and losing the
     * user's ranking history.
     */
    private static void migrateLegacyDataDir() {
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData == null || localAppData.isBlank()) {
            return;
        }
        Path legacy = Path.of(localAppData, "SpotlightWin");
        Path current = dataDir();
        if (!Files.isDirectory(legacy) || Files.exists(current.resolve("config.json"))) {
            return;
        }
        try {
            Files.createDirectories(current);
            for (String name : List.of("config.json", "usage.json", "index.json",
                    "first-run", "hotkey-notified")) {
                Path source = legacy.resolve(name);
                if (Files.isRegularFile(source)) {
                    Files.copy(source, current.resolve(name), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            System.out.println("[config] migrated settings from " + legacy);
        } catch (IOException e) {
            System.err.println("[config] could not migrate " + legacy + ": " + e.getMessage());
        }
    }

    private void sanitize() {
        if (contentRoots == null || contentExclusions == null || contentExtensions == null
                || contentRoots.stream().anyMatch(s -> s == null || s.isBlank())
                || contentExclusions.stream().anyMatch(java.util.Objects::isNull)) {
            contentEnabled = false;
            contentRoots = List.of();
            contentExclusions = List.of();
            contentExtensions = "txt,md,pdf,docx";
        }
        if (theme == null || !List.of("Dark", "Light", "System", "High contrast").contains(theme)) theme = "Dark";
        if (monitorPositions == null) monitorPositions = new java.util.HashMap<>();
        if (disabledProviders == null) disabledProviders = java.util.Set.of();
        if (snippets == null) snippets = java.util.Map.of();
        if (bangs == null) bangs = java.util.Map.of();
        if (!"Español".equals(language)) language = "English";
        overlayWidth = Math.clamp(overlayWidth, 640, 1100);
        rowHeight = Math.clamp(rowHeight, 48, 72);
        opacityPercent = Math.clamp(opacityPercent, 75, 100);
        verticalPercent = Math.clamp(verticalPercent, 0, 75);
        if (hotkey == null || hotkey.isBlank()) {
            hotkey = "ALT+SPACE";
        }
        if (roots == null) {
            roots = defaultRoots();
        }
        if (excludedDirs == null) {
            excludedDirs = List.of();
        }
        if (maxResults < 5 || maxResults > 200) {
            maxResults = 40;
        }
        if (maxIndexedFiles < 1_000) {
            maxIndexedFiles = 120_000;
        }
        if (maxDepth < 1 || maxDepth > 24) {
            maxDepth = 8;
        }
        if (webSearchUrl == null || !webSearchUrl.contains("%s")) {
            webSearchUrl = "https://www.google.com/search?q=%s";
        }
        if (maxClipboardHistory < 10 || maxClipboardHistory > 500) {
            maxClipboardHistory = 50;
        }
        if (customCommands == null) {
            customCommands = new java.util.LinkedHashMap<>();
        }
        if (aiSearchBaseUrl == null || aiSearchBaseUrl.isBlank()) {
            aiSearchBaseUrl = "https://text.pollinations.ai/openai";
        }
        if (aiSearchModel == null || aiSearchModel.isBlank()) {
            aiSearchModel = "openai";
        }
        if (aiBackend == null || aiBackend.isBlank()) {
            aiBackend = "auto";
        }
        aiBackend = aiBackend.trim().toLowerCase(java.util.Locale.ROOT);
        if (!aiBackend.equals("auto") && !aiBackend.equals("codex")
                && !aiBackend.equals("claude") && !aiBackend.equals("free")) {
            aiBackend = "auto";
        }
        if (aiCodexPath == null) {
            aiCodexPath = "";
        }
        if (aiClaudePath == null) {
            aiClaudePath = "";
        }
        if (aiTimeoutSeconds < 5 || aiTimeoutSeconds > 300) {
            aiTimeoutSeconds = 60;
        }
        if (aiMaxOutputChars < 100 || aiMaxOutputChars > 10_000) {
            aiMaxOutputChars = 1200;
        }
    }

    // Use a positive list so new credential and execution settings stay local by default.
    private static final List<String> PORTABLE = List.of("hotkey", "theme", "roots", "excludedDirs",
            "maxResults", "maxDepth", "diskSearch", "compactMode", "overlayWidth", "verticalPercent",
            "rowHeight", "opacityPercent", "reduceMotion", "releaseIdleMemory", "hideOnFocusLoss", "showOnStartup",
            "disabledProviders", "webSearchUrl", "bangs", "errorsOnly", "language");

    public static boolean validWebTemplate(String template) {
        try {
            var uri = java.net.URI.create(template.replace("%s", "test"));
            return template.contains("%s") && "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        } catch (RuntimeException e) { return false; }
    }

    public void exportPreferences(Path file) throws IOException {
        var tree = Json.mapper().valueToTree(this);
        ((com.fasterxml.jackson.databind.node.ObjectNode) tree).retain(PORTABLE);
        Json.mapper().writerWithDefaultPrettyPrinter().writeValue(file.toFile(), tree);
    }

    public void importPreferences(Path file) throws IOException {
        var node = Json.mapper().readTree(file.toFile());
        if (!node.isObject() || !node.has("theme")) throw new IOException("Invalid preferences");
        var selected = ((com.fasterxml.jackson.databind.node.ObjectNode) node).retain(PORTABLE);
        var candidate = Json.mapper().treeToValue(selected, Config.class);
        candidate.sanitize();
        if (!dev.lumen.platform.HotkeySpec.isValid(candidate.hotkey)
                || !validWebTemplate(candidate.webSearchUrl)
                || candidate.bangs.values().stream().anyMatch(v -> !validWebTemplate(v))
                || candidate.roots.stream().anyMatch(v -> v == null || !absoluteFolder(v))
                || candidate.excludedDirs.stream().anyMatch(java.util.Objects::isNull))
            throw new IOException("Invalid preferences");
        applyPreferences(candidate);
    }

    private static boolean absoluteFolder(String value) {
        try { return Path.of(value).isAbsolute(); }
        catch (RuntimeException ex) { return false; }
    }

    public void applyPreferences(Config candidate) throws IOException {
        var tree = (com.fasterxml.jackson.databind.node.ObjectNode) Json.mapper().valueToTree(candidate);
        Json.mapper().readerForUpdating(this).readValue(tree.retain(PORTABLE));
        monitorPositions.clear();
    }

    public void backupForUpdate() throws IOException {
        Path folder = Files.createDirectories(dataDir().resolve("updates"));
        Path temp = Files.createTempFile(folder, "preferences-", ".tmp");
        try {
            Json.mapper().writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), this);
            if (Files.mismatch(temp, configPath()) != -1)
                throw new IOException("Settings were not saved");
            Files.move(temp, folder.resolve("config-before-update.json"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }

    public void save() {
        try {
            Files.createDirectories(dataDir());
            Json.mapper().writerWithDefaultPrettyPrinter().writeValue(configPath().toFile(), this);
        } catch (IOException e) {
            System.err.println("[config] could not save: " + e.getMessage());
        }
    }

    private static List<String> defaultRoots() {
        Path home = Path.of(System.getProperty("user.home"));
        List<String> roots = new ArrayList<>();
        addIfDir(roots, home.resolve("Desktop"));
        addIfDir(roots, home.resolve("Documents"));
        addIfDir(roots, home.resolve("Downloads"));
        return roots;
    }

    private static void addIfDir(List<String> roots, Path candidate) {
        if (Files.isDirectory(candidate)) {
            roots.add(candidate.toAbsolutePath().toString());
        }
    }
}
