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
 * <p>Runs on the JavaFX thread; the whole scan is a few milliseconds for six-figure
 * indexes, which is why keystrokes get results with no async plumbing.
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

    public void cancelPending() {
        for (Provider provider : providers) {
            if (provider.explicitOnly()) provider.cancelPending();
        }
    }

    public List<Hit> search(String rawQuery) {
        SearchQuery parsed = SearchQuery.parse(rawQuery);

        // Use the raw prefix and prompt, preserving punctuation and case.
        String[] parts = parsed.raw().strip().split("\\s+", 2);
        for (Provider provider : providers) {
            if (!provider.explicitOnly()) continue;
            provider.cancelPending();
            if (provider.aliases().stream().anyMatch(parts[0]::equalsIgnoreCase)) {
                try {
                    return parts.length == 2 ? provider.search(parts[1]) : List.of();
                } catch (RuntimeException ex) {
                    System.err.println("[search] explicit provider failed: " + provider.id());
                    return List.of();
                }
            }
        }

        // Check for recent alias at the start and get hours
        Integer recentHours = parsed.recentHours();
        if (recentHours == null && !parsed.tokens().isEmpty()) {
            String first = SearchText.normalize(parsed.tokens().get(0));
            if ("recent".equals(first) || "last".equals(first)) {
                recentHours = 24; // default
            }
        }

        if (parsed.isEmpty()) {
            for (Provider provider : providers) {
                if (provider.explicitOnly()) continue;
                List<Hit> hits = provider.initial();
                if (!hits.isEmpty()) {
                    return hits;
                }
            }
            return List.of();
        }

        Route route = route(parsed);
        SearchQuery query = route == null ? parsed : route.query();
        // Include recent hours in the query if not already set by recent: syntax
        if (query.recentHours() == null && recentHours != null) {
            query = new SearchQuery(query.raw(), query.tokens(), query.kinds(), query.extensions(),
                    query.pathHints(), query.exclusions(), recentHours);
        }

        // Resolve synonyms for better matching
        String normalizedQuery = resolveSynonyms(query.normalized());
        List<String> resolvedTokens = resolveSynonymsForTokens(query.tokens());

        Map<String, Hit> best = new LinkedHashMap<>(64);
        for (Provider provider : providers) {
            if (provider.explicitOnly()) continue;
            if (route != null && provider != route.provider()) {
                continue;
            }
            if (!query.tokens().isEmpty()
                    && query.normalized().length() < provider.minQueryLength()) {
                continue;
            }
            List<Hit> hits;
            try {
                hits = provider.search(query);
            } catch (RuntimeException e) {
                System.err.println("[search] provider " + provider.id() + " failed: " + e);
                continue;
            }
            for (Hit hit : hits) {
                String key = hit.item().kind() + "|"
                        + SearchText.lower(hit.item().path());
                best.merge(key, hit, (a, b) -> a.score() >= b.score() ? a : b);
            }
        }

        List<Hit> ranked = new ArrayList<>(best.values());
        ranked.sort((a, b) -> {
            // Apply usage boost to base score
            int aScore = a.score() + usage.boostNormalized(SearchText.normalize(a.item().path()));
            int bScore = b.score() + usage.boostNormalized(SearchText.normalize(b.item().path()));

            int scoreCmp = Integer.compare(bScore, aScore);
            if (scoreCmp != 0) return scoreCmp;

            // Apply fuzzy matching bonus for typo tolerance
            int aFuzzyBonus = fuzzyMatchBonus(resolvedTokens, a.item());
            int bFuzzyBonus = fuzzyMatchBonus(resolvedTokens, b.item());
            int fuzzyCmp = Integer.compare(bFuzzyBonus, aFuzzyBonus);
            if (fuzzyCmp != 0) return fuzzyCmp;

            // Apply synonym-aware matching bonus
            int aSynonymBonus = synonymMatchBonus(normalizedQuery, a.item(), resolvedTokens);
            int bSynonymBonus = synonymMatchBonus(normalizedQuery, b.item(), resolvedTokens);
            int synonymCmp = Integer.compare(bSynonymBonus, aSynonymBonus);
            if (synonymCmp != 0) return synonymCmp;

            // Multi-token query bonus: prefer items that match more query words
            int aTokenBonus = tokenMatchBonus(resolvedTokens, a.item());
            int bTokenBonus = tokenMatchBonus(resolvedTokens, b.item());
            int tokenCmp = Integer.compare(bTokenBonus, aTokenBonus);
            if (tokenCmp != 0) return tokenCmp;

            // Title length tie-breaker
            int lenCmp = Integer.compare(a.item().title().length(), b.item().title().length());
            if (lenCmp != 0) return lenCmp;

            // Title alphabetical
            int titleCmp = SearchText.lower(a.item().title()).compareTo(SearchText.lower(b.item().title()));
            if (titleCmp != 0) return titleCmp;

            // Path as final tie-breaker
            return SearchText.lower(a.item().path()).compareTo(SearchText.lower(b.item().path()));
        });

        int limit = Math.min(ranked.size(), config.maxResults);
        return limit == ranked.size() ? ranked : new ArrayList<>(ranked.subList(0, limit));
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
