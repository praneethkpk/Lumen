package dev.lumen.platform;

import java.io.*;
import java.nio.file.*;
import java.util.zip.*;

public final class FileActions {
    private FileActions() {}

    public static Path create(Path folder, String name, boolean directory) throws IOException {
        if (name == null || name.isBlank() || name.equals(".") || name.equals("..")
                || name.matches(".*[\\\\/:].*") || name.endsWith(".")
                || name.matches("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?"))
            throw new IOException("Choose a single file name");
        Path child = folder.resolve(name);
        return directory ? Files.createDirectory(child) : Files.createFile(child);
    }

    public static Path zip(Path source) throws IOException {
        if (source.getParent() == null || Files.isSymbolicLink(source)) throw new IOException("Invalid source");
        Path archive = source.resolveSibling(source.getFileName() + ".zip");
        // CREATE_NEW never replaces an existing file.
        var output = Files.newOutputStream(archive, StandardOpenOption.CREATE_NEW);
        try (var zip = new ZipOutputStream(new BufferedOutputStream(output));
             var paths = Files.walk(source)) {
            var iterator = paths.iterator();
            while (iterator.hasNext()) {
                Path path = iterator.next();
                if (Files.isSymbolicLink(path)) continue;
                String relative = source.getParent().relativize(path).toString().replace('\\','/');
                boolean folder = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
                if (!folder && !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue;
                zip.putNextEntry(new ZipEntry(relative + (folder ? "/" : "")));
                if (!folder) Files.copy(path, zip);
                zip.closeEntry();
            }
        } catch (IOException | RuntimeException ex) {
            Files.deleteIfExists(archive);
            throw ex;
        }
        return archive;
    }

    public static boolean run(Path path, boolean folder, String action, String name) {
        Path here = folder ? path : path.getParent();
        if (here == null) return false;
        try {
            switch (action) {
                case "New file", "New folder" -> create(here, name, action.equals("New folder"));
                case "Compress to ZIP" -> zip(path);
                case "Move to Recycle Bin" -> {
                    if (path.getParent() == null) return false;
                    return java.awt.Desktop.getDesktop().moveToTrash(path.toFile());
                }
                case "Open terminal here" -> {
                    if (!Files.isDirectory(here)) return false;
                    String exe = Path.of(System.getenv("SystemRoot"), "System32", "cmd.exe").toString();
                    var info = new com.sun.jna.platform.win32.ShellAPI.SHELLEXECUTEINFO();
                    info.lpFile = exe;
                    info.lpParameters = "/d";
                    info.lpDirectory = here.toString();
                    info.nShow = 1;
                    return com.sun.jna.platform.win32.Shell32.INSTANCE.ShellExecuteEx(info);
                }
                default -> { return false; }
            }
            return true;
        } catch (IOException | RuntimeException ex) { return false; }
    }
}
