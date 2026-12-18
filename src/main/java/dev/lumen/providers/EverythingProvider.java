package dev.lumen.providers;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.WString;
import dev.lumen.config.Config;
import dev.lumen.core.Hit;
import dev.lumen.core.SearchQuery;
import dev.lumen.core.UsageStore;

import java.util.ArrayList;
import java.util.List;

/**
 * Full-disk name search through the Everything SDK, when Everything is installed and its
 * service/database is loaded. Feature-detected at startup; absent on machines without
 * Everything, where the app behaves exactly as before.
 *
 * <p>Everything does the disk-wide filtering; results are then scored with the same ladder
 * as the local index and ranked slightly below local roots on ties, so configured folders
 * still win when both match.
 */
public final class EverythingProvider implements Provider {

    private final Config config;
    private final UsageStore usage;

    public EverythingProvider(Config config, UsageStore usage) {
        this.config = config;
        this.usage = usage;
    }

    public static boolean isAvailable() {
        try {
            Everything lib = Native.load("Everything64", Everything.class);
            return lib.Everything_IsDBLoaded();
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public String id() {
        return "everything";
    }

    @Override
    public int order() {
        return 20;
    }

    @Override
    public int minQueryLength() {
        return 2;
    }

    @Override
    public List<Hit> search(String query) {
        return search(SearchQuery.parse(query));
    }

    @Override
    public long timeoutMillis() { return 40; }

    // Native calls can outlive an interrupted Future. Serialize SDK state across requests.
    private static final java.util.concurrent.locks.ReentrantLock nativeLock =
            new java.util.concurrent.locks.ReentrantLock();

    @Override
    public List<Hit> search(SearchQuery query) {
        try {
            nativeLock.lockInterruptibly();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return List.of();
        }
        try {
            return nativeSearch(query);
        } finally {
            nativeLock.unlock();
        }
    }

    private List<Hit> nativeSearch(SearchQuery query) {
        if (query.tokens().isEmpty() || query.recentHours() != null) {
            return List.of();
        }

        Everything lib;
        try {
            lib = Native.load("Everything64", Everything.class);
        } catch (Throwable t) {
            return List.of();
        }
        if (!lib.Everything_IsDBLoaded()) {
            return List.of();
        }

        lib.Everything_Reset();
        lib.Everything_SetMatchPath(false);
        lib.Everything_SetMatchCase(false);
        lib.Everything_SetMatchWholeWord(false);
        lib.Everything_SetRegex(false);
        lib.Everything_SetMax(Math.min(config.maxResults * 2, 200));
        lib.Everything_SetOffset(0);

        String search = String.join(" ", query.tokens().stream()
                .map(t -> "\"" + t.replace("\"", "") + "\"").toList());
        lib.Everything_SetSearchW(new WString(search));
        if (!lib.Everything_QueryW(true)) {
            return List.of();
        }


        int count = lib.Everything_GetNumResults();
        char[] buffer = new char[32768];
        List<Hit> hits = new ArrayList<>(Math.min(count, config.maxResults));
        for (int i = 0; i < count && hits.size() < config.maxResults * 2; i++) {
            if (Thread.currentThread().isInterrupted()) return List.of();
            int length = lib.Everything_GetResultFullPathNameW(i, buffer, buffer.length);
            if (length <= 0 || length >= buffer.length) {
                continue;
            }
            String path = new String(buffer, 0, length);
            if (path.isBlank()) {
                continue;
            }

            Hit hit = DiskProvider.score(config, usage, query, path, lib.Everything_IsFolderResult(i), false);
            if (hit != null) hits.add(hit);
        }
        return hits;
    }

    interface Everything extends Library {
        void Everything_SetSearchW(WString lpSearch);

        void Everything_SetMatchPath(boolean bEnable);

        void Everything_SetMatchCase(boolean bEnable);

        void Everything_SetMatchWholeWord(boolean bEnable);

        void Everything_SetRegex(boolean bEnable);

        void Everything_SetMax(int dwMax);

        void Everything_SetOffset(int dwOffset);

        boolean Everything_QueryW(boolean bWait);

        int Everything_GetNumResults();

        boolean Everything_IsFolderResult(int index);

        int Everything_GetResultFullPathNameW(int dwIndex, char[] wBuf, int nBufLength);

        void Everything_Reset();

        int Everything_GetLastError();

        boolean Everything_IsDBLoaded();
    }
}