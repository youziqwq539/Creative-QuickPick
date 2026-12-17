package dev.creativequickpick;

import dev.creativequickpick.data.Settings;

/** Scaled GUI pixels. Both hit testing and painting use these rectangles. */
record Layout(int left, int top, int panelWidth, int panelHeight, int expandedSide, int side, int slotSize) {
    static final int STEP = 18, NAV = 20;
    static final int ICONS = 29;
    private static final int MIN_PANEL = ICONS + 7 + 9 * STEP + 11;
    private static final int TIGHT_PANEL = ICONS + 2 + 9 * STEP + 7;
    private static final int JEI_RIGHT = 4 * STEP + 12; // Four columns and both six-pixel insets.
    private static final int JEI_LEFT = 42 + 12; // Bookmark and history buttons, including insets.

    private static Layout fitPanel(int width, int height, Settings settings, boolean reserve) {
        int maxWidth = switch (settings.size) {
            case AUTO -> 718;
            case MEDIUM -> 488;
            case SMALL -> 362;
        };
        int maxRows = switch (settings.size) {
            case AUTO -> 22;
            case MEDIUM -> 12;
            case SMALL -> 8;
        };
        int pad = Math.clamp(width / 38, 4, 18);
        int budget = Math.min(maxWidth, width - 2 * pad);
        if (reserve) {
            int margin = Math.clamp((width - 246) / 2, JEI_RIGHT, 112);
            budget = Math.min(budget, Math.max(MIN_PANEL, width - 2 * margin));
        }
        // Anchor the panel to the original 18-pixel layout. Zooming the catalogue or
        // shrinking the sidebar redistributes the inner area without moving the panel.
        int expanded = budget < 320 ? ICONS : Math.clamp(budget / 4, 96, 128);
        int baseCols = Math.max(9, (budget - expanded - 18) / STEP);
        int baseRows = Math.clamp((height - 2 * Math.min(12, pad) - 68) / STEP, 1, maxRows);
        int h = baseRows * STEP + 68;
        int w = expanded + 18 + baseCols * STEP;
        // At 320px, trim only the grid insets so three JEI columns and all nine hotbar slots fit.
        if (reserve && width < MIN_PANEL + JEI_LEFT + 3 * STEP + 12) w = TIGHT_PANEL;
        int left = (width - w) / 2;
        // At high GUI scales, give the item list the extra space before centering.
        if (reserve) left = Math.min(left, Math.max(JEI_LEFT, width - w - JEI_RIGHT));
        return new Layout(left, (height - h) / 2, w, h, expanded,
                settings.sidebarCollapsed ? ICONS : expanded, settings.slotSize);
    }

    static Layout fit(int width, int height, Settings settings, int toolbar, boolean jeiLoaded) {
        boolean reserve = switch (settings.recipeSidebar) {
            case AUTO -> jeiLoaded;
            case QUICK_PICK -> false;
            case RESERVE -> true;
        };
        Layout base = fitPanel(width, height, settings, reserve);
        if (toolbar <= base.top) return base;
        // Use existing top/bottom margins first. Only take grid rows if necessary.
        if (base.panelHeight + toolbar + 3 > height)
            base = fitPanel(width, height - toolbar + 6, settings, reserve);
        int y = Math.max(toolbar, (height + toolbar - base.panelHeight) / 2);
        return new Layout(base.left, y, base.panelWidth, base.panelHeight,
                base.expandedSide, base.side, base.slotSize);
    }

    Layout withSide(int value) {
        return new Layout(left, top, panelWidth, panelHeight, expandedSide,
                Math.clamp(value, ICONS, expandedSide), slotSize);
    }
    boolean canFold() { return expandedSide > ICONS; }
    Rect foldButton() { return new Rect(gx(), top+5, 16, 17); }
    int navRows() { return (panelHeight - 74) / NAV; }
    int bodyWidth() { return end() - gx(); }
    int bodyHeight() { return panelHeight - 68; }
    int cols() { return bodyWidth() / slotSize; }
    int rows() { return bodyHeight() / slotSize; }
    int columns(boolean saved) { return saved ? 9 : cols(); }
    int rows(boolean saved) { return saved ? Math.min(9, bodyHeight() / STEP) : rows(); }
    int step(boolean saved) { return saved ? STEP : slotSize; }
    int gridX(boolean saved) { return saved ? savedX() : gx(); }
    int right() { return left + panelWidth(); }
    int bottom() { return top + panelHeight; }
    int gx() { return left + side + (panelWidth == TIGHT_PANEL ? 2 : 7); }
    // Leave three pixels for the animated category entrance above the footer.
    int gy() { return top + 26; }
    int end() { return right() - (panelWidth == TIGHT_PANEL ? 7 : 11); }
    Rect gridTrack(boolean saved) {
        return new Rect(end()+1, gy(), Math.min(8, right()-end()-1), rows(saved)*step(saved));
    }
    int hotY() { return bottom() - 24; }
    int navY() { return top + 46; }
    boolean compact() { return side < 80; }
    int queryWidth() { return Math.clamp(bodyWidth() * 8 / STEP, 76, 162); }
    int scopeWidth() { return bodyWidth() < 14 * STEP ? 20 : 48; }
    int queryX() { return end() - scopeWidth() - queryWidth(); }
    Rect sortButton() {
        int width = bodyWidth() >= 350 ? 64 : 22;
        return new Rect(queryX() - width - 4, top + 5, width, 17);
    }
    Rect sortMenu() {
        Rect button = sortButton();
        int width = 104;
        int x = Math.max(gx(), button.x() + button.w() - width);
        return new Rect(x, button.y() + button.h() + 2, width, 4 + 19 * Settings.Sort.values().length);
    }
    Rect sortOption(Settings.Sort mode) {
        Rect menu = sortMenu();
        return new Rect(menu.x() + 2, menu.y() + 2 + 19 * mode.ordinal(), menu.w() - 4, 19);
    }
    int savedX() { return gx() + (bodyWidth() - 9 * STEP) / 2; }
    int invY() { return top + 51 + (bodyHeight() - 54) / 2; }

    int rowLimit(int count, boolean saved) {
        int columns = columns(saved);
        return Math.max(0, (count + columns - 1) / columns - rows(saved));
    }
    int scrollFor(int firstIndex, int count, boolean saved) {
        return Math.clamp(firstIndex / columns(saved), 0, rowLimit(count, saved));
    }
    Rect cell(int visibleIndex, boolean saved, int shift) {
        int columns = columns(saved), step = step(saved);
        return new Rect(gridX(saved) + visibleIndex % columns * step,
                gy() + shift + visibleIndex / columns * step, step, step);
    }
    int gridIndex(int x, int y, int scroll, boolean saved, int shift) {
        int columns = columns(saved), step = step(saved);
        int dx = x - gridX(saved);
        int dy = y - gy() - shift;
        if (dx < 0 || dx >= columns * step || dy < 0 || dy >= rows(saved) * step) return -1;
        return (dy / step + scroll) * columns + dx / step;
    }

    record Rect(int x, int y, int w, int h) {
        boolean hit(double mx, double my) { return mx >= x && mx < x+w && my >= y && my < y+h; }
        int[] center() { return new int[] { x+w/2, y+h/2 }; }
    }

    Rect hotbar(int i) { return new Rect(gx() + i * STEP, hotY(), STEP, STEP); }

    Rect inventory(int slot, int shift) {
        int x = savedX(), y = invY() + shift;
        if (slot >= 36 && slot < 45) return hotbar(slot - 36);
        if (slot >= 9 && slot < 36) return new Rect(x + (slot - 9) % 9 * STEP, y + (slot - 9) / 9 * STEP, STEP, STEP);
        return switch (slot) {
            case 5, 6, 7, 8 -> new Rect(x + (slot-5) % 2 * STEP, y - 44 + (slot-5) / 2 * STEP, STEP, STEP);
            case 45 -> new Rect(x + 144, y - 44, STEP, STEP);
            case 46 -> new Rect(x + 144, y - 26, STEP, STEP);
            default -> throw new IllegalArgumentException("Invisible inventory slot " + slot);
        };
    }
}
