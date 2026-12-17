package dev.quickpicknetwork;

import com.mojang.logging.LogUtils;
import dev.creativequickpick.QuickPickScreen;
import dev.creativequickpick.data.Library;
import dev.creativequickpick.data.Settings.Sort;
import dev.creativequickpick.search.Catalog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;

import static com.mojang.blaze3d.platform.InputConstants.*;

/** Runs on the client thread. All inventory changes go through the real picker UI. */
final class InventoryChecks {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String CATEGORY = "联机建材";
    private static String categoryId;

    private InventoryChecks() {}

    static void first(Minecraft mc, QuickPickScreen screen) {
        check(mc.player.getInventory().isEmpty() && mc.player.getInventory().getSelectedSlot() == 0
                && screen.getMenu().getCarried().isEmpty(), "Fresh player has empty inventory and selected slot 1");
        check(new Library().categories().isEmpty() && screen.gridColumns() == 25,
                "Isolated category storage and default 640x360 layout");
        click(screen, screen.nav("minecraft:colored_blocks"));
        check(hover(screen, 0).is(Items.WOOL.white()) && new Library().settings.sort == Sort.VANILLA,
                "Default order matches vanilla on the dedicated server");
        sort(screen, Sort.COLOR);
        // Wool and concrete families now also include stairs and slabs.
        int concrete = 0;
        while (concrete < screen.gridColumns() && !hover(screen, concrete).is(Items.CONCRETE.red())) concrete++;
        check(hover(screen, 0).is(Items.WOOL.red()) && concrete < screen.gridColumns(),
                "Same dye stays together without server-side common tags");
        click(screen, screen.nav("minecraft:building_blocks"));
        sort(screen, Sort.TYPE);
        check(hover(screen, 0).is(Items.OAK_LOG) && hover(screen, 4).is(Items.SPRUCE_LOG),
                "Type sorting groups log families on a vanilla server");
        sort(screen, Sort.NAME);
        int pick = find(screen, "zsg", Items.DIAMOND_PICKAXE);
        drag(screen, screen.cell(pick), screen.hotbar(0));
        check(mc.player.getMainHandItem().is(Items.DIAMOND_PICKAXE), "Global pinyin search and drag to main hand");
        int stone = find(screen, "minecraft:stone", Items.STONE);
        press(screen, mc.options.keyHotbarSlots[2].getDefaultKey().getValue());
        verifyInventory(mc, screen, false, "Stone shortcut");

        click(screen, screen.nav("create"));
        for (char c : CATEGORY.toCharArray()) screen.charTyped(new CharacterEvent(c));
        press(screen, KEY_RETURN);
        categoryId = category().id();
        // In edit mode the normal hover slot is suppressed. Repeat the two queries
        // using the exact indices observed before opening the editor.
        screen.queryBox().setValue("minecraft:stone");
        click(screen, screen.cell(stone));
        screen.queryBox().setValue("zsg");
        click(screen, screen.cell(pick));
        action(screen, 1);
        action(screen, 0);
        check(category().items().size() == 2, "Two selected items added to the local category");
        verifyInventory(mc, screen, false, "Editing category");
    }

    static void second(Minecraft mc, QuickPickScreen screen) {
        verifyInventory(mc, screen, false, "After server round trip");
        verifyCategory(screen);
        screen.queryBox().setValue("@minecraft");
        hover(screen, 0);
        press(screen, KEY_S);
        check(screen.firstVisibleIndex() == screen.gridColumns(), "S scrolled the multiplayer catalogue one row");
        press(screen, KEY_W);
        check(screen.firstVisibleIndex() == 0, "W returned the catalogue to the top");
        screen.queryBox().setValue("");
        click(screen, screen.foldButton());
    }

    static void folded(Minecraft mc, QuickPickScreen screen) {
        check(screen.gridColumns() == 30 && new Library().settings.sidebarCollapsed, "Folded sidebar has 30 columns");
        click(screen, screen.nav("settings"));
        int x = (screen.width - 292) / 2, y = (screen.height - 224) / 2 + 53;
        drag(screen, new int[]{x + 185, y}, new int[]{x + 275, y});
        press(screen, KEY_ESCAPE);
        check(screen.gridColumns() == 19 && screen.gridRows() == 9
                && screen.hotbar(8)[0] - screen.hotbar(0)[0] == 8 * 18, "28px catalogue with fixed nine-slot hotbar");
        verifyCategory(screen);
        take(screen, "minecraft:oak_log", Items.OAK_LOG, 8);
        take(screen, "minecraft:diamond_helmet", Items.DIAMOND_HELMET, 3);
        equip(screen, 3, false);
        check(mc.player.getInventory().getItem(39).is(Items.DIAMOND_HELMET), "Moved helmet from slot 4 to armor");
        take(screen, "minecraft:torch", Items.TORCH, 4);
        equip(screen, 4, true);
        check(mc.player.getOffhandItem().is(Items.TORCH), "Moved torch from slot 5 to offhand");
        verifyCategory(screen);
        verifyInventory(mc, screen, true, "Equipment and hotbar");
    }

    static void rejoined(Minecraft mc, QuickPickScreen screen) {
        verifyInventory(mc, screen, true, "Reconnected player");
        var settings = new Library().settings;
        check(settings.slotSize == 28 && settings.sidebarCollapsed && screen.gridColumns() == 19,
                "Reconnected with original zoom and sidebar state");
        click(screen, screen.nav(categoryId));
        verifyCategory(screen);
        check(settings.sort == Sort.NAME, "Name order survives disconnect and rejoin");
        sort(screen, Sort.VANILLA);
        check(new Library().settings.sort == Sort.VANILLA, "Restored default order after rejoin");

        int width = screen.width, height = screen.height;
        Catalog catalog = new Catalog();
        catalog.refresh();
        var available = catalog.search("@minecraft", null);
        screen.queryBox().setValue("@minecraft");
        screen.resize(320, 240);
        check(screen.gridColumns() == 9 && screen.gridRows() == 5 && screen.foldButton() == null,
                "Narrow layout preserved the search and 28px grid");
        int[] p = screen.cell(0);
        screen.mouseScrolled(p[0], p[1], 0, -10000);
        int last = available.size() - 1 - screen.firstVisibleIndex();
        check(last >= 0 && last < screen.gridRows() * screen.gridColumns()
                && ItemStack.matches(available.getLast(), hover(screen, last)), "Scrolled to last available item at 320x240");
        screen.resize(width, height);
        p = screen.cell(0);
        screen.mouseScrolled(p[0], p[1], 0, 10000);
        check(screen.firstVisibleIndex() == 0 && ItemStack.matches(available.getFirst(), hover(screen, 0)),
                "Returned to first item at original dimensions");
        screen.queryBox().setValue("");
        verifyCategory(screen);
        verifyInventory(mc, screen, true, "After resize and scrolling");
    }

    private static Library.Category category() {
        return new Library().categories().stream().filter(c -> CATEGORY.equals(c.name())).findFirst()
                .orElseThrow(() -> new AssertionError("Missing local category " + CATEGORY));
    }

    private static void verifyCategory(QuickPickScreen screen) {
        var c = category();
        check(c.id().equals(categoryId) && c.items().size() == 2
                && "minecraft:stone".equals(c.itemId(0)) && "minecraft:diamond_pickaxe".equals(c.itemId(1))
                && hover(screen, 0).is(Items.STONE) && hover(screen, 1).is(Items.DIAMOND_PICKAXE)
                && hover(screen, 2).isEmpty(), "Custom category matches persisted IDs, order and count");
    }

    private static void verifyInventory(Minecraft mc, QuickPickScreen screen, boolean equipped, String label) {
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            Item expected = switch (i) {
                case 0 -> Items.DIAMOND_PICKAXE;
                case 2 -> Items.STONE;
                case 8 -> equipped ? Items.OAK_LOG : Items.AIR;
                case 39 -> equipped ? Items.DIAMOND_HELMET : Items.AIR;
                case 40 -> equipped ? Items.TORCH : Items.AIR;
                default -> Items.AIR;
            };
            ItemStack actual = inv.getItem(i);
            int count = i == 2 ? 64 : 1;
            if (expected == Items.AIR ? !actual.isEmpty() : !actual.is(expected) || actual.getCount() != count) {
                throw new AssertionError(label + " slot " + i + " expected " + expected + ", got " + actual);
            }
        }
        check(inv.getSelectedSlot() == 0 && screen.getMenu().getCarried().isEmpty(),
                label + " verified all item positions, counts, main-hand selection and empty cursor");
    }

    private static void equip(QuickPickScreen screen, int from, boolean offhand) {
        click(screen, screen.nav("inventory"));
        int start = screen.hotbar(0)[0] - 9;
        int bodyWidth = screen.getGuiLeft() + screen.getXSize() - 11 - start;
        int x = start + (bodyWidth - 9 * 18) / 2 + 9 + (offhand ? 144 : 0);
        int y = screen.getGuiTop() + 51 + (screen.getYSize() - 68 - 54) / 2 - 44 + 9;
        click(screen, screen.hotbar(from));
        click(screen, new int[]{x, y});
        click(screen, screen.nav(categoryId));
    }

    private static void action(QuickPickScreen screen, int index) {
        click(screen, new int[]{screen.getGuiLeft() + screen.getXSize() - 11 - (6 - index) * 49 + 20,
                screen.hotbar(0)[1] - 18});
    }

    private static int find(QuickPickScreen screen, String query, Item desired) {
        screen.queryBox().setValue(query);
        for (int i = 0; i < screen.gridRows() * screen.gridColumns(); i++) {
            if (hover(screen, i).is(desired)) return i;
        }
        throw new AssertionError("Search " + query + " did not show " + desired);
    }

    private static void take(QuickPickScreen screen, String query, Item item, int index) {
        int found = find(screen, query, item);
        drag(screen, screen.cell(found), screen.hotbar(index));
        int[] bar = screen.hotbar(index);
        screen.mouseMoved(bar[0], bar[1]);
        var slot = screen.getSlotUnderMouse();
        check(slot != null && slot.getItem().is(item) && slot.getItem().getCount() == 1,
                query + " dragged to slot " + (index + 1));
    }

    private static ItemStack hover(QuickPickScreen screen, int i) {
        int[] xy = screen.cell(i);
        screen.mouseMoved(xy[0], xy[1]);
        var slot = screen.getSlotUnderMouse();
        return slot == null ? ItemStack.EMPTY : slot.getItem().copy();
    }

    private static MouseButtonEvent mouse(int[] xy, int button) {
        return new MouseButtonEvent(xy[0], xy[1], new MouseButtonInfo(button, 0));
    }

    private static void press(QuickPickScreen screen, int key) {
        screen.keyPressed(new KeyEvent(key, 0, 0));
        screen.keyReleased(new KeyEvent(key, 0, 0));
    }

    private static void sort(QuickPickScreen screen, Sort order) {
        click(screen, screen.sortButton());
        click(screen, screen.sortOption(order));
    }

    private static void click(QuickPickScreen screen, int[] xy) {
        if (xy == null) throw new AssertionError("Missing click target");
        screen.mouseMoved(xy[0], xy[1]);
        screen.mouseClicked(mouse(xy, MOUSE_BUTTON_LEFT), false);
        screen.mouseReleased(mouse(xy, MOUSE_BUTTON_LEFT));
    }

    private static void drag(QuickPickScreen screen, int[] from, int[] to) {
        screen.mouseClicked(mouse(from, MOUSE_BUTTON_LEFT), false);
        screen.mouseDragged(mouse(to, MOUSE_BUTTON_LEFT), to[0] - from[0], to[1] - from[1]);
        screen.mouseReleased(mouse(to, MOUSE_BUTTON_LEFT));
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        LOG.info("[QP-NET] OK {}", label);
    }
}
