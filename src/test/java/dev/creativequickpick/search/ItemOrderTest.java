package dev.creativequickpick.search;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class ItemOrderTest {
    @Test void typeKeepsFamilyAndVariantOrder() {
        var original = List.of("oak_stairs", "oak_planks", "birch_planks", "birch_stairs", "oak_stairs");
        var ordered = ItemOrder.group(original, String::isEmpty, s -> s.substring(s.indexOf('_')), new LinkedHashMap<>());
        assertEquals(List.of("oak_stairs", "birch_stairs", "oak_stairs", "oak_planks", "birch_planks"), ordered);
        assertEquals("oak_planks", original.get(1));
    }

    @Test void keepsMissingIdsAtTheirExactIndices() {
        var original = List.of("", "2a", "", "", "1a", "1b", "2b", "");
        assertEquals(List.of("", "1a", "", "", "1b", "2a", "2b", ""),
                ItemOrder.group(original, String::isEmpty, s -> s.charAt(0), new TreeMap<>()));
        var missing = List.of("", "");
        assertEquals(missing, ItemOrder.group(missing, String::isEmpty, s -> s.charAt(0), new TreeMap<>()));
    }

    @Test void chineseNamesUsePinyinOrder() {
        for (String language : List.of("zh_cn", "zh_tw")) {
            var names = List.of("钻石", "蓝色羊毛", "红色羊毛", "白色羊毛", "石头");
            assertEquals(List.of("白色羊毛", "红色羊毛", "蓝色羊毛", "石头", "钻石"),
                    ItemOrder.group(names, String::isEmpty, ItemOrder.collator(language)::getCollationKey, new TreeMap<>()));
        }
    }

    @Test void localizedNameOrderIsNaturalAndStableForMatchingKeys() {
        var names = List.of("Oak 10", "birch", "oak 2", "Birch", "Acacia");
        assertEquals(List.of("Acacia", "birch", "Birch", "oak 2", "Oak 10"),
                ItemOrder.group(names, String::isEmpty, ItemOrder.collator("en_us")::getCollationKey, new TreeMap<>()));
    }
}
