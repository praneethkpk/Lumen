package dev.lumen.ui;

import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;

final class ResultDrag {
    private ResultDrag() {}

    static java.io.File dragFile(IndexItem item) {
        if (item.kind() != ItemKind.FILE && item.kind() != ItemKind.FOLDER) return null;
        try {
            var path = java.nio.file.Path.of(item.path());
            return path.isAbsolute() ? path.toFile() : null;
        } catch (java.nio.file.InvalidPathException invalid) {
            return null;
        }
    }
}
