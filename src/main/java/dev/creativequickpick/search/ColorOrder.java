package dev.creativequickpick.search;

import java.util.function.Predicate;

/** Colour ordering rules independent of the client, textures and registries. */
final class ColorOrder {
    private ColorOrder() {}

    // Without common tags, require both ends of a dye family in this namespace.
    // Red sand and blue ice have colour prefixes but are not dye variants.
    static boolean dyeVariant(String path, String dye, Predicate<String> registered) {
        int start = path.lastIndexOf('/') + 1;
        int end = start + dye.length();
        if (!path.startsWith(dye, start) || end >= path.length() || path.charAt(end) != '_') return false;
        String folder = path.substring(0, start), suffix = path.substring(end);
        return registered.test(folder + "white" + suffix) && registered.test(folder + "black" + suffix);
    }

    /** Start just before red, with brighter shades first. Neutrals follow pink, white to black. */
    static int rgbKey(int rgb) {
        int r = rgb >>> 16 & 255, g = rgb >>> 8 & 255, b = rgb & 255;
        int max = Math.max(r, Math.max(g, b));
        int delta = max - Math.min(r, Math.min(g, b));
        int band = 360;
        if (delta > Math.max(12, max / 8)) {
            int hue = max == r ? 60 * (g - b) / delta
                    : max == g ? 120 + 60 * (b - r) / delta
                    : 240 + 60 * (r - g) / delta;
            band = (hue + 360 + 12) % 360;
        }
        return band * 256 + 255 - max;
    }
}
