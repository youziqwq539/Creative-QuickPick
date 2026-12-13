package dev.creativequickpick.search;

import java.util.Locale;
import java.util.function.Predicate;

/** Parse once per edit. Use the same namespace/path matching as the creative search tree. */
record SearchQuery(Mode mode, String text, String namespace, String path, Predicate<String> matchesName) {
    enum Mode { ITEM, TAG, SOURCE }

    static SearchQuery parse(String query, Pinyin pinyin, boolean usePinyin) {
        String text = query.strip().toLowerCase(Locale.ROOT);
        Mode mode = text.startsWith("#") ? Mode.TAG : text.startsWith("@") ? Mode.SOURCE : Mode.ITEM;
        if (mode != Mode.ITEM) text = text.substring(1).strip();
        int separator = mode == Mode.SOURCE ? -1 : text.indexOf(':');
        String namespace = separator < 0 ? "" : text.substring(0, separator).strip();
        String path = text.substring(separator + 1).strip();
        return new SearchQuery(mode, text, namespace, path, pinyin.matcher(path, usePinyin));
    }

    boolean matchesId(String namespace, String path) {
        return namespace.contains(this.namespace) && path.contains(this.path);
    }
}
