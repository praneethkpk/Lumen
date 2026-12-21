package dev.lumen.core;

import dev.lumen.config.Config;
import dev.lumen.providers.Provider;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Merges and ranks provider results.
 *
 * <p>The overlay uses SearchCoordinator. Synchronous search remains available for
 * command-line checks, ranking tests and reproducible provider benchmarks.
 *
 * <p>Query parsing and provider routing are adapted from quick-search's query coordinator:
 * the query is parsed once, an optional leading alias targets one provider, providers below
 * their minimum query length are skipped, and a failing provider is isolated instead of
 * taking down the whole search.
 */
public final class SearchEngine {

    private volatile List<Provider> providers;
    private final Config config;
    private final UsageStore usage;
    private volatile String workingFolder;

    public SearchEngine(List<Provider> providers, Config config, UsageStore usage) {
        this.providers = providers.stream()
                .sorted(Comparator.comparingInt(Provider::order))
                .toList();
        this.config = config;
        this.usage = usage;
    }

    /** Only the app/file/folder open action calls this. Strip routing aliases just as in search. */
    public void rememberOpen(String raw, String path) {
        int slash = path == null ? -1 : path.lastIndexOf('\\');
        if (slash > 2) workingFolder = SearchText.lower(path.substring(0, slash + 1));
        SearchQuery parsed = SearchQuery.parse(raw);
        Route route = route(parsed);
        if (parsed.hasFilters() || FileIntent.interpret(parsed, null).intent() != null) usage.record(path);
        else usage.recordChoice(route == null ? raw : route.query().raw(), path);
    }

    public dev.lumen.providers.ClipboardProvider clipboard() {
        for (Provider p : providers) if (p instanceof dev.lumen.providers.ClipboardProvider c) return c;
        return null;
    }

    /** Suspend the optional Windows Search helper while hidden. */
    public void idleDisk(boolean hide) {
        for (Provider provider : providers)
            if (provider instanceof dev.lumen.providers.DiskProvider disk) disk.idle(hide);
    }

    public void warmLocal() {
        for (Provider p : providers) {
            if (!(p instanceof dev.lumen.providers.IndexProvider) || config.disabledProviders.contains(p.id())) continue;
            var home = p.initial();
            if (home.isEmpty()) return;
            String title = home.getFirst().item().title();
            if (title.isBlank()) return;
            var plan = new Plan(SearchQuery.parse(title.substring(0, Math.min(3, title.length()))), List.of(p));
            merge(plan, Map.of(p, run(plan, p)));
        }
    }

    public void acceptCalculation(IndexItem item) {
        for (Provider p : providers)
            if (p instanceof dev.lumen.providers.CalculatorProvider calc) calc.accept(item);
    }

    public void replaceAliases(dev.lumen.providers.AliasProvider aliases) {
        var updated = new ArrayList<>(providers);
        updated.removeIf(p -> p instanceof dev.lumen.providers.AliasProvider);
        if (!aliases.empty()) updated.add(aliases);
        updated.sort(Comparator.comparingInt(Provider::order));
        providers = List.copyOf(updated);
    }

    public void replaceDisk(dev.lumen.providers.DiskProvider disk) {
        var updated = new ArrayList<>(providers);
        updated.removeIf(p -> p instanceof dev.lumen.providers.DiskProvider);
        if (disk != null) updated.add(disk);
        updated.sort(Comparator.comparingInt(Provider::order));
        providers = List.copyOf(updated);
    }

    public void cancelPending() {
        for (Provider provider : providers) {
            if (provider.explicitOnly()) provider.cancelPending();
        }
    }

    record Plan(SearchQuery query, List<Provider> providers) {}

    Plan plan(String rawQuery) {
        SearchQuery parsed = SearchQuery.parse(rawQuery);
        String[] parts = parsed.raw().strip().split("\\s+", 2);
        List<Provider> providers = this.providers;
        if (parts.length == 2 && parts[0].equalsIgnoreCase("g"))
            return new Plan(SearchQuery.parse(parts[1]), providers.stream().filter(p -> p.id().equals("web")
                    && !config.disabledProviders.contains("web")).toList());
        if ((parts[0].startsWith("!") && config.bangs.containsKey(parts[0]))
                || (parts.length == 2 && dev.lumen.providers.WebSearchProvider.SHORTCUTS.containsKey(parts[0]))) {
            return new Plan(parsed, providers.stream().filter(p -> p.id().equals("web")
                    && !config.disabledProviders.contains("web")).toList());
        }
        for (Provider p : providers) {
            if (p.explicitOnly() && p.aliases().stream().anyMatch(parts[0]::equalsIgnoreCase)) {
                if (p instanceof dev.lumen.providers.ToolProvider)
                    return new Plan(parsed, config.disabledProviders.contains(p.id()) ? List.of() : List.of(p));
                return parts.length == 2 && !config.disabledProviders.contains(p.id()) ? new Plan(SearchQuery.parse(parts[1]), List.of(p))
                        : new Plan(parsed, List.of());
            }
        }

        if (parts.length == 2 && parts[0].equalsIgnoreCase("content")) {
            return new Plan(SearchQuery.parse(parts[1]), providers.stream().filter(p -> p.id().equals("content")
                    && config.contentEnabled && !config.disabledProviders.contains(p.id())).toList());
        }
        boolean calendar = parsed.tokens().size() >= 2 && parsed.tokens().getFirst().equals("last")
                && (parsed.tokens().get(1).equals("week") || parsed.tokens().get(1).equals("month")
                    || parsed.tokens().get(1).equals("year") || FileIntent.dayRange(parsed.tokens(), 0));
        Route route = calendar ? null : route(parsed);
        SearchQuery query = route == null ? parsed : route.query();
        if (route != null && query.recentHours() == null
                && List.of("recent", "last").contains(parsed.tokens().getFirst())) {
            query = new SearchQuery(query.raw(), query.tokens(), query.kinds(), query.extensions(),
                    query.pathHints(), query.exclusions(), 24);
        }
        // Only local filename searches can interpret natural filters. Never rewrite
        // command arguments, clipboard lookups, web queries or AI prompts.
        if (route == null || route.provider() instanceof dev.lumen.providers.IndexProvider) {
            query = FileIntent.interpret(query, null);
            if (query.intent() != null) return new Plan(query, providers.stream()
                    .filter(p -> p instanceof dev.lumen.providers.IndexProvider && !config.disabledProviders.contains(p.id()))
                    .toList());
        }
        int length = query.normalized().length();
        List<Provider> eligible = new ArrayList<>();
        for (Provider p : providers) {
            if (p.id().equals("content") && !config.contentEnabled) continue;
            if (config.disabledProviders.contains(p.id())) continue;
            boolean diskScope = p instanceof dev.lumen.providers.DiskProvider && route != null
                    && route.provider() instanceof dev.lumen.providers.IndexProvider
                    && query.recentHours() == null
                    && (query.kinds().contains(ItemKind.FILE) || query.kinds().contains(ItemKind.FOLDER));
            boolean aliasScope = p instanceof dev.lumen.providers.AliasProvider && route != null
                    && (route.provider() instanceof dev.lumen.providers.CommandProvider
                        || (route.provider() instanceof dev.lumen.providers.IndexProvider
                            && query.kinds().equals(java.util.Set.of(ItemKind.APP))));
            if (p.explicitOnly() || (route != null && p != route.provider() && !diskScope && !aliasScope)) continue;
            if (query.tokens().isEmpty() || length >= p.minQueryLength()) eligible.add(p);
        }
        return new Plan(query, List.copyOf(eligible));
    }

    List<Hit> run(Plan plan, Provider provider) {
        try {
            SearchQuery query = plan.query();
            return List.copyOf(query.isEmpty() && !query.hasFilters()
                    ? provider.initial() : provider.search(query));
        } catch (RuntimeException | LinkageError ex) {
            System.err.println("[search] " + provider.id() + " failed: " + ex.getClass().getSimpleName());
            return List.of();
        }
    }

    public List<Hit> search(String rawQuery) {
        cancelPending();
        Plan plan = plan(rawQuery);
        Map<Provider, List<Hit>> batches = new LinkedHashMap<>();
        for (Provider p : plan.providers()) {
            var hits = run(plan, p);
            if (!hits.isEmpty()) {
                batches.put(p, hits);
                if (plan.query().isEmpty() && !plan.query().hasFilters()) return hits;
            }
        }
        return merge(plan, batches);
    }

    private record Ranked(Hit hit, int fuzzy, int synonym, int tokens) {}

    List<Hit> merge(Plan plan, Map<Provider, List<Hit>> batches) {
        SearchQuery query = plan.query();
        Map<String, Hit> best = new LinkedHashMap<>();
        for (Provider p : plan.providers()) {
            List<Hit> hits = batches.get(p);
            if (hits == null || hits.isEmpty()) continue;
            if (query.isEmpty() && !query.hasFilters()) return hits;
            for (Hit hit : hits) {
                best.merge(hit.id(), hit, (a, b) -> {
                    Hit winner = a.score() >= b.score() ? a : b;
                    Hit other = winner == a ? b : a;
                    return winner.snippet() == null && other.snippet() != null
                            ? new Hit(winner.item(), winner.score(), other.snippet()) : winner;
                });
            }
        }
        if (best.isEmpty()) return List.of();
        if (best.size() == 1) return List.copyOf(best.values());

        // Score each tied candidate once. Index and Everything already include usage in their
        // scores; applying it here again would double count pins, recency and frequency.
        var tokens = resolveSynonymsForTokens(query.tokens());
        var canonicals = tokens.stream().map(SynonymRegistry::getCanonical).toList();
        var ranked = new ArrayList<Ranked>(best.size());
        // A single score bucket is common with file-prefix and filter searches.
        int firstScore = best.values().iterator().next().score();
        boolean uniform = true;
        for (Hit h : best.values()) {
            if (h.score() != firstScore) { uniform = false; break; }
        }
        var tied = new java.util.HashSet<Integer>();
        if (!uniform) {
            var scores = new java.util.HashSet<Integer>();
            for (Hit h : best.values()) {
                if (!scores.add(h.score())) tied.add(h.score());
            }
        }
        String folder = workingFolder;
        for (Hit h : best.values()) {
            if (!uniform && !tied.contains(h.score())) {
                ranked.add(new Ranked(h, 0, 0, 0));
                continue;
            }
            if (Thread.currentThread().isInterrupted()) return List.of();
            String title = SearchText.lower(h.item().title());
            String path = SearchText.lower(h.item().path());
            int direct = 0, synonym = 0, related = 0;
            if (folder != null && h.item().kind() == ItemKind.FILE && path.startsWith(folder)
                    && path.lastIndexOf('\\') == folder.length()-1) related++;
            for (int i = 0; i < tokens.size(); i++) {
                String token = tokens.get(i);
                if (title.contains(token)) direct += 5;
                if (path.contains(token)) direct += 2;
                String canonical = canonicals.get(i);
                if (canonical != null) {
                    if (title.contains(canonical)) { synonym += 10; related += 8; }
                    if (path.contains(canonical)) { synonym += 5; related += 4; }
                }
            }
            ranked.add(new Ranked(h, fuzzyMatchBonus(tokens, title, path), synonym, direct + related));
        }
        ranked.sort(Comparator.comparingInt((Ranked r) -> r.hit().score()).reversed()
                .thenComparing(Comparator.comparingInt(Ranked::fuzzy).reversed())
                .thenComparing(Comparator.comparingInt(Ranked::synonym).reversed())
                .thenComparing(Comparator.comparingInt(Ranked::tokens).reversed())
                .thenComparingInt(r -> r.hit().item().title().length())
                .thenComparing(r -> r.hit().item().title(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(r -> r.hit().item().path(), String.CASE_INSENSITIVE_ORDER));
        return ranked.stream().limit(config.maxResults).map(Ranked::hit).toList();
    }

    /**
     * A leading word that names a provider routes the query there. This is the cheap half of
     * quick-search's alias system: {@code apps chrome}, {@code web cats}, {@code files report}.
     */
    private Route route(SearchQuery query) {
        if (query.tokens().isEmpty()) {
            return null;
        }
        String first = query.tokens().get(0);
        for (Provider provider : providers) {
            if (provider.explicitOnly()) continue;
            for (String alias : provider.aliases()) {
                if (first.equals(SearchText.normalize(alias))) {
                    SearchQuery routed = query.withoutFirstToken()
                            .withKinds(provider.aliasKinds(first));
                    return new Route(provider, routed);
                }
            }
        }
        return null;
    }

    /**
     * Resolves synonyms for each token in a multi-token query.
     */
    private List<String> resolveSynonymsForTokens(List<String> tokens) {
        List<String> resolved = new ArrayList<>(tokens.size());
        for (String token : tokens) {
            String canonical = SynonymRegistry.getCanonical(token);
            resolved.add(canonical != null ? canonical : token);
        }
        return resolved;
    }

    private int fuzzyMatchBonus(List<String> tokens, String titleLower, String pathLower) {
        int bonus = 0;
        for (String token : tokens) {
            if (token.length() < 2) continue;

            int maxDist = FuzzyMatch.maxDistanceForQuery(token);

            // Check fuzzy match against title words
            FuzzyMatch.Result titleResult = FuzzyMatch.checkWordPrefix(token, titleLower, maxDist);
            if (titleResult.matches()) {
                // Exact prefix match gets max bonus
                if (titleResult.distance() == 0) {
                    bonus += 12;
                } else {
                    // Fuzzy match gets decreasing bonus based on distance
                    bonus += Math.max(0, 8 - titleResult.distance() * 2);
                }
            }

            // Also check path
            FuzzyMatch.Result pathResult = FuzzyMatch.checkWordPrefix(token, pathLower, maxDist);
            if (pathResult.matches()) {
                if (pathResult.distance() == 0) {
                    bonus += 6;
                } else {
                    bonus += Math.max(0, 4 - pathResult.distance() * 2);
                }
            }
        }

        return bonus;
    }

    private record Route(Provider provider, SearchQuery query) {
    }
}
