package dev.lumen.calc;

import java.io.*;
import java.math.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** ECB reference rates per EUR. Only the public feed URL leaves the process. */
public final class Rates {
    private static final String URL = "https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml";
    private static final Pattern DATE = Pattern.compile("time=['\"]([0-9-]+)['\"]");
    private static final Pattern RATE = Pattern.compile("currency=['\"]([A-Z]{3})['\"]\\s+rate=['\"]([0-9.]+)['\"]");
    public record Table(LocalDate date, Map<String, BigDecimal> values) {
        public String convert(String amount, String from, String to) {
            if (!values.containsKey(from) || !values.containsKey(to)) return null;
            return new BigDecimal(amount).multiply(values.get(to)).divide(values.get(from), 2,
                    RoundingMode.HALF_UP).toPlainString() + " " + to;
        }
    }
    private static final int LIMIT = 65536;
    public static Table parse(byte[] data) {
        if (data.length > LIMIT) throw new IllegalArgumentException();
        var xml = new String(data, StandardCharsets.UTF_8);
        var d = DATE.matcher(xml);
        if (!d.find() || !xml.contains("</gesmes:Envelope>")) throw new IllegalArgumentException();
        var values = new HashMap<String,BigDecimal>();
        values.put("EUR", BigDecimal.ONE);
        var m = RATE.matcher(xml);
        while (m.find()) {
            var value = new BigDecimal(m.group(2));
            if (value.signum() <= 0 || values.put(m.group(1), value) != null) throw new IllegalArgumentException();
        }
        if (!values.containsKey("USD") || values.size() < 20) throw new IllegalArgumentException();
        return new Table(LocalDate.parse(d.group(1)), Map.copyOf(values));
    }

    private final Path cache;
    private volatile Table table;
    private volatile long retry;
    public Rates(Path file) {
        cache = file;
        try (var stream = Rates.class.getResourceAsStream("/ecb-daily.xml")) {
            table = parse(stream.readNBytes(LIMIT + 1));
        } catch (IOException | RuntimeException ignored) {}
        if (file != null && Files.isRegularFile(file)) {
            try (var stream = Files.newInputStream(file)) {
                var saved = parse(stream.readNBytes(LIMIT + 1));
                if (table == null || !saved.date.isBefore(table.date)) table = saved;
                retry = Files.getLastModifiedTime(file).toMillis() + Duration.ofDays(1).toMillis();
            } catch (IOException | RuntimeException ignored) {}
        }
    }

    public Table current() {
        if (cache != null && System.currentTimeMillis() >= retry) refresh();
        return table;
    }

    private synchronized void refresh() {
        if (System.currentTimeMillis() < retry) return;
        retry = System.currentTimeMillis() + Duration.ofHours(1).toMillis();
        Thread.startVirtualThread(() -> {
            try {
                var conn = URI.create(URL).toURL().openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(4000);
                byte[] data;
                try (var in = conn.getInputStream()) { data = in.readNBytes(LIMIT + 1); }
                Table fresh = parse(data);
                if (table != null && fresh.date.isBefore(table.date)) return;
                Files.createDirectories(cache.getParent());
                Path tmp = Files.createTempFile(cache.getParent(), "rates", ".tmp");
                try {
                    Files.write(tmp, data);
                    Files.move(tmp, cache, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } finally { Files.deleteIfExists(tmp); }
                table = fresh;
                retry = System.currentTimeMillis() + Duration.ofDays(1).toMillis();
            } catch (IOException | RuntimeException ignored) { /* Keep last known rates. */ }
        });
    }
}
