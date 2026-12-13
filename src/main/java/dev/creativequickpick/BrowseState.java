package dev.creativequickpick;

import dev.creativequickpick.data.Settings.Sort;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/** Search is ephemeral. Store grid positions as item offsets, independent of column count. */
final class BrowseState {
    String selected = "";
    int sidebar;
    boolean showSources;
    final Map<String, Map<Sort, Integer>> offsets = new HashMap<>();

    int offset(String id, Sort sort) {
        return offsets.getOrDefault(id, Map.of()).getOrDefault(sort, 0);
    }

    void remember(String id, Sort sort, int index) {
        offsets.computeIfAbsent(id, key -> new EnumMap<>(Sort.class)).put(sort, index);
    }

    void reset() {
        selected = "";
        sidebar = 0;
        showSources = false;
        offsets.clear();
    }
}
