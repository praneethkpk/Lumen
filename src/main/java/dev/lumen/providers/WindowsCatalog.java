package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;

/** Persistent, non-elevated OLE DB client. Only the disk worker touches the streams. */
final class WindowsCatalog implements Provider, AutoCloseable {
    private final Config config;
    private final UsageStore usage;
    private volatile Process process;
    private BufferedReader input;
    private BufferedWriter output;
    private volatile boolean closed;
    private volatile boolean ready;
    private volatile boolean answered;

    boolean warm() { return running() && answered; }

    WindowsCatalog(Config config, UsageStore usage) {
        this.config = config;
        this.usage = usage;
    }

    public String id() { return "windows-catalog"; }
    public List<Hit> search(String raw) { return search(SearchQuery.parse(raw)); }

    // A fixed program, never interpolated with user input. Each request is a single
    // base64 UTF-8 SQL line. Each response is zero or more typed paths and a dot.
    private static final String CLIENT = """
            $ErrorActionPreference = 'Stop'
            $connection = New-Object System.Data.OleDb.OleDbConnection
            $connection.ConnectionString = 'Provider=Search.CollatorDSO;Extended Properties=Application=Windows;'
            $connection.Open()
            $cmd = $connection.CreateCommand()
            $cmd.CommandTimeout = 2
            $cmd.CommandText = 'SELECT TOP 1 System.ItemUrl FROM SYSTEMINDEX'
            $cmd.ExecuteReader().Close()
            [Console]::WriteLine('ready')
            while ($null -ne ($line = [Console]::ReadLine())) {
                try {
                    $cmd.CommandText = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($line))
                    $reader = $cmd.ExecuteReader()
                    try {
                        while ($reader.Read()) {
                            if ($reader.IsDBNull(0) -or $reader.IsDBNull(1)) { continue }
                            $attributes = [long]$reader.GetValue(1)
                            if ($attributes -band 6) { continue }
                            $kind = if ($attributes -band 16) { 'D' } else { 'F' }
                            [Console]::WriteLine($kind + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($reader.GetString(0))))
                        }
                    } finally { $reader.Close() }
                } catch { [Console]::WriteLine('error') }
                [Console]::WriteLine('.')
            }
            $connection.Close()
            """;

    // Only the serial disk worker opens or reconnects. No polling while idle.
    private long retryAfter;
    private int failures;

    boolean open() {
        if (running()) return true;
        if (retryAfter != 0 && System.nanoTime() - retryAfter < 0) return false;
        if (closed) return false;
        try {
            ready = false;
            answered = false;
            Path location = Path.of(WindowsCatalog.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path worker = java.nio.file.Files.isDirectory(location)
                    ? location.resolveSibling("lib").resolve("CatalogWorker.exe")
                    : location.resolveSibling("CatalogWorker.exe");
            Path exe = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            ProcessBuilder builder = java.nio.file.Files.isRegularFile(worker)
                    ? new ProcessBuilder(worker.toString())
                    : new ProcessBuilder(exe.toString(), "-NoLogo", "-NoProfile", "-NonInteractive",
                    "-Command", CLIENT);
            process = builder.redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (closed) { close(); return false; }
            input = process.inputReader(StandardCharsets.US_ASCII);
            output = process.outputWriter(StandardCharsets.US_ASCII);
            if ("ready".equals(input.readLine()) && !closed) {
                failures = 0;
                ready = true;
                return true;
            }
        } catch (java.net.URISyntaxException | IOException | RuntimeException ignored) {
            // Unsupported or disabled Windows Search.
        }
        disconnect();
        retryAfter = System.nanoTime() + 30_000_000_000L;
        return false;
    }

    static String sql(SearchQuery query, int max) {
        List<String> terms = new ArrayList<>();
        for (String token : query.tokens()) {
            String literal = token.replace("\"", "").replace("*", "").replace("'", "''");
            if (literal.isBlank() || literal.length() > 128 || terms.size() >= 12) return null;
            String term = "'\"" + literal + "*\"'";
            terms.add("(CONTAINS(System.FileName, " + term + ") OR CONTAINS(System.Search.Contents, " + term + "))");
        }
        if (terms.isEmpty()) return null;
        return "SELECT TOP " + Math.min(200, max * 2)
                + " System.ItemPathDisplay, System.FileAttributes FROM SYSTEMINDEX WHERE SCOPE='file:' AND "
                + String.join(" AND ", terms);
    }

    public List<Hit> search(SearchQuery query) {
        String statement = sql(query, config.maxResults);
        if (closed || statement == null || (!running() && !open())) return List.of();
        List<Hit> hits = new ArrayList<>();
        try {
            output.write(Base64.getEncoder().encodeToString(statement.getBytes(StandardCharsets.UTF_8)));
            output.newLine();
            output.flush();
            boolean failed = false;
            // Drain cancelled replies so that rows never leak into the next query.
            for (String line; (line = input.readLine()) != null;) {
                if (line.equals(".")) {
                    if (!failed) {
                        failures = 0;
                        answered = true;
                    }
                    return failed ? List.of() : hits;
                }
                if (line.equals("error")) {
                    failed = true;
                    if (++failures >= 3) break;
                    continue;
                }
                if (Thread.currentThread().isInterrupted()) continue;
                String path = new String(Base64.getDecoder().decode(line.substring(1)), StandardCharsets.UTF_8);
                Hit hit = DiskProvider.score(config, usage, query, path, line.startsWith("D"), true);
                if (hit != null) hits.add(hit);
            }
        } catch (IOException | RuntimeException ignored) {
            // A disconnected worker must never be reused with a partial response.
        }
        disconnect();
        return List.of();
    }

    boolean running() {
        Process child = process;
        return ready && !closed && child != null && child.isAlive();
    }

    public void close() {
        closed = true;
        disconnect();
    }

    // Invoked on the same serial worker as search. Unlike close(), this permits reopening.
    void sleep() { disconnect(); }

    private void disconnect() {
        ready = false;
        Process child = process;
        if (child != null) child.destroyForcibly();
        process = null;
    }
}
