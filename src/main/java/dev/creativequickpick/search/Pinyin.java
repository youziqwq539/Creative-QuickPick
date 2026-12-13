package dev.creativequickpick.search;

import com.ibm.icu.text.Transliterator;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/** Localized names, transliterated on demand. All lookups run on the client thread. */
final class Pinyin {
    // Loading the ICU rules is relatively expensive. Never access game objects on this worker.
    private static final CompletableFuture<Transliterator> HAN =
            CompletableFuture.supplyAsync(() -> Transliterator.getInstance("Han-Latin"));
    private static final String[][] NO_HAN = new String[0][];
    private final Map<Integer, String[]> readings = new HashMap<>();
    private final Map<String, String[][]> names = new HashMap<>();

    static void warmUp() {
        // Calling this method triggers class initialization without waiting for ICU.
    }

    void clear() {
        names.clear();
        readings.clear();
    }

    /** Create one reusable matcher per edit. Names and queries may contain mixed Han and Latin text. */
    Predicate<String> matcher(String query, boolean enabled) {
        String literal = query.toLowerCase(Locale.ROOT);
        if (!enabled || literal.chars().noneMatch(c -> Character.isLetter(c) && c < 0x0250)) {
            return name -> name.toLowerCase(Locale.ROOT).contains(literal);
        }
        String input = normalize(literal);
        boolean[] offsets = new boolean[input.length()];
        return name -> {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.contains(literal)) return true;
            String[][] units = names.computeIfAbsent(lower, this::tokenize);
            return units.length > 0 && match(units, input, offsets);
        };
    }

    private String[][] tokenize(String text) {
        if (text.codePoints().noneMatch(Pinyin::isHan)) return NO_HAN;
        return normalize(text).codePoints().mapToObj(cp -> readings.computeIfAbsent(cp, Pinyin::readingsOf))
                .toArray(String[][]::new);
    }

    private static boolean isHan(int cp) {
        return Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN;
    }

    private static String normalize(String text) {
        // NFD splits both ü and ǜ into u + diaeresis, followed by a possible tone mark.
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD).replace("u\u0308", "v");
        StringBuilder result = new StringBuilder(decomposed.length());
        decomposed.codePoints().filter(Character::isLetterOrDigit).forEach(result::appendCodePoint);
        return result.toString();
    }

    private static String[] readingsOf(int cp) {
        String character = Character.toString(cp);
        if (!isHan(cp)) return new String[] {character};
        // Han-Latin supplies one reading. Keep alternate pronunciations for common item names,
        // e.g. 重生锚 vs. 重锤 and 音乐唱片 vs. 快乐.
        String variants = switch (cp) {
            case '重' -> "zhong chong";
            case '长', '長' -> "chang zhang";
            case '乐', '樂' -> "yue le";
            case '行' -> "xing hang";
            case '镐', '鎬' -> "gao hao";
            case '弹', '彈' -> "dan tan";
            case '调', '調' -> "diao tiao";
            case '薄' -> "bao bo";
            case '传', '傳' -> "chuan zhuan";
            case '露' -> "lu lou";
            case '模' -> "mo mu";
            case '栅', '柵' -> "zha shan";
            case '粘' -> "nian zhan";
            case '壳', '殼' -> "ke qiao";
            case '藏' -> "cang zang";
            case '落' -> "luo la lao";
            case '朝' -> "chao zhao";
            case '柏' -> "bai bo";
            case '地' -> "di de";
            case '角' -> "jiao jue";
            case '率' -> "lv shuai";
            case '便' -> "bian pian";
            case '堡' -> "bao pu bu";
            case '塞' -> "sai se";
            case '着', '著' -> "zhe zhuo zhao zhu";
            case '降' -> "jiang xiang";
            default -> normalize(HAN.join().transliterate(character).toLowerCase(Locale.ROOT));
        };
        return (character + " " + variants).split(" ");
    }

    /**
     * Each character consumes its literal, a syllable or an initial. Traverse offsets backwards
     * so the same character cannot be consumed twice. This bounds work by name × query length
     * even when several consecutive characters have multiple possible readings.
     */
    private static boolean match(String[][] units, String input, boolean[] offsets) {
        Arrays.fill(offsets, false);
        int furthest = 0;
        for (String[] unit : units) {
            offsets[0] = true; // allow starting at any character
            int next = 0;
            for (int i = furthest; i >= 0; i--) {
                if (!offsets[i]) continue;
                offsets[i] = false;
                for (String part : unit) {
                    if (part.isEmpty() || part.charAt(0) != input.charAt(i)) continue;
                    int remaining = input.length() - i;
                    if (remaining <= part.length() && input.regionMatches(i, part, 0, remaining)) return true;
                    if (remaining > part.length() && input.startsWith(part, i)) {
                        offsets[i + part.length()] = true;
                        next = Math.max(next, i + part.length());
                    }
                    if (part.length() > 1 && part.charAt(0) < 128) {
                        offsets[i + 1] = true;
                        next = Math.max(next, i + 1);
                    }
                }
            }
            furthest = next;
        }
        return false;
    }
}
