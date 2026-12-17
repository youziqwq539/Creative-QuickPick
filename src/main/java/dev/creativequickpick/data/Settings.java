package dev.creativequickpick.data;

/** Per-instance client preferences. All dimensions are in scaled GUI pixels or percentages. */
public final class Settings {
    public enum Size { AUTO, MEDIUM, SMALL }
    public enum Sort { VANILLA, COLOR, TYPE, NAME }
    public enum RecipeSidebar { AUTO, QUICK_PICK, RESERVE }
    public static final int MIN_SLOT_SIZE = 12, DEFAULT_SLOT_SIZE = 18, MAX_SLOT_SIZE = 28;

    public Size size;
    public Sort sort;
    public int slotSize;
    public boolean sidebarCollapsed;
    public int opacity;
    public int accent;
    public int duration;
    public RecipeSidebar recipeSidebar;
    // Read the pre-1.0.3 preference once. Gson omits null fields on save.
    private Boolean reserveSpace;
    public boolean pinyin;
    public boolean globalSearch;
    public boolean remember;

    public Settings() {
        reset();
    }

    public void reset() {
        size = Size.AUTO;
        sort = Sort.VANILLA;
        slotSize = DEFAULT_SLOT_SIZE;
        sidebarCollapsed = false;
        opacity = 80;
        accent = 0xff784e;
        duration = 175;
        recipeSidebar = RecipeSidebar.AUTO;
        reserveSpace = null;
        pinyin = true;
        globalSearch = true;
        remember = true;
    }

    void normalize() {
        if (size == null) size = Size.AUTO;
        if (sort == null) sort = Sort.VANILLA;
        if (Boolean.TRUE.equals(reserveSpace)) recipeSidebar = RecipeSidebar.RESERVE;
        if (recipeSidebar == null) recipeSidebar = RecipeSidebar.AUTO;
        reserveSpace = null;
        slotSize = Math.clamp(slotSize, MIN_SLOT_SIZE, MAX_SLOT_SIZE);
        opacity = Math.clamp(opacity, 0, 100);
        accent &= 0xffffff;
        duration = Math.clamp(duration, 0, 2000);
    }
}
