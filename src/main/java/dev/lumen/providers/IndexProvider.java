package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.FuzzyMatcher;
import dev.lumen.core.Hit;
import dev.lumen.core.IndexEntry;
import dev.lumen.core.IndexStore;
import dev.lumen.core.ItemKind;
import dev.lumen.core.SearchQuery;
import dev.lumen.core.SearchText;
import dev.lumen.core.SearchSnapshot;
import dev.lumen.core.SynonymRegistry;
import dev.lumen.core.UsageStore;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Searches the live app/file index.
 *
 * <p>Every whitespace-separated token must match either the name or the full path, so
 * "chrome setup" and "proj report" both behave the way people expect. Filter tokens
 * ({@code ext:}, {@code kind:}, {@code in:}, {@code -word}) are applied before scoring.
 *
 * <p>Scoring is a match-priority ladder adapted from quick-search: exact name, name prefix,
 * word prefix, contains, compact (separator-free), acronym, then subsequence. Wide bands keep
 * a strong match ahead of a pile of weak ones; usage and path depth only break ties.
 */
public final class IndexProvider implements Provider {

    /** Baseline for filter-only queries such as {@code ext:pdf}. */
    private static final int FILTER_ONLY_BASE = 100;

    private final IndexStore store;
    private final UsageStore usage;
    private final Config config;
    private record Boosts(java.lang.ref.WeakReference<SearchSnapshot> snapshot, long revision, BitSet blocks) {}
    private volatile Boosts cachedBoosts;

    private BitSet boostedBlocks(SearchSnapshot snapshot) {
        long revision = usage.revision();
        Boosts cached = cachedBoosts;
        if (cached != null && cached.snapshot().get() == snapshot && cached.revision() == revision) {
            return cached.blocks();
        }
        BitSet blocks = snapshot.boostedBlocks(usage.boostedHashes());
        cachedBoosts = new Boosts(new java.lang.ref.WeakReference<>(snapshot), revision, blocks);
        return blocks;
    }

    public IndexProvider(IndexStore store, UsageStore usage, Config config) {
        this.store = store;
        this.usage = usage;
        this.config = config;
    }

    @Override
    public boolean background() { return false; }

    @Override
    public String id() {
        return "index";
    }

    @Override
    public List<String> aliases() {
        return List.of("apps", "app", "files", "file", "files-only", "folders", "folder", "dir", "dirs", "recent", "last");
    }

    @Override
    public Set<ItemKind> aliasKinds(String alias) {
        return switch (SearchText.normalize(alias)) {
            case "apps", "app" -> Set.of(ItemKind.APP);
            case "files", "file" -> Set.of(ItemKind.FILE, ItemKind.FOLDER);
            case "files-only" -> Set.of(ItemKind.FILE);
            case "folders", "folder", "dir", "dirs" -> Set.of(ItemKind.FOLDER);
            case "recent", "last" -> Set.of(ItemKind.APP, ItemKind.FILE, ItemKind.FOLDER);
            default -> Set.of();
        };
    }

    @Override
    public int order() {
        return 10;
    }

    @Override
    public List<Hit> search(String query) {
        return search(SearchQuery.parse(query));
    }

    // Backspacing and re-opening a recent query should not rescan unchanged files.
    // Only local filename hits are cached. Time-filtered queries always run live.
    private record Cached(long created, List<Hit> hits) {}
    private final java.util.LinkedHashMap<SearchQuery, Cached> recent =
            new java.util.LinkedHashMap<>(32, .75f, true);
    private java.lang.ref.WeakReference<SearchSnapshot> cachedIndex = new java.lang.ref.WeakReference<>(null);
    private long cachedUsage;
    private int cachedLimit;

    /** Limit inline work to simple searches over a bounded in-memory snapshot.
     * Broad filters, longer queries and larger indexes keep independent worker deadlines. */
    public boolean canRunInline(SearchQuery query) {
        return query.tokens().size() == 1 && !query.hasFilters() && query.raw().length() <= 64
                && store.size() <= 250_000;
    }

    /** Only immutable results from this exact index, usage revision and limit are reusable. */
    public List<Hit> cached(SearchQuery query) {
        if (query.intent() != null || query.recentHours() != null || query.raw().length() > 128 || query.isEmpty())
            return null;
        var snapshot = store.snapshot();
        long revision = usage.revision();
        synchronized (recent) {
            if (cachedIndex.get() != snapshot || cachedUsage != revision ||
                    cachedLimit != Math.min(config.maxResults * 3, 400)) return null;
            return lookup(query);
        }
    }

    private List<Hit> lookup(SearchQuery query) {
        Cached previous = recent.get(query);
        return previous != null && System.nanoTime() - previous.created() < 30_000_000_000L
                ? previous.hits() : null;
    }

    @Override
    public List<Hit> search(SearchQuery query) {
        SearchSnapshot snapshot = store.snapshot();
        int limit = Math.min(config.maxResults * 3, 400);
        if (query.intent() != null || query.recentHours() != null || query.raw().length() > 128 || query.isEmpty())
            return scan(query, snapshot, limit, 0);
        long revision = usage.revision();
        synchronized (recent) {
            if (cachedIndex.get() != snapshot || cachedUsage != revision || cachedLimit != limit) {
                recent.clear();
                cachedIndex = new java.lang.ref.WeakReference<>(snapshot);
                cachedUsage = revision;
                cachedLimit = limit;
            }
            var previous = lookup(query);
            if (previous != null) return previous;
        }
        long deadline = canRunInline(query) ? System.nanoTime() + timeoutMillis() * 1_000_000L : 0;
        var matches = scan(query, snapshot, limit, deadline);
        if (matches == null) return List.of(); // Deadline expired. Do not cache a partial scan.
        List<Hit> hits = List.copyOf(matches);
        synchronized (recent) {
            if (!Thread.currentThread().isInterrupted() && cachedIndex.get() == snapshot
                    && cachedUsage == revision && cachedLimit == limit) {
                recent.put(query, new Cached(System.nanoTime(), hits));
                if (recent.size() > 32) recent.pollFirstEntry();
            }
        }
        return hits;
    }

    private List<Hit> scan(SearchQuery query, SearchSnapshot snapshot, int limit, long deadline) {
        List<String> tokens = query.tokens();

        Integer recentHours = query.recentHours();
        boolean isRecentQuery = recentHours != null;

        if (tokens.isEmpty() && !query.hasFilters()) {
            return initial();
        }

        // Bounded top-K instead of "collect every match, then sort". On a single-character
        // query against a 120k index that difference is 90 ms p95 vs ~2 ms.
        PriorityQueue<Hit> top = new PriorityQueue<>(limit + 1, Comparator.comparingInt(Hit::score));
        int threshold = Integer.MIN_VALUE;

        // Build set of recent paths if this is a recent query
        Set<String> recentPaths = java.util.Collections.emptySet();
        if (isRecentQuery) {
            recentPaths = new java.util.HashSet<>(usage.getRecent(recentHours, 200));
        }

        // Reject by date before chasing paths and metadata. Exact filters still run below.
        var intent = query.intent();
        boolean dated = intent != null && (intent.from() != Long.MIN_VALUE || intent.until() != Long.MAX_VALUE);
        long required = SearchSnapshot.requiredBits(query);
        long nameMask = 0, anyMask = 0;
        int longest = 0;
        for (String token : tokens) {
            if (token.length() == 1) nameMask |= SearchSnapshot.mask(token);
            else anyMask |= SearchSnapshot.mask(token);
            longest = Math.max(longest, token.length());
        }
        int ceiling = tokens.isEmpty() ? FILTER_ONLY_BASE : tokens.size() * FuzzyMatcher.NAME_PREFIX;
        // Two incompatible prefixes cannot both start the same title. For short tokens,
        // even a best-case non-prefix subsequence scores below WORD_PREFIX.
        if (tokens.size() == 2 && longest <= 40 && !tokens.get(0).startsWith(tokens.get(1))
                && !tokens.get(1).startsWith(tokens.get(0))) {
            ceiling = FuzzyMatcher.NAME_PREFIX + FuzzyMatcher.WORD_PREFIX;
        }
        String preferred = usage.preferred(query.normalized());
        BitSet boosts = boostedBlocks(snapshot);
        boolean appsOnly = query.kinds().size() == 1 && query.kinds().contains(ItemKind.APP);
        String canonical = tokens.size() == 1 ? SynonymRegistry.getCanonical(tokens.getFirst()) : null;
        for (int blockIndex = 0; blockIndex < snapshot.blocks().size(); blockIndex++) {
            if (blockIndex % SearchSnapshot.GROUP_SIZE == 0) {
                if (Thread.currentThread().isInterrupted()) return List.of();
                if (deadline != 0 && System.nanoTime() - deadline >= 0) return null;
                var group = snapshot.groupAt(blockIndex);
                if (!group.hasApps()) {
                    int nextBoost = boosts.nextSetBit(blockIndex);
                    boolean belowCutoff = (nextBoost < 0 || nextBoost >= group.end())
                            && longest < group.shortest() && longest <= 64
                            && ceiling - group.minDepth() <= threshold;
                    if (appsOnly || belowCutoff || (group.names() & nameMask) != nameMask
                            || ((group.names() | group.paths()) & anyMask) != anyMask) {
                        blockIndex = group.end() - 1;
                        continue;
                    }
                }
            }
            var block = snapshot.blocks().get(blockIndex);
            boolean boosted = boosts.get(blockIndex);
            if (Thread.currentThread().isInterrupted()) return List.of();
            if (!block.hasApps()) {
                if (appsOnly || (block.names() & nameMask) != nameMask
                        || ((block.names() | block.paths()) & anyMask) != anyMask) continue;
                // Without personalization, a block of longer names can at best score
                // a prefix per token. Long subsequences need the full scorer.
                if (!boosted && longest < block.shortest() && longest <= 64) {
                    if (ceiling - block.minDepth() <= threshold) continue;
                }
                if (!snapshot.allowsPairs(blockIndex, tokens)) continue;
            }
            boolean filterRows = !block.hasApps() && required != 0;
            long candidates = 0;
            int base = block.start() - 64;
            for (int i = block.start(); i < block.end(); i++) {
                if (filterRows) {
                    while (candidates == 0 && base + 64 < block.end()) {
                        base += 64;
                        candidates = snapshot.candidateRows(base, required);
                    }
                    if (candidates == 0) break;
                    i = base + Long.numberOfTrailingZeros(candidates);
                    candidates &= candidates - 1;
                }
                if (dated && !snapshot.inRange(i, intent.from(), intent.until())) continue;
                IndexEntry entry = snapshot.entries().get(i);
                if (!query.accepts(entry) || isRecentQuery && !recentPaths.contains(entry.pathLower())) continue;
                int total = score(entry, tokens, canonical);
                if (total < 0) continue;
                if (entry.item().kind() == ItemKind.APP) total += 12;
                total -= Math.min(entry.pathDepth(), 12);
                if (boosted) {
                    total += usage.boostNormalized(entry.pathLower());
                    if (entry.pathLower().equals(preferred)) total += 500;
                }
                if (total <= threshold) continue;
                top.add(new Hit(entry.item(), total));
                if (top.size() > limit) top.poll();
                if (top.size() == limit) {
                    threshold = top.element().score();
                    // Once this block's best possible score is tied, later rows cannot enter top K.
                    if (!block.hasApps() && !boosted && longest < block.shortest() && longest <= 64
                            && ceiling - block.minDepth() <= threshold) break;
                }
            }
        }

        return new ArrayList<>(top);
    }

    private static int score(IndexEntry entry, List<String> tokens, String canonical) {
        if (tokens.isEmpty()) return FILTER_ONLY_BASE;
        int total = 0;
        for (String token : tokens) {
            int best = FuzzyMatcher.scoreToken(token, entry.nameLower(), entry.nameAcronym(), entry.pathLower());
            if (entry.item().kind() == ItemKind.APP && best < FuzzyMatcher.ACRONYM) {
                if (canonical != null && entry.nameLower().contains(canonical)) best = FuzzyMatcher.ACRONYM;
                else if (FuzzyMatcher.nearWord(token, entry.nameLower())) best = 600;
                else if (token.length() >= 7 && token.length() <= 32
                        && entry.nameLower().regionMatches(0, token, 0, 2)
                        && dev.lumen.core.FuzzyMatch.checkWordPrefix(token, entry.nameLower(), 2).matches()) {
                    best = Math.max(best, 450);
                }
            }
            if (best < 0) return -1;
            total += best;
        }
        return total;
    }

    /** Empty query: pinned items, recent items, then remaining apps alphabetically. */
    @Override
    public List<Hit> initial() {
        SearchSnapshot snapshot = store.snapshot();
        List<IndexEntry> apps = new ArrayList<>(snapshot.apps());
        BitSet boosts = boostedBlocks(snapshot);
        for (int i = boosts.nextSetBit(0); i >= 0; i = boosts.nextSetBit(i + 1)) {
            var block = snapshot.blocks().get(i);
            for (int row = block.start(); row < block.end(); row++) {
                var entry = snapshot.entries().get(row);
                if (entry.item().kind() != ItemKind.APP && usage.boostNormalized(entry.pathLower()) > 0) {
                    apps.add(entry);
                }
            }
        }
        apps.sort(Comparator
                .comparingInt((IndexEntry e) -> usage.isPinnedNormalized(e.pathLower()) ? 0 : 1)
                .thenComparing((IndexEntry a, IndexEntry b) -> Long.compare(
                        usage.lastUsedNormalized(b.pathLower()), usage.lastUsedNormalized(a.pathLower())))
                .thenComparing(e -> e.nameLower()));

        int limit = Math.min(Math.min(8, config.maxResults), apps.size());
        List<Hit> hits = new ArrayList<>(limit);
        for (int i = 0; i < limit; i++) {
            IndexEntry entry = apps.get(i);
            hits.add(new Hit(entry.item(), usage.boostNormalized(entry.pathLower())));
        }
        return hits;
    }

    public Config config() {
        return config;
    }
}
