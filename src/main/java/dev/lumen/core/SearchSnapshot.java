package dev.lumen.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.BitSet;

/** Summaries belong to the same immutable snapshot as the rows they describe. */
public final class SearchSnapshot {
    private static final int BLOCK_SIZE = 256;
    private final List<IndexEntry> entries;
    private final List<IndexEntry> apps;
    private final List<Block> blocks;
    public static final int GROUP_SIZE = 64;
    private final List<Block> groups;
    private final int[] pathHashes;
    // Transpose the 64 summary bits per entry without adding another index.
    private final long[] rowFilters;
    private final int stride;
    private final long[] modified;

    public boolean inRange(int row, long from, long until) {
        return modified != null && modified[row] >= from && modified[row] < until;
    }
    // For each ending letter, bits of preceding letters in name subsequences or path bigrams.
    private final int[] pairs;

    public record Block(int start, int end, long names, long paths, int shortest, int minDepth, boolean hasApps) {}

    SearchSnapshot(List<IndexEntry> source) {
        entries = List.copyOf(source);
        pathHashes = new int[entries.size()];
        stride = (entries.size() + 63) >>> 6;
        rowFilters = new long[64 * stride];
        pairs = new int[26 * ((entries.size() + BLOCK_SIZE - 1) / BLOCK_SIZE)];
        long[] timestamps = null;
        var applications = new ArrayList<IndexEntry>();
        var summaries = new ArrayList<Block>();
        for (int start = 0; start < entries.size(); start += BLOCK_SIZE) {
            int end = Math.min(entries.size(), start + BLOCK_SIZE);
            long names = 0, paths = 0;
            int shortest = Integer.MAX_VALUE, minDepth = 12;
            boolean hasApps = false;
            for (int i = start; i < end; i++) {
                IndexEntry entry = entries.get(i);
                var attributes = entry.item().attributes();
                if (attributes != null) {
                    if (timestamps == null) timestamps = new long[entries.size()];
                    timestamps[i] = attributes.modifiedMillis();
                }
                pathHashes[i] = entry.pathLower().hashCode();
                long filter = digits(entry.nameLower(), true) | digits(entry.pathLower(), false) | segments(entry.pathLower());
                for (long bits = filter; bits != 0; bits &= bits - 1)
                    rowFilters[(i >>> 6) + stride * Long.numberOfTrailingZeros(bits)] |= 1L << (i & 63);
                if (entry.item().kind() == ItemKind.APP) {
                    applications.add(entry);
                    hasApps = true;
                }
                int offset = summaries.size() * 26;
                names |= summarize(entry.nameLower(), offset, true) | summarize(entry.nameAcronym(), offset, true);
                paths |= summarize(entry.pathLower(), offset, false);
                shortest = Math.min(shortest, entry.nameLower().length());
                minDepth = Math.min(minDepth, entry.pathDepth());
            }
            summaries.add(new Block(start, end, names, paths, shortest, minDepth, hasApps));
        }
        modified = timestamps;
        apps = List.copyOf(applications);
        blocks = List.copyOf(summaries);
        // A group can reject 16k entries with the same conservative bounds as a block.
        var upper = new ArrayList<Block>();
        for (int start = 0; start < blocks.size(); start += GROUP_SIZE) {
            int end = Math.min(start + GROUP_SIZE, blocks.size());
            long names = 0, paths = 0;
            int shortest = Integer.MAX_VALUE, depth = 12;
            boolean hasApps = false;
            for (int i = start; i < end; i++) {
                Block b = blocks.get(i);
                names |= b.names();
                paths |= b.paths();
                shortest = Math.min(shortest, b.shortest());
                depth = Math.min(depth, b.minDepth());
                hasApps |= b.hasApps();
            }
            upper.add(new Block(start, end, names, paths, shortest, depth, hasApps));
        }
        groups = List.copyOf(upper);
    }

    public Block groupAt(int block) {
        return groups.get(block / GROUP_SIZE);
    }

    // Low ten bits record digit presence. The next thirty hash ordered
    // digit pairs. Fuzzy names allow gaps, while a path match must be
    // contiguous. Hash collisions only admit extra rows for full scoring.
    // Each token is checked independently so token order remains unrestricted.
    private static long digits(String text, boolean fuzzy) {
        long bits = 0;
        int previous = 0;
        for (int i = 0; i < text.length(); i++) {
            int digit = text.charAt(i) - '0';
            if (digit >= 0 && digit <= 9) {
                bits |= (long) previous << (10 + digit * 2);
                int bit = 1 << digit;
                bits |= bit;
                previous = fuzzy ? previous | bit : bit;
            } else if (!fuzzy) {
                previous = 0;
            }
        }
        return bits;
    }

    private static long segmentBit(int hash) {
        return 1L << (40 + Math.floorMod(hash, 24));
    }

    private static long segments(String path) {
        long bits = 0;
        int hash = 0;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '\\') {
                bits |= segmentBit(hash);
                hash = 0;
            } else {
                hash = 31 * hash + c;
            }
        }
        return bits | segmentBit(hash);
    }

    public static long requiredBits(SearchQuery query) {
        long bits = 0;
        for (String token : query.tokens()) bits |= digits(token, false);
        for (String hint : query.pathHints()) {
            if (!hint.isEmpty() && hint.indexOf('\\') < 0) bits |= segmentBit(hint.hashCode());
        }
        return bits;
    }

    /**
     * Intersect one 64-row column per required bit. Blocks start on word
     * boundaries. For nonzero requirements padding in the final word stays zero.
     */
    public long candidateRows(int base, long required) {
        long rows = -1L;
        while (required != 0 && rows != 0) {
            rows &= rowFilters[(base >>> 6) + stride * Long.numberOfTrailingZeros(required)];
            required &= required - 1;
        }
        return rows;
    }

    private long summarize(String text, int offset, boolean subsequence) {
        long bits = 0;
        int previous = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            bits |= bit(c);
            int letter = c - 'a';
            if (letter >= 0 && letter < 26) {
                pairs[offset + letter] |= previous;
                previous = (subsequence ? previous : 0) | (1 << letter);
            } else if (!subsequence) {
                previous = 0;
            }
        }
        return bits;
    }

    public boolean allowsPairs(int blockIndex, List<String> tokens) {
        for (String token : tokens) {
            for (int i = 1; i < token.length(); i++) {
                int a = token.charAt(i - 1) - 'a', b = token.charAt(i) - 'a';
                if (a >= 0 && a < 26 && b >= 0 && b < 26
                        && (pairs[blockIndex * 26 + b] & (1 << a)) == 0) return false;
            }
        }
        return true;
    }

    private static long bit(char c) {
        int bucket = c >= 'a' && c <= 'z' ? c - 'a'
                : c >= '0' && c <= '9' ? 26 + c - '0' : 36 + c % 28;
        return 1L << bucket;
    }

    public static long mask(String text) {
        long bits = 0;
        for (int i = 0; i < text.length(); i++) bits |= bit(text.charAt(i));
        return bits;
    }

    /** A hash collision only forces more work. The actual bonus always uses the full path. */
    public BitSet boostedBlocks(int[] sortedHashes) {
        BitSet result = new BitSet(blocks.size());
        if (sortedHashes.length == 0) return result;
        for (int i = 0; i < pathHashes.length; i++) {
            if (Arrays.binarySearch(sortedHashes, pathHashes[i]) >= 0) result.set(i / BLOCK_SIZE);
        }
        return result;
    }

    public List<IndexEntry> entries() { return entries; }
    public List<IndexEntry> apps() { return apps; }
    public List<Block> blocks() { return blocks; }
}
