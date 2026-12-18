package dev.lumen.content;

import dev.lumen.core.SearchQuery;
import java.nio.file.*;
import java.util.*;

/** Read the public project sources and mutate only generated fixtures in target. */
public class WorkspaceSmoke {
    public static void main(String[] args) throws Exception {
        var tmp = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "workspace-");
        var db = tmp.resolve("content.db");
        var folder = Files.createDirectory(tmp.resolve("Résumé 東京"));
        for (int i=0; i<100; i++) Files.writeString(folder.resolve(i+".txt"), "lumentesttoken");
        var note = Files.writeString(folder.resolve("résumé.md"), "lumentesttoken " + "padding ".repeat(80));
        var policy = new Policy(List.of(Path.of("src/main/java").toAbsolutePath().toString(), folder.toString()),
                "java,txt,md", List.of(), 100, 65536);
        var failures = new ArrayList<String>();
        try (var source = new ContentProvider(db)) {
            Crawl.run(db, policy, () -> true);
            var code = source.lookup(SearchQuery.parse("SearchSnapshot ext:java"));
            if (code.isEmpty()) failures.add("workspace Java lookup");
            var query = SearchQuery.parse("lumentesttoken ext:md");
            var hits = source.lookup(query);
            if (hits.size() != 1) failures.add("filtered match beyond first 64");
            var old = SearchQuery.parse("padding ext:md");
            if (source.lookup(old).isEmpty()) failures.add("unicode path");
            Files.writeString(note, "editedcopy");
            if (!source.lookup(old).isEmpty()) failures.add("stale excerpt after edit");
            Crawl.run(db, policy, () -> true);
            if (source.lookup(SearchQuery.parse("editedcopy")).size() != 1) failures.add("refresh");
            Files.delete(note);
            if (!source.lookup(SearchQuery.parse("editedcopy")).isEmpty()) failures.add("deleted note");
            System.out.println("Workspace hits " + code.size() + ", failures " + failures);
            if (!failures.isEmpty()) throw new AssertionError(failures);
        }
    }
}
