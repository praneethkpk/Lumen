package dev.lumen.providers;

import dev.lumen.calc.Expression;
import dev.lumen.calc.Units;
import dev.lumen.core.Hit;
import dev.lumen.core.IndexItem;
import dev.lumen.core.ItemKind;
import dev.lumen.util.Numbers;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.time.*;
import dev.lumen.calc.Rates;
import java.util.Locale;

/**
 * Inline calculator and unit converter.
 *
 * <p>Always ranks above file results when it matches: if you typed an expression you
 * meant the expression.
 */
public final class CalculatorProvider implements Provider {

    private static final int SCORE = 100_000;

    private static final Pattern PERCENT = Pattern.compile("([+-]?[\\d.]+)\\s*%\\s*of\\s*([+-]?[\\d.]+)");
    private static final Pattern DAYS = Pattern.compile("today\\s*([+-])\\s*(\\d+)\\s*(days?|weeks?|months?|years?)");
    private static final Pattern ZONE = Pattern.compile("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)\\s+(\\S+)\\s+(?:in|to)\\s+(\\S+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BASE = Pattern.compile("(0x[0-9a-f]+|0b[01]+|\\d+)\\s+(?:in|to)\\s+(decimal|binary|hex|octal)");
    private static final Pattern FX = Pattern.compile("([+-]?[\\d.]+)\\s*([a-z]{3})\\s+(?:in|to)\\s+([a-z]{3})");
    private static final Pattern SET = Pattern.compile("([a-z][a-z0-9_]*)\\s*=\\s*(.+)");
    private static final Pattern WORD = Pattern.compile("\\b[a-z][a-z0-9_]*\\b");
    private final Map<String,String> variables = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.ArrayDeque<Hit> history = new java.util.ArrayDeque<>();
    private final Rates rates;

    public CalculatorProvider() { this(new Rates(null)); }
    public CalculatorProvider(Rates rates) { this.rates = rates; }

    public synchronized void accept(IndexItem item) {
        if (item.kind() != ItemKind.CALC || !item.subtitle().endsWith("Enter copies")) return;
        String expression = item.subtitle().split("   ·", 2)[0];
        var assignment = SET.matcher(expression.toLowerCase(Locale.ROOT));
        if (assignment.matches() && variables.size() < 100) variables.put(assignment.group(1), item.path());
        history.removeIf(h -> h.item().equals(item));
        history.addFirst(new Hit(item, SCORE));
        if (history.size() > 12) history.removeLast();
    }

    private static ZoneId zone(String code) {
        String key = code.toUpperCase(Locale.ROOT);
        if (key.equals("IST")) return ZoneId.of("Asia/Kolkata");
        if (key.equals("EST")) return ZoneOffset.ofHours(-5);
        return code.contains("/") ? ZoneId.of(code) : ZoneId.of(key, ZoneId.SHORT_IDS);
    }

    private static List<Hit> answer(String q, String text) {
        return List.of(new Hit(new IndexItem(text, q + "   ·   Enter copies", text, ItemKind.CALC), SCORE));
    }

    private List<Hit> special(String q) {
        String text = q.toLowerCase(Locale.ROOT);
        if (text.equals("history")) {
            synchronized (this) {
                var hits = new java.util.ArrayList<Hit>();
                for (Hit entry : history) hits.add(new Hit(entry.item(), SCORE - hits.size()));
                return hits;
            }
        }
        var pct = PERCENT.matcher(text);
        if (pct.matches()) return single(q, Double.parseDouble(pct.group(1)) * Double.parseDouble(pct.group(2)) / 100, null);
        var day = DAYS.matcher(text);
        if (day.matches()) {
            long n = Long.parseLong(day.group(1) + day.group(2));
            LocalDate today = LocalDate.now();
            return answer(q, (switch (day.group(3).charAt(0)) {
                case 'w' -> today.plusWeeks(n);
                case 'm' -> today.plusMonths(n);
                case 'y' -> today.plusYears(n);
                default -> today.plusDays(n);
            }).toString());
        }
        var tz = ZONE.matcher(q);
        if (tz.matches()) {
            int hour = Integer.parseInt(tz.group(1));
            if (hour < 1 || hour > 12) return List.of();
            ZoneId from = zone(tz.group(4));
            var time = LocalDate.now(from).atTime(hour % 12 + (tz.group(3).equalsIgnoreCase("pm") ? 12 : 0),
                    tz.group(2) == null ? 0 : Integer.parseInt(tz.group(2))).atZone(from)
                    .withZoneSameInstant(zone(tz.group(5)));
            return answer(q, time.toLocalTime() + " " + tz.group(5) + " · " + time.toLocalDate());
        }
        var base = BASE.matcher(text);
        if (base.matches()) {
            String input = base.group(1);
            var value = input.startsWith("0b") ? new java.math.BigInteger(input.substring(2), 2)
                    : input.startsWith("0x") ? new java.math.BigInteger(input.substring(2), 16) : new java.math.BigInteger(input);
            return answer(q, value.toString(switch (base.group(2)) {
                case "hex" -> 16; case "octal" -> 8; case "binary" -> 2; default -> 10;
            }));
        }
        var fx = FX.matcher(text);
        if (fx.matches()) {
            var table = rates.current();
            if (table != null) {
                var result = table.convert(fx.group(1), fx.group(2).toUpperCase(Locale.ROOT), fx.group(3).toUpperCase(Locale.ROOT));
                if (result != null) return answer(q + " · ECB " + table.date(), result);
            }
        }
        var assign = SET.matcher(text);
        boolean setting = assign.matches();
        String body = setting ? assign.group(2) : text;
        String replaced = variables.isEmpty() ? body : WORD.matcher(body).replaceAll(m ->
                variables.containsKey(m.group()) ? "(" + variables.get(m.group()) + ")" : m.group());
        if (setting || !body.equals(replaced)) {
            Double result = Expression.evaluate(replaced);
            if (result != null) return single(q, result, null);
        }
        return List.of();
    }

    @Override
    public boolean background() { return false; }

    @Override
    public String id() {
        return "calculator";
    }

    @Override
    public List<String> aliases() {
        return List.of("calc", "=");
    }

    @Override
    public int minQueryLength() {
        return 2;
    }

    @Override
    public int order() {
        return 0;
    }

    @Override
    public List<Hit> search(String query) {
        String q = query.trim();
        if (q.length() < 2 || q.length() > 120) {
            return List.of();
        }

        try {
            var extra = special(q);
            if (!extra.isEmpty()) return extra;
        } catch (RuntimeException invalid) { return List.of(); }
        Units.Result conversion = Units.convert(q);
        if (conversion != null) {
            return single(q, conversion.value(), conversion.unit());
        }

        if (!looksLikeMath(q)) {
            return List.of();
        }

        Double value = Expression.evaluate(q);
        if (value == null) {
            return List.of();
        }
        return single(q, value, null);
    }

    private static List<Hit> single(String query, double value, String unit) {
        String formatted = Numbers.format(value);
        if (formatted == null) {
            return List.of();
        }
        String title = unit == null ? formatted : formatted + " " + unit;
        String subtitle = query + "   ·   Enter copies";
        return List.of(new Hit(new IndexItem(title, subtitle, title, ItemKind.CALC), SCORE));
    }

    private static boolean looksLikeMath(String q) {
        if (!q.chars().anyMatch(Character::isDigit)) {
            return false;
        }
        String trimmed = q.trim();
        // Keep date-like and phone-like inputs out of the calculator: 2025-03-04 or
        // 1-800-... should be searched for, not evaluated as arithmetic.
        if (trimmed.matches("\\d{4}[-/]\\d{1,2}([-/]\\d{1,2})?")
                || trimmed.matches("\\d{1,4}[-/]\\d{3,4}")) {
            return false;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return lower.contains("+") || lower.contains("-") || lower.contains("*") || lower.contains("/")
                || lower.contains("%") || lower.contains("^") || lower.contains("(");
    }
}
