package dev.creativequickpick.search;

import com.ibm.icu.text.Collator;
import com.ibm.icu.text.RuleBasedCollator;
import com.ibm.icu.util.ULocale;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

final class ItemOrder {
    private ItemOrder() {}

    static Collator collator(String language) {
        ULocale locale = new ULocale(language);
        if ("zh".equals(locale.getLanguage())) locale = locale.setKeywordValue("collation", "pinyin");
        Collator collator = Collator.getInstance(locale);
        collator.setStrength(Collator.SECONDARY);
        if (collator instanceof RuleBasedCollator rules) rules.setNumericCollation(true);
        return collator;
    }

    // LinkedHashMap keeps families in order of first appearance. TreeMap orders the color
    // or collation keys. Equal keys always retain the source order, including variants.
    static <T, K> List<T> group(List<T> source, Predicate<T> missing, Function<T, K> key,
                                Map<K, List<T>> groups) {
        for (T item : source) {
            if (!missing.test(item)) groups.computeIfAbsent(key.apply(item), k -> new ArrayList<>()).add(item);
        }
        // A missing entry's original index is also the lookup key for its saved item ID.
        List<T> result = new ArrayList<>(source);
        int i = 0;
        for (List<T> group : groups.values()) {
            for (T item : group) {
                while (missing.test(source.get(i))) i++;
                result.set(i++, item);
            }
        }
        return List.copyOf(result);
    }
}
