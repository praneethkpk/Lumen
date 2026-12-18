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

    private final List<Provider> providers;
    private final Config config;
    private final UsageStore usage;

    public SearchEngine(List<Provider> providers, Config config, UsageStore usage) {
        this.providers = providers.stream()
                .sorted(Comparator.comparingInt(Provider::order))
                .toList();
        this.config = config;
        this.usage = usage;
    }

    /** Only the app/file/folder open action calls this. Strip routing aliases just as in search. */
    public void rememberOpen(String raw, String path) {
        SearchQuery parsed = SearchQuery.parse(raw);
        Route route = route(parsed);
        if (parsed.hasFilters()) usage.record(path);
        else usage.recordChoice(route == null ? raw : route.query().raw(), path);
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
        for (Provider p : providers) {
            if (p.explicitOnly() && p.aliases().stream().anyMatch(parts[0]::equalsIgnoreCase)) {
                return parts.length == 2 ? new Plan(SearchQuery.parse(parts[1]), List.of(p))
                        : new Plan(parsed, List.of());
            }
        }

        Route route = route(parsed);
        SearchQuery query = route == null ? parsed : route.query();
        if (route != null && query.recentHours() == null
                && List.of("recent", "last").contains(parsed.tokens().getFirst())) {
            query = new SearchQuery(query.raw(), query.tokens(), query.kinds(), query.extensions(),
                    query.pathHints(), query.exclusions(), 24);
        }
        int length = query.normalized().length();
        List<Provider> eligible = new ArrayList<>();
        for (Provider p : providers) {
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
                best.merge(hit.id(), hit, (a, b) -> a.score() >= b.score() ? a : b);
            }
        }
        if (best.isEmpty()) return List.of();
        if (best.size() == 1) return List.copyOf(best.values());

        // Score each tied candidate once. Index and Everything already include usage in their
        // scores; applying it here again would double count pins, recency and frequency.
        var tokens = resolveSynonymsForTokens(query.tokens());
        var normalized = resolveSynonyms(query.normalized());
        var ranked = new ArrayList<Ranked>(best.size());
        var scores = new java.util.HashSet<Integer>();
        var tied = new java.util.HashSet<Integer>();
        for (Hit h : best.values()) {
            if (!scores.add(h.score())) tied.add(h.score());
        }
        for (Hit h : best.values()) {
            if (!tied.contains(h.score())) {
                ranked.add(new Ranked(h, 0, 0, 0));
                continue;
            }
            if (Thread.currentThread().isInterrupted()) return List.of();
            ranked.add(new Ranked(h, fuzzyMatchBonus(tokens, h.item()),
                    synonymMatchBonus(normalized, h.item(), tokens), tokenMatchBonus(tokens, h.item())));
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
     * Resolves synonyms in a query. E.g., "chrome" -> "google chrome".
     */
    private String resolveSynonyms(String query) {
        if (query == null || query.isEmpty()) {
            return query;
        }
        String canonical = SynonymRegistry.getCanonical(query);
        return canonical != null ? canonical : query;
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

    /**
     * Computes a bonus for synonym matches. More matches = higher bonus.
     */
    private int synonymMatchBonus(String normalizedQuery, IndexItem item, List<String> tokens) {
        if (item == null || normalizedQuery == null) {
            return 0;
        }

        int bonus = 0;
        String titleLower = SearchText.lower(item.title());
        String pathLower = SearchText.lower(item.path());

        for (String token : tokens) {
            String canonical = SynonymRegistry.getCanonical(token);
            if (canonical != null) {
                // Bonus if the canonical term appears in title or path
                if (titleLower.contains(canonical)) {
                    bonus += 10;
                }
                if (pathLower.contains(canonical)) {
                    bonus += 5;
                }
            }
        }

        return bonus;
    }

    /**
     * Computes a bonus for matching more tokens in multi-token queries.
     * Higher bonus for matching more words.
     */
    private int tokenMatchBonus(List<String> tokens, IndexItem item) {
        if (tokens.isEmpty()) {
            return 0;
        }

        int bonus = 0;
        String titleLower = SearchText.lower(item.title());
        String pathLower = SearchText.lower(item.path());

        for (String token : tokens) {
            // Direct token match
            if (titleLower.contains(token)) {
                bonus += 5;
            }
            if (pathLower.contains(token)) {
                bonus += 2;
            }

            // Synonym match
            String canonical = SynonymRegistry.getCanonical(token);
            if (canonical != null) {
                if (titleLower.contains(canonical)) {
                    bonus += 8;
                }
                if (pathLower.contains(canonical)) {
                    bonus += 4;
                }
            }
        }

        return bonus;
    }

    /**
     * Computes a fuzzy match bonus for typo tolerance.
     * Gives bonus points when query tokens fuzzy-match the item title/path.
     */
    private int fuzzyMatchBonus(List<String> tokens, IndexItem item) {
        if (tokens.isEmpty() || item == null) {
            return 0;
        }

        int bonus = 0;
        String titleLower = SearchText.lower(item.title());
        String pathLower = SearchText.lower(item.path());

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
