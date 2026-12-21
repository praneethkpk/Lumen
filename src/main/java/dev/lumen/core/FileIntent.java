package dev.lumen.core;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Explicit English file phrases. Resolve dates once per query, never stat files while typing. */
public record FileIntent(long from, long until, long minimum, long maximum, String label) {
    private static final Map<String,List<String>> TYPES = Map.of(
            "pdfs", List.of("pdf"), "videos", List.of("mp4","mkv","avi","mov","webm","m4v"),
            "photos", List.of("jpg","jpeg","png","heic","webp","bmp"),
            "images", List.of("jpg","jpeg","png","heic","webp","bmp","gif","svg"),
            "screenshots", List.of("png","jpg","jpeg","webp"),
            "spreadsheets", List.of("xls","xlsx","ods","csv"));
    private static final Pattern SIZE = Pattern.compile("(\\d{1,15}(?:\\.\\d{1,6})?)(b|kb|mb|gb|tb|kib|mib|gib)");
    private static final Set<String> LOCATIONS = Set.of("downloads","documents","desktop","pictures","videos","music");
    private static final Set<String> DATES = Set.of("today","yesterday","last week","this week","last month","this month","last year","this year");
    private static final Set<String> SIGNALS = Set.of("today","yesterday","week","month","year","days","larger","smaller","over","under","large","in");

    public boolean accepts(IndexItem file) {
        var attr = file.attributes();
        if (attr == null) return from == Long.MIN_VALUE && until == Long.MAX_VALUE
                && minimum == 0 && maximum == Long.MAX_VALUE;
        return attr.bytes() >= minimum && attr.bytes() <= maximum
                && attr.modifiedMillis() >= from && attr.modifiedMillis() < until;
    }

    static boolean dayRange(List<String> words, int start) {
        return start + 2 < words.size() && words.get(start+2).equals("days")
                && (words.get(start).equals("past") || words.get(start).equals("last"))
                && words.get(start+1).matches("[1-9][0-9]{0,3}");
    }

    static SearchQuery interpret(SearchQuery q, Clock clock) {
        var words = q.tokens();
        // Keep the Windows Photos app reachable without an explicit Apps scope.
        if (words.size() == 1 && words.getFirst().equals("photos") && !q.hasFilters()) return q;
        boolean likely = false;
        for (String t : words) {
            if (TYPES.containsKey(t) || SIGNALS.contains(t) || t.startsWith("size:") || t.startsWith("modified:")) {
                likely = true;
                break;
            }
        }
        if (likely && words.getFirst().equals("today")
                && q.raw().stripLeading().matches("(?i)today\\s*[+-].*")) return q;
        if (!likely || (!q.kinds().isEmpty() && !q.kinds().contains(ItemKind.FILE))) return q;
        var tokens = new ArrayList<String>();
        var paths = new ArrayList<>(q.pathHints());
        var extensions = q.extensions();
        var labels = new ArrayList<String>();
        long min = 0, max = Long.MAX_VALUE, from = Long.MIN_VALUE, until = Long.MAX_VALUE;
        for (int i=0; i<words.size(); i++) {
            String word = words.get(i);
            String next = i+1 < words.size() ? words.get(i+1) : "";
            if (TYPES.containsKey(word) && extensions.isEmpty()) {
                extensions = TYPES.get(word);
                labels.add(word);
                if (word.equals("screenshots")) tokens.add("screenshot");
                continue;
            }
            if (word.equals("in") && !next.isEmpty() && (LOCATIONS.contains(next)
                    || !labels.isEmpty() || !extensions.isEmpty())) {
                paths.add(next);
                labels.add("in "+next);
                i++;
                continue;
            }
            int start = i;
            if (word.equals("from") || word.equals("modified")) i++;
            if (i < words.size()) {
                boolean rolling = dayRange(words, i);
                int days = rolling ? Integer.parseInt(words.get(i+1)) : 0;
                String date = words.get(i);
                if (rolling) {
                    date += " " + days + " days";
                    i += 2;
                }
                if (date.startsWith("modified:")) date = date.substring(9).replace('-', ' ');
                if ((date.equals("last") || date.equals("this")) && i+1<words.size())
                    date += " " + words.get(++i);
                if (rolling || DATES.contains(date) && (words.size()>1 || word.startsWith("modified:") || q.hasFilters())) {
                    if (clock == null) clock = Clock.systemDefaultZone();
                    LocalDate day = LocalDate.now(clock);
                    LocalDate first = rolling ? day.minusDays(days-1L)
                            : date.endsWith("year") ? day.withDayOfYear(1)
                            : date.endsWith("month") ? day.withDayOfMonth(1)
                            : date.endsWith("week") ? day.minusDays(day.getDayOfWeek().getValue()-1) : day;
                    LocalDate end;
                    if (!rolling && (date.startsWith("last") || date.equals("yesterday"))) {
                        end = first;
                        first = date.endsWith("year") ? first.minusYears(1)
                                : date.endsWith("month") ? first.minusMonths(1)
                                : date.endsWith("week") ? first.minusWeeks(1) : first.minusDays(1);
                    } else end = day.plusDays(1);
                    from = Math.max(from, first.atStartOfDay(clock.getZone()).toInstant().toEpochMilli());
                    until = Math.min(until, end.atStartOfDay(clock.getZone()).toInstant().toEpochMilli());
                    labels.add(date);
                    continue;
                }
            }
            i = start;
            if (word.equals("large") && (TYPES.containsKey(next) || next.equals("files") || !extensions.isEmpty())) {
                min = Math.max(min, 100_000_000L);
                labels.add("≥100 MB");
                continue;
            }
            String value = null;
            boolean greater = true;
            if (word.startsWith("size:>") || word.startsWith("size:<")) {
                greater = word.charAt(5)=='>';
                value = word.substring(6);
            } else if (word.equals("over") || word.equals("under")) {
                greater = word.equals("over");
                value = next;
                i++;
            } else if ((word.equals("larger") || word.equals("smaller")) && next.equals("than") && i+2<words.size()) {
                greater = word.equals("larger");
                i += 2;
                value = words.get(i);
            }
            if (value != null) {
                if (i+1<words.size() && value.matches("\\d+(\\.\\d+)?")) value += words.get(++i);
                var match = SIZE.matcher(value);
                if (match.matches()) {
                    String unit = match.group(2);
                    int power = "bkmgt".indexOf(unit.charAt(0));
                    BigDecimal bytes = new BigDecimal(match.group(1)).multiply(
                            BigDecimal.valueOf(unit.contains("i") ? 1024 : 1000).pow(power));
                    try {
                        if (greater) min = Math.max(min, Math.addExact(bytes.longValueExact(),1));
                        else max = Math.min(max, bytes.longValueExact()-1);
                        labels.add((greater ? ">" : "<")+value);
                        continue;
                    } catch (ArithmeticException ignored) { /* preserve unsupported values as text */ }
                }
            }
            i = start;
            if (!word.equals("files") || words.size()==1) tokens.add(word);
        }
        if (labels.isEmpty()) return q;
        return new SearchQuery(q.raw(),tokens,Set.of(ItemKind.FILE),extensions,paths,q.exclusions(),q.recentHours(),
                new FileIntent(from,until,min,max,String.join(" · ",labels)));
    }
}
