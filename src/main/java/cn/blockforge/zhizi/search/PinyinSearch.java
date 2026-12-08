package cn.blockforge.zhizi.search;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Plain text and Mandarin search on either side of the connection. */
public final class PinyinSearch {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SEPARATORS = Pattern.compile("[\\s'’]+");
    private static final Pattern ROMAN_QUERY = Pattern.compile("[a-z0-9]+");
    private static final Pattern HAN = Pattern.compile("\\p{IsHan}");
    private static final int MAX_CACHED_NAMES = 2048;
    private static final LinkedHashMap<String, Aliases> CACHE = new LinkedHashMap<>(32, 0.75f, true);

    private PinyinSearch() {}

    public static Query query(String value) {
        String plain = value.strip().toLowerCase(Locale.ROOT);
        if (plain.isEmpty()) return new Query("", "");
        String compact = SEPARATORS.matcher(MARKS.matcher(Normalizer.normalize(plain, Normalizer.Form.NFD))
            .replaceAll("")).replaceAll("");
        return new Query(plain, ROMAN_QUERY.matcher(compact).matches() ? compact : "");
    }

    public record Query(String plain, String romanized) {
        public boolean isEmpty() { return plain.isEmpty(); }

        public boolean matches(String name) {
            if (isEmpty() || name.toLowerCase(Locale.ROOT).contains(plain)) return true;
            if (romanized.isEmpty() || !HAN.matcher(name).find()) return false;
            var alias = aliases(name);
            return alias.full().contains(romanized) || alias.initials().contains(romanized);
        }
    }

    private record Aliases(String full, String initials) {}

    private static synchronized Aliases aliases(String name) {
        var cached = CACHE.get(name);
        if (cached != null) return cached;
        var full = new StringBuilder();
        var initials = new StringBuilder();
        boolean inLatinWord = false;
        for (int offset = 0; offset < name.length();) {
            int codePoint = name.codePointAt(offset);
            offset += Character.charCount(codePoint);
            String reading = Readings.lookup(codePoint);
            if (reading != null) {
                full.append(reading);
                initials.append(reading.charAt(0));
                inLatinWord = false;
            } else if (codePoint < 128 && Character.isLetterOrDigit(codePoint)) {
                char letter = (char) Character.toLowerCase(codePoint);
                full.append(letter);
                if (!inLatinWord) initials.append(letter);
                inLatinWord = true;
            } else {
                inLatinWord = false;
                if (Character.isLetter(codePoint)) {
                    full.append(' ');
                    initials.append(' ');
                }
            }
        }
        var value = new Aliases(full.toString(), initials.toString());
        CACHE.put(name, value);
        if (CACHE.size() > MAX_CACHED_NAMES) CACHE.pollFirstEntry();
        return value;
    }

    private record Readings(short[] byCodePoint, List<String> syllables) {
        private static final Readings TABLE = load();

        static String lookup(int codePoint) {
            if (codePoint >= TABLE.byCodePoint().length) return null;
            int index = TABLE.byCodePoint()[codePoint];
            return index == 0 ? null : TABLE.syllables().get(index - 1);
        }

        private static Readings load() {
            var stream = PinyinSearch.class.getResourceAsStream("/pinyin-readings.tsv");
            if (stream == null) throw new IllegalStateException("Missing pinyin readings");
            var syllables = new ArrayList<String>();
            var readings = new short[Character.MAX_CODE_POINT + 1];
            int last = 0;
            try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null;) {
                    if (line.startsWith("#")) continue;
                    int tab = line.indexOf('\t');
                    syllables.add(line.substring(0, tab));
                    for (int offset = tab + 1; offset < line.length();) {
                        int codePoint = line.codePointAt(offset);
                        readings[codePoint] = (short) syllables.size();
                        last = Math.max(last, codePoint);
                        offset += Character.charCount(codePoint);
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read pinyin readings", e);
            }
            return new Readings(java.util.Arrays.copyOf(readings, last + 1), List.copyOf(syllables));
        }
    }
}
