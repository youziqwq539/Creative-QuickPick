package dev.quickpicktest;

import com.mojang.logging.LogUtils;
import dev.creativequickpick.QuickPickScreen;
import dev.creativequickpick.data.Library;
import dev.creativequickpick.data.Settings.RecipeSidebar;
import dev.creativequickpick.data.Settings.Sort;
import dev.creativequickpick.search.Catalog;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Util;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static com.mojang.blaze3d.platform.InputConstants.*;

/** Included only by -Psmoke. Run in the disposable development game directory. */
public final class Smoke implements ClientModInitializer {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String LEVEL = "world";
    private static final String[] QUERIES = {"zsg", "zuanshigao", "钻石gao", "zsgao"};
    private static final long DEADLINE = Util.getMillis() + 180_000;
    private static LevelStorageSource storage;
    private static CompletableFuture<Void> resources;
    private static Path screenshots;
    private static long settleAt;
    private static int frames, step, failures;
    private static boolean done;
    private static ItemStack first, second;
    private static String uid;
    private static int originalWidth, expandedGridWidth, foldedGridWidth;
    private static ItemStack scrolled;
    private static int heldOffset, anchor;
    private static List<ItemStack> sourceItems;
    private static List<Item> vanillaColors, sortedColors;
    private static final int SURVIVAL = 49;
    private static final String[] COLOR_MODS = {"another_furniture", "dye_depot", "pomelo_building_materials"};
    private static List<String> modOriginal, modSorted;

    // A slow client may process ten ticks before drawing a single frame.
    @Override
    public void onInitializeClient() {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment()) return;
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) ->
                ScreenEvents.afterExtract(screen).register((s, graphics, x, y, delta) -> frame()));
        LevelExtractionEvents.END_EXTRACTION.register(context -> {
            if (Minecraft.getInstance().gui.screen() == null) frame();
        });
        ClientTickEvents.END_CLIENT_TICK.register(Smoke::tick);
    }

    private static void frame() {
        if (!done && Util.getMillis() >= settleAt) frames++;
    }

    private static void tick(Minecraft mc) {
        if (done) return;
        try {
            if (Util.getMillis() > DEADLINE) throw new IllegalStateException("Timed out on " + mc.gui.screen());
            if (mc.gui.overlay() != null || frames < 2) return;
            if (storage == null) {
                if (!mc.isGameLoadFinished()) return;
                Path run = mc.gameDirectory.toPath().toAbsolutePath().normalize();
                if (!run.endsWith("run") || mc.level != null || mc.getConnection() != null) {
                    LOG.error("[QP-SMOKE] Skipping outside an idle development run directory");
                    done = true;
                    return;
                }
                if (!(mc.gui.screen() instanceof TitleScreen || mc.gui.screen() instanceof AccessibilityOnboardingScreen)) return;
                if (resources == null) {
                    // Do not call onboarding.onClose(), which would persist an options change.
                    mc.gui.setScreen(new TitleScreen());
                    mc.getLanguageManager().setSelected("zh_cn");
                    resources = mc.reloadResourcePacks();
                    LOG.info("[QP-SMOKE] Reloading zh_cn for this session");
                    return;
                }
                if (!resources.isDone()) return;
                resources.join();
                check("钻石镐".equals(I18n.get("item.minecraft.diamond_pickaxe")), "Chinese name loaded");
                start(mc, run);
                return;
            }
            if (mc.level == null || mc.player == null || mc.gameMode == null) {
                if (mc.gui.screen() instanceof TitleScreen) throw new IllegalStateException("World load failed");
                return;
            }
            if (!ownWorld(mc)) throw new IllegalStateException("Unexpected world, stopping test actions");
            if (step == 0 && mc.gui.screen() != null && !(mc.gui.screen() instanceof PauseScreen)) return;
            if (step == SURVIVAL) {
                if (mc.player.hasInfiniteMaterials()) return;
                check(mc.gui.screen() instanceof InventoryScreen, "Server switched player to survival and restored vanilla inventory");
                finish(mc);
                return;
            }
            if (!mc.player.hasInfiniteMaterials()) throw new IllegalStateException("Expected creative mode");
            mc.gui.toastManager().clear();
            runStep(mc);
            step++;
            frames = 0;
            settleAt = Util.getMillis() + 380;
        } catch (Exception | AssertionError error) {
            LOG.error("[QP-SMOKE] Aborted at step {}", step, error);
            failures++;
            finish(mc);
        }
    }

    private static void start(Minecraft mc, Path run) throws IOException {
        // A separate storage root makes it impossible to open an existing save by name.
        Path root = Files.createTempDirectory(run, "qp-smoke-");
        storage = LevelStorageSource.createDefault(root);
        screenshots = Files.createDirectories(run.resolve("screenshots"));
        LevelSettings settings = new LevelSettings("QuickPick smoke", GameType.CREATIVE,
                new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), false, WorldDataConfiguration.DEFAULT);
        LOG.info("[QP-SMOKE] Creating isolated flat world in {}", root);
        new WorldOpenFlows(mc, storage).createFreshLevel(LEVEL, settings, new WorldOptions(2026L, false, false),
                access -> access.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions(), new TitleScreen());
    }

    private static boolean ownWorld(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        return storage != null && server != null && server.getWorldPath(LevelResource.ROOT)
                .toAbsolutePath().normalize().equals(storage.getBaseDir().resolve(LEVEL));
    }

    private static void runStep(Minecraft mc) throws IOException {
        if (Boolean.getBoolean("qp.colors") && step > 0) {
            checkModColors(mc, (QuickPickScreen) mc.gui.screen());
            return;
        }
        if (step == 0 || step == 14 || step == 23 || step == 32 || step == 44) {
            mc.gui.toastManager().clear();
            // Exercise the same screen replacement as opening the inventory in game.
            mc.gui.setScreen(new InventoryScreen(mc.player));
            if (!(mc.gui.screen() instanceof QuickPickScreen screen))
                throw new IllegalStateException("Inventory was not replaced: " + mc.gui.screen());
            scale(mc, screen, 2);
            if (step == 0) click(screen, screen.nav("all_items"));
            return;
        }
        if (!(mc.gui.screen() instanceof QuickPickScreen screen))
            throw new IllegalStateException("Lost creative screen: " + mc.gui.screen());

        switch (step) {
            case 1 -> {
                capture(mc, "00-all-items");
                click(screen, screen.nav("minecraft:building_blocks"));
            }
            case 2 -> {
                capture(mc, "01-building");
                boolean jei = FabricLoader.getInstance().isModLoaded("jei");
                if (Boolean.getBoolean("qp.jei")) check(jei, "JEI loaded in the JEI profile");
                expandedGridWidth = jei ? 288 : 450;
                foldedGridWidth = jei ? 363 : 549;
                check(new Library().settings.recipeSidebar == RecipeSidebar.AUTO
                                && screen.gridColumns() == expandedGridWidth / 18,
                        "Automatic sidebar matches installed mods before opening settings");
                if (jei) {
                    int right = screen.getGuiLeft() + screen.getXSize();
                    check(screen.width - right >= 112 && screen.getGuiLeft() >= 112,
                            "JEI item and bookmark columns fit on first open");
                    screen.mouseMoved(right + 12, screen.height / 2);
                    check(screen.getSlotUnderMouse() == null
                                    && !screen.mouseScrolled(right + 12, screen.height / 2, 0, -1)
                                    && screen.firstVisibleIndex() == 0,
                            "JEI area has no QuickPick slot or wheel handler");
                    check(!ScreenMouseEvents.allowMouseScroll(screen).invoker()
                                    .allowMouseScroll(screen, screen.width - 16, 64, 0, -1),
                            "JEI handles scrolling in its item grid");
                }
                check(new Library().settings.sort == Sort.VANILLA && hover(screen, 0).is(Items.OAK_LOG),
                        "Initial sort uses the vanilla building tab order");
                click(screen, screen.cell(0));
                first = screen.getMenu().getCarried().copy();
                check(!first.isEmpty(), "Mouse picked up the first item");
                click(screen, screen.hotbar(0));
                check(screen.getMenu().getCarried().isEmpty() && ItemStack.matches(first, slot(mc, 0)),
                        "Mouse placed the item in slot 1");
            }
            case 3 -> {
                if (Boolean.getBoolean("qp.jei")) {
                    capture(mc, "01-jei-page");
                    check(screen.firstVisibleIndex() == 0, "JEI paging leaves the QuickPick grid in place");
                }
                // At 1280x720 and GUI scale 2 this lies beyond the vanilla 45-item viewport.
                int[] point = screen.cell(screen.width >= 600 && screen.height >= 320 ? 46 : 1);
                screen.mouseMoved(point[0], point[1]);
                var hovered = screen.getSlotUnderMouse();
                second = hovered == null ? ItemStack.EMPTY : hovered.getItem().copy();
                int key = mc.options.keyHotbarSlots[1].getDefaultKey().getValue();
                screen.keyPressed(new KeyEvent(key, 0, 0));
                screen.keyReleased(new KeyEvent(key, 0, 0));
                check(!second.isEmpty() && ItemStack.isSameItemSameComponents(second, slot(mc, 1))
                                && slot(mc, 1).getCount() == second.getMaxStackSize(),
                        "Shortcut placed a full stack in slot 2");
                screen.queryBox().setValue(QUERIES[0]);
            }
            case 4, 5, 6 -> {
                int index = step - 4;
                String query = QUERIES[index];
                capture(mc, "0" + (index + 2) + "-search");
                boolean found = false;
                for (int i = 0; i < 9; i++) {
                    int[] point = screen.cell(i);
                    if (point == null || point[0] < 0) break;
                    screen.mouseMoved(point[0], point[1]);
                    var slot = screen.getSlotUnderMouse();
                    if (slot == null || !slot.hasItem()) break;
                    if (slot.getItem().is(Items.DIAMOND_PICKAXE)) {
                        click(screen, point);
                        click(screen, screen.hotbar(index + 2));
                        found = slot(mc, index + 2).is(Items.DIAMOND_PICKAXE);
                        break;
                    }
                }
                check(found, "Diamond pickaxe via " + query);
                screen.queryBox().setValue(index + 1 < QUERIES.length ? QUERIES[index + 1] : "");
            }
            case 7 -> {
                drag(screen,screen.cell(0),screen.hotbar(5));
                check(slot(mc,5).is(Items.DIAMOND_PICKAXE) && screen.getMenu().getCarried().isEmpty(),"Mixed initials and drag to slot 6");
                click(screen, screen.nav("saved"));
            }
            case 8 -> {
                capture(mc, "05-saved");
                check(!screen.isInventoryOpen() && screen.getMenu().items.size() == 81, "Saved hotbars");
                // Only use an empty preset in the dedicated test profile.
                int free=8;
                while (free>=0 && !mc.getHotbarManager().get(free).isEmpty()) free--;
                if (free>=0) {
                    int key=mc.options.keyHotbarSlots[free].getDefaultKey().getValue();
                    int save=mc.options.keySaveHotbarActivator.getDefaultKey().getValue();
                    int load=mc.options.keyLoadHotbarActivator.getDefaultKey().getValue();
                    screen.keyPressed(new KeyEvent(save, 0, 0));
                    press(screen,key);
                    screen.keyReleased(new KeyEvent(save, 0, 0));
                    check(ItemStack.matches(screen.getMenu().items.get(9*free),first),"Save preset shortcut");
                    click(screen,screen.hotbar(0));
                    click(screen,screen.hotbar(8));
                    screen.keyPressed(new KeyEvent(load, 0, 0));
                    press(screen,key);
                    screen.keyReleased(new KeyEvent(load, 0, 0));
                    check(ItemStack.matches(slot(mc,0),first) && slot(mc,8).isEmpty(),"Load preset shortcut");
                }
                click(screen, screen.nav("inventory"));
            }
            case 9 -> {
                capture(mc, "06-inventory");
                check(screen.isInventoryOpen() && ItemStack.matches(first, slot(mc, 0)), "Player inventory");
                int x=screen.getGuiLeft()+screen.getXSize()-11;
                int cols=(x-screen.hotbar(0)[0]+9)/18;
                int inventoryX=screen.hotbar(0)[0]+(cols-9)*9;
                int inventoryY=screen.getGuiTop()+27+(screen.getYSize()-68-54)/2+24+9;
                click(screen,screen.hotbar(0));
                click(screen,new int[]{inventoryX,inventoryY});
                check(ItemStack.matches(first,mc.player.getInventory().getItem(9)),"Inventory main storage slot 9");
                click(screen,new int[]{inventoryX,inventoryY});
                click(screen,new int[]{inventoryX+144,inventoryY-44});
                check(ItemStack.matches(first,mc.player.getOffhandItem()),"Inventory offhand slot");
                click(screen,new int[]{inventoryX+144,inventoryY-44});
                click(screen,screen.hotbar(0));
                click(screen,screen.hotbar(4));
                click(screen,new int[]{inventoryX+144,inventoryY-26});
                check(screen.getMenu().getCarried().isEmpty() && slot(mc,4).isEmpty(),"Inventory trash slot");
                click(screen, screen.nav("minecraft:building_blocks"));
            }
            case 10 -> {
                check(!screen.isInventoryOpen(), "Returned to item grid");
                scale(mc, screen, 0);
            }
            case 11 -> {
                capture(mc, "07-compact");
                if (FabricLoader.getInstance().isModLoaded("jei"))
                    check(screen.getGuiLeft() >= 54 && screen.width - screen.getGuiLeft() - screen.getXSize() >= 66,
                            "JEI item list and bookmark buttons fit at maximum GUI scale");
                scale(mc, screen, 1);
            }
            case 12 -> capture(mc, "08-wide");
            case 13 -> screen.onClose();
            case 15 -> {
                check(ItemStack.matches(first, slot(mc, 0)) && ItemStack.isSameItemSameComponents(second, slot(mc, 1)),
                        "Hotbar retained after reopening");
                capture(mc, "09-reopened");
                originalWidth=screen.getXSize();
                click(screen,screen.nav("settings"));
            }
            case 16 -> {
                capture(mc,"10-settings");
                click(screen,new int[]{screen.width/2+55,screen.height/2+13});
                press(screen, KEY_ESCAPE);
                check(screen.gridColumns() == 25 && new Library().settings.recipeSidebar == RecipeSidebar.QUICK_PICK,
                        "Explicit opt-out restores full grid");
                click(screen,screen.nav("settings"));
                click(screen,new int[]{screen.width/2+110,screen.height/2+13});
                press(screen, KEY_ESCAPE);
                check(screen.gridColumns() == 16 && new Library().settings.recipeSidebar == RecipeSidebar.RESERVE,"Recipe sidebar space persisted");
            }
            case 17 -> {
                capture(mc,"11-reserved");
                click(screen,screen.nav("settings"));
                click(screen,new int[]{screen.width/2-90,screen.height/2+94});
                click(screen,new int[]{screen.width/2+110,screen.height/2-77});
                press(screen, KEY_ESCAPE);
                check(screen.getXSize()<originalWidth && new Library().settings.size.name().equals("SMALL"),"Manual small layout");
                click(screen,screen.nav("settings"));
                click(screen,new int[]{screen.width/2+50,screen.height/2-77});
                press(screen, KEY_ESCAPE);
                check(screen.getXSize()<=originalWidth && screen.gridRows()==12 && new Library().settings.size.name().equals("MEDIUM"),"Manual medium layout");
                click(screen,screen.nav("settings"));
                click(screen,new int[]{screen.width/2-90,screen.height/2+94});
                press(screen, KEY_ESCAPE);
                check(screen.getXSize()==originalWidth,"Reset dimensions");
                click(screen,screen.nav("create"));
                for(char c : "庭院建材".toCharArray()) screen.charTyped(new CharacterEvent(c));
                press(screen, KEY_RETURN);
                uid=new Library().categories().getLast().id();
                click(screen,screen.nav("minecraft:building_blocks"));
                click(screen,screen.cell(0));
                click(screen,screen.cell(1));
                click(screen,screen.cell(2));
                screen.queryBox().setValue("钻石gao");
                openSlider(screen,18,23);
                press(screen, KEY_ESCAPE);
                check("钻石gao".equals(screen.queryBox().getValue()) && screen.gridColumns()==expandedGridWidth/23,
                        "Zoom preserves a mixed Chinese search while editing");
                screen.queryBox().setValue("");
                openSlider(screen,23,18);
                press(screen, KEY_ESCAPE);
                action(screen,1);
                check(category().itemId(0).equals("minecraft:oak_log") && category().items().size()==3,
                    "Manually added three items to a shared category");
                click(screen,screen.cell(2));
                action(screen,3);
                action(screen,0);
                click(screen,screen.nav("minecraft:building_blocks"));
                drag(screen,screen.cell(3),screen.nav(uid));
                check(category().items().size()==4 && screen.getMenu().getCarried().isEmpty(), "Drag to category leaves cursor empty");
                click(screen,screen.nav(uid));
            }
            case 18 -> {
                var group=category();
                Catalog catalog=new Catalog();
                catalog.refresh();
                var test=new Library();
                test.refresh(List.of(first));
                var restricted=test.categories().getLast();
                check(!restricted.items().getFirst().isEmpty() && restricted.items().get(1).isEmpty() &&
                        restricted.items().size()==4, "Unavailable items remain in place");
                test.refresh(catalog.available());
                check(restricted.items().stream().noneMatch(ItemStack::isEmpty) && !restricted.icon().isEmpty(),
                        "Items and custom icon restored from disk");
                capture(mc,"12-custom");
                int[] custom=screen.nav(uid);
                screen.mouseClicked(mouse(custom, MOUSE_BUTTON_RIGHT), false);
                screen.mouseReleased(mouse(custom, MOUSE_BUTTON_RIGHT));
                drag(screen,screen.cell(0),screen.cell(2));
                check(category().itemId(2).equals(group.itemId(0)),"Drag reordered custom grid");
                click(screen,screen.cell(3));
                action(screen,2);
                check(category().items().size()==3,"Removed selection");
                action(screen,4);
                for(char c : "新分类".toCharArray()) screen.charTyped(new CharacterEvent(c));
                press(screen, KEY_RETURN);
                check(category().name().equals("新分类"),"Renamed category");
                action(screen,5);
                press(screen, KEY_ESCAPE);
                check(category().id().equals(uid),"Cancelled category deletion");
                action(screen,5);
                press(screen, KEY_RETURN);
                check(new Library().categories().stream().noneMatch(c -> c.id().equals(uid)),"Confirmed category deletion");
                var byTexture = catalog.ordered(List.of(Items.DIAMOND.getDefaultInstance(),
                        Items.APPLE.getDefaultInstance()), Sort.COLOR);
                check(byTexture.getFirst().is(Items.APPLE), "Texture sorting places red apple before cyan diamond");
                var potions=catalog.available().stream().filter(s->s.is(Items.POTION)).limit(2).toList();
                var variants=new Library();
                int temp=variants.create("QuickPick test",ItemStack.EMPTY);
                check(variants.add(temp,potions)==2 && variants.add(temp,potions)==0,"Distinct potion components, duplicates rejected");
                var restored=new Library();
                restored.refresh(catalog.available());
                check(ItemStack.isSameItemSameComponents(restored.categories().get(temp).items().get(1),potions.get(1)),
                        "Exact potion components after reload");
                restored.delete(temp);
                click(screen,screen.nav("sources"));
                check(screen.nav("source/minecraft")!=null,"Mod namespace list");
                click(screen,screen.nav("groups"));
                click(screen,screen.nav("minecraft:building_blocks"));
                screen.queryBox().setValue("zsg");
                int[] scope={screen.getGuiLeft()+screen.getXSize()-20,screen.getGuiTop()+10};
                click(screen,scope);
                int[] p=screen.cell(0);
                screen.mouseMoved(p[0],p[1]);
                check(screen.getSlotUnderMouse()==null,"Scoped search excludes the diamond pickaxe");
                click(screen,scope);
                screen.queryBox().setValue("");
                screen.resize(320,240);
                drag(screen,screen.cell(0),screen.hotbar(8));
                check(ItemStack.matches(first,slot(mc,8)), "320x240 compact layout slot 9");
                scale(mc,screen,2);
            }
            case 19 -> {
                click(screen,screen.nav("minecraft:building_blocks"));
                screen.mouseScrolled(screen.cell(0)[0],screen.cell(0)[1],0,-800);
                int[] p=screen.cell(0);
                screen.mouseMoved(p[0],p[1]);
                scrolled=screen.getSlotUnderMouse().getItem().copy();
                screen.queryBox().setValue("zsgao");
                press(screen, KEY_RETURN);
            }
            case 20 -> {
                int[] p=screen.cell(0);
                screen.mouseMoved(p[0],p[1]);
                check(screen.getSlotUnderMouse().getItem().is(Items.DIAMOND_PICKAXE),"Mixed pinyin query");
                screen.queryBox().setValue("");
                screen.mouseMoved(p[0],p[1]);
                check(ItemStack.matches(scrolled,screen.getSlotUnderMouse().getItem()),"Restored scroll after search");
                for (int i=0;i<6;i++) {
                    click(screen,screen.nav(i%2==0?"minecraft:natural_blocks":"minecraft:building_blocks"));
                    int[] point=screen.cell(0);
                    screen.mouseMoved(point[0],point[1]);
                    check(i%2==0?screen.getSlotUnderMouse().getItem().is(Items.GRASS_BLOCK)
                                  :ItemStack.matches(scrolled,screen.getSlotUnderMouse().getItem()),"Immediate tab switch "+i);
                }
            }
            case 21 -> {
                capture(mc,"13-end");
                var catalog=new Catalog();
                catalog.refresh();
                var blocks=catalog.groups().stream().filter(e->e.id().equals("minecraft:building_blocks")).findFirst().orElseThrow();
                int cols=screen.gridColumns();
                int rows=screen.gridRows();
                int finalIndex=blocks.items().size()-1;
                int last=Math.min(rows-1,finalIndex/cols)*cols+finalIndex%cols;
                drag(screen,screen.cell(last),screen.hotbar(6));
                check(ItemStack.matches(blocks.items().getLast(),slot(mc,6)),"Last scrolled item dragged to hotbar");
                screen.queryBox().setValue("zsg");
            }
            case 22 -> screen.onClose();
            case 24 -> {
                int[] p=screen.cell(0);
                screen.mouseMoved(p[0],p[1]);
                check(screen.queryBox().getValue().isEmpty() && ItemStack.matches(scrolled,screen.getSlotUnderMouse().getItem()),
                    "Reopen keeps scroll and clears search");
                var player=mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                check(ItemStack.matches(first,player.getInventory().getItem(8)) && player.getInventory().getItem(5).is(Items.DIAMOND_PICKAXE),
                        "Integrated server received exact hotbar positions");
            }
            case 25 -> {
                // The 640x480 sidebar fits all vanilla tabs. Use a smaller real scaled GUI
                // so both regions have enough hidden rows to exercise repeated scrolling.
                scale(mc, screen, 0);
                wheel(screen, screen.cell(0), 10000);
                wheel(screen, screen.nav("minecraft:building_blocks"), 10000);
                int[] sidebar = screen.nav("minecraft:building_blocks");
                int trackX = screen.hotbar(0)[0]-9-8; // Inside the track for both grid insets.
                int trackY = screen.getGuiTop()+46;
                int[] start = {trackX,trackY+2};
                drag(screen,start,new int[]{trackX+50,screen.height});
                int bottom = screen.sidebarOffset();
                check(bottom>0 && screen.firstVisibleIndex()==0,"Drag sidebar to end without moving grid");
                int lastY = trackY + (screen.getYSize()-74)/20*20-2;
                drag(screen,new int[]{trackX,lastY},new int[]{trackX,0});
                check(screen.sidebarOffset()==0,"Drag sidebar to top");
                click(screen,new int[]{trackX,lastY});
                check(screen.sidebarOffset()==bottom,"Sidebar track jumps to end");
                click(screen,start);
                check(screen.sidebarOffset()==0,"Sidebar track jumps to start");
                move(screen, sidebar);
                press(screen, KEY_S);
                check(screen.sidebarOffset() == 1 && screen.firstVisibleIndex() == 0, "S moves only the sidebar");
                move(screen, sidebar);
                press(screen, KEY_W);
                check(screen.sidebarOffset() == 0 && screen.firstVisibleIndex() == 0, "W restores the sidebar");
                int[] grid = screen.cell(0);
                move(screen, grid);
                press(screen, KEY_S);
                check(screen.firstVisibleIndex() == screen.gridColumns() && screen.sidebarOffset() == 0,
                        "S moves exactly one grid row");
                move(screen, grid);
                press(screen, KEY_W);
                check(screen.firstVisibleIndex() == 0 && screen.sidebarOffset() == 0, "W restores the grid");
                move(screen, grid);
                screen.keyPressed(new KeyEvent(KEY_S, 0, 0));
            }
            case 26 -> {
                screen.keyReleased(new KeyEvent(KEY_S, 0, 0));
                heldOffset = screen.firstVisibleIndex();
                check(heldOffset > screen.gridColumns() && screen.sidebarOffset() == 0,
                        "Held S auto-repeated without OS repeat events");
            }
            case 27 -> {
                check(screen.firstVisibleIndex() == heldOffset, "Releasing S stopped scrolling");
                wheel(screen, screen.cell(0), -10000);
                heldOffset = screen.firstVisibleIndex();
                move(screen, screen.cell(0));
                screen.keyPressed(new KeyEvent(KEY_W, 0, 0));
            }
            case 28 -> {
                screen.keyReleased(new KeyEvent(KEY_W, 0, 0));
                check(screen.firstVisibleIndex() < heldOffset - screen.gridColumns(), "Held W auto-repeated upwards");
                heldOffset = screen.firstVisibleIndex();
            }
            case 29 -> {
                check(screen.firstVisibleIndex() == heldOffset, "Releasing W stopped scrolling");
                scale(mc, screen, 2);
                wheel(screen, screen.cell(0), 10000);
                checkTextFocus(screen);
                var catalog = new Catalog();
                catalog.refresh();
                int[] all = screen.nav("all_items");
                check(all[1]==screen.nav("sources")[1]+20 && all[1]+20==screen.nav("minecraft")[1],
                        "All items between mod filter and Minecraft");
                click(screen,all);
                check(ItemStack.matches(hover(screen,0),catalog.available().getFirst()),"All items starts with first available stack");
                wheel(screen,screen.cell(0),-10000);
                int endIndex=catalog.available().size()-1;
                check(ItemStack.matches(hover(screen,endIndex-screen.firstVisibleIndex()),catalog.available().getLast()),
                        "All items includes last available stack");
                wheel(screen,screen.cell(0),10000);
                // Source view includes enough items to scroll even with 12px cells at 640x480.
                sourceItems = catalog.sources().stream().filter(group -> group.id().equals("minecraft"))
                        .findFirst().orElseThrow().items();
                click(screen, screen.nav("sources"));
                click(screen, screen.nav("source/minecraft"));
            }
            case 30 -> {
                screen.queryBox().setValue("@minecraft");
                wheel(screen,screen.cell(0),-7);
                int queryAnchor=screen.firstVisibleIndex();
                ItemStack top=hover(screen,0);
                click(screen,screen.nav("settings"));
                move(screen,screen.cell(0));
                press(screen,KEY_S);
                check(screen.firstVisibleIndex()==queryAnchor,"Settings block S scrolling");
                int sliderX=(screen.width-292)/2+131;
                int sliderY=(screen.height-224)/2+53;
                click(screen,new int[]{sliderX+9*(15-12),sliderY});
                check(screen.gridColumns()==expandedGridWidth/15 && screen.gridRows()==(screen.getYSize()-68)/15,
                        "Slider click updates capacity while the dialog is open");
                press(screen, KEY_ESCAPE);
                int delta=queryAnchor-screen.firstVisibleIndex();
                check(delta>=0 && delta<screen.gridColumns() && ItemStack.matches(top,hover(screen,delta)),
                        "Zoom retains top search item");
                openSlider(screen,15,18);
                press(screen, KEY_ESCAPE);
                check(screen.firstVisibleIndex()==queryAnchor && screen.queryBox().getValue().equals("@minecraft"),
                        "Restoring zoom keeps the original search anchor");
                screen.queryBox().setValue("");
                wheel(screen, screen.cell(0), -4);
                anchor = screen.firstVisibleIndex();
                check(anchor > 0 && screen.gridColumns() == expandedGridWidth / 18, "Expanded grid has a scroll anchor");
                click(screen, screen.foldButton());
            }
            case 31 -> {
                // Tick driver waits for the 175ms animation and two fresh frames between steps.
                capture(mc, "14-folded");
                check(screen.getXSize() == originalWidth && screen.gridColumns() == foldedGridWidth / 18
                        && new Library().settings.sidebarCollapsed, "Folding adds columns without moving the panel");
                int relative = anchor - screen.firstVisibleIndex();
                check(relative >= 0 && relative < screen.gridColumns()
                                && ItemStack.matches(hover(screen, relative), sourceItems.get(anchor)),
                        "Folding preserves the previous first item in the top row");
                screen.onClose();
            }
            case 33 -> {
                check(screen.gridColumns() == foldedGridWidth / 18 && screen.foldButton() != null,
                        "Manual collapse survives closing and reopening the screen");
                click(screen, screen.nav("groups"));
                click(screen, screen.nav("create"));
                for (char c : "折叠拖放".toCharArray()) screen.charTyped(new CharacterEvent(c));
                press(screen, KEY_RETURN);
                uid = new Library().categories().getLast().id();
                action(screen, 0);
                click(screen, screen.nav("minecraft:building_blocks"));
                wheel(screen, screen.cell(0), 10000);
            }
            case 34 -> {
                drag(screen, screen.cell(0), screen.nav(uid));
                check(category().items().size() == 1 && category().itemId(0).equals("minecraft:oak_log")
                                && screen.getMenu().getCarried().isEmpty(),
                        "Dropped a grid item on a collapsed category icon");
                int[] target = screen.nav(uid);
                screen.mouseClicked(mouse(target, MOUSE_BUTTON_RIGHT), false);
                screen.mouseReleased(mouse(target, MOUSE_BUTTON_RIGHT));
                action(screen, 5);
                press(screen, KEY_RETURN);
                click(screen, screen.nav("sources"));
                click(screen, screen.nav("source/minecraft"));
                click(screen, screen.foldButton());
            }
            case 35 -> {
                check(!new Library().settings.sidebarCollapsed && screen.gridColumns() == expandedGridWidth / 18,
                        "Expanded sidebar preference persisted");
                exerciseGrid(mc, screen, 18);
                openSlider(screen, 18, 12);
            }
            case 36 -> {
                capture(mc, "15-slider-min");
                press(screen, KEY_ESCAPE);
            }
            case 37 -> {
                capture(mc, "16-grid-12");
                exerciseGrid(mc, screen, 12);
                openSlider(screen, 12, 28);
            }
            case 38 -> {
                capture(mc, "17-slider-max");
                press(screen, KEY_ESCAPE);
            }
            case 39 -> {
                capture(mc, "18-grid-28");
                exerciseGrid(mc, screen, 28);
                click(screen,screen.nav("saved"));
                check(screen.gridColumns()==9 && screen.cell(1)[0]-screen.cell(0)[0]==18 &&
                        screen.cell(9)[1]-screen.cell(0)[1]==18,"Presets keep nine columns at 28px zoom");
                click(screen,screen.nav("source/minecraft"));
                screen.resize(320, 240);
                check(screen.foldButton() == null && !new Library().settings.sidebarCollapsed
                                && screen.hotbar(8)[0] < 320 && screen.gridRows() > 0,
                        "Narrow screen forces icons without overwriting the preference");
                scale(mc, screen, 2);
                check(screen.foldButton() != null && screen.gridColumns() == expandedGridWidth / 28,
                        "Widening restores the expanded sidebar");
                openSlider(screen, 28, 18);
            }
            case 40 -> {
                capture(mc, "19-slider-default");
                press(screen, KEY_ESCAPE);
            }
            case 41 -> {
                check(new Library().settings.slotSize == 18 && screen.gridColumns() == expandedGridWidth / 18,
                        "Slider drag restored default pitch");
                check("默认".equals(I18n.get("quickpick.sort.vanilla")) && new Library().settings.sort == Sort.VANILLA,
                        "Chinese default sort label and preference");
                click(screen, screen.sortButton());
                move(screen, screen.cell(0));
                press(screen, KEY_S);
                wheel(screen, screen.cell(0), -3);
                press(screen, mc.options.keyHotbarSlots[4].getDefaultKey().getValue());
                check(screen.firstVisibleIndex() == 0 && slot(mc, 4).isEmpty()
                        && screen.sortOption(Sort.NAME) != null, "Open sort menu blocks scrolling and shortcuts");
                press(screen, KEY_ESCAPE);
                check(mc.gui.screen() == screen && screen.sortOption(Sort.NAME) == null, "Esc closes only the sort menu");
                click(screen, screen.sortButton());
                click(screen, screen.cell(0));
                check(screen.sortOption(Sort.NAME) == null && screen.getMenu().getCarried().isEmpty(),
                        "Dismissing sort menu does not grab the underlying item");
                sort(screen, Sort.COLOR);
                check(!hover(screen, 0).isEmpty(), "Color sort handles a mixed mod-source catalog");
                wheel(screen,screen.cell(0),-3);
                int colorOffset = screen.firstVisibleIndex();
                click(screen, screen.sortButton());
                press(screen, KEY_UP);
                press(screen, KEY_RETURN);
                check(ItemStack.matches(hover(screen, 0), sourceItems.getFirst()), "Mod-source order restored");
                click(screen, screen.sortButton());
                press(screen, KEY_DOWN);
                press(screen, KEY_RETURN);
                check(colorOffset > 0 && screen.firstVisibleIndex() == colorOffset && new Library().settings.sort == Sort.COLOR,
                        "Keyboard sort selection restores per-order scrolling");
                sort(screen, Sort.VANILLA);
                click(screen, screen.nav("groups"));
                click(screen, screen.nav("minecraft:colored_blocks"));
                vanillaColors = allItems(screen);
                click(screen, screen.sortButton());
            }
            case 42 -> {
                capture(mc, "20-sort-menu");
                click(screen, screen.sortOption(Sort.COLOR));
                sortedColors = allItems(screen);
                check(sortedColors.size() == vanillaColors.size()
                                && new HashSet<>(sortedColors).equals(new HashSet<>(vanillaColors)),
                        "Color sorting preserves every colored block");
                check(separateColors(Items.WOOL.red(), Items.CONCRETE.red(), Items.WOOL.blue(), Items.CONCRETE.blue())
                                && separateColors(Items.WOOL.white(), Items.CONCRETE.white(), Items.WOOL.red(), Items.CONCRETE.red()),
                        "Color groups different materials of each dye together");
            }
            case 43 -> {
                capture(mc, "21-sort-color");
                drag(screen, screen.cell(sortedColors.indexOf(Items.CONCRETE.red())), screen.hotbar(4));
                check(slot(mc, 4).is(Items.CONCRETE.red()) && screen.getMenu().getCarried().isEmpty(),
                        "Dragged the exact sorted item into the hotbar");
                screen.onClose();
            }
            case 45 -> {
                check(new Library().settings.sort == Sort.COLOR && allItems(screen).equals(sortedColors),
                        "Reopening restores color preference and grid order");
                screen.queryBox().setValue("#minecraft:wool");
                sort(screen, Sort.NAME);
                // Tag search is a substring match. In 26.3 it also finds wool stairs, slabs and carpets.
                var matches = visibleItems(screen);
                check(matches.contains(Items.WOOL_STAIRS.red()) && matches.contains(Items.WOOL_SLAB.blue()),
                        "Tag search includes the new wool stairs and slabs");
                var wool = matches.stream().filter(item ->
                        BuiltInRegistries.ITEM.getKey(item).getPath().endsWith("_wool")).toList();
                check(screen.queryBox().getValue().equals("#minecraft:wool") && wool.size() == 16
                                && wool.get(0) == Items.WOOL.white() && wool.get(1) == Items.WOOL.orange()
                                && wool.indexOf(Items.WOOL.blue()) < wool.indexOf(Items.WOOL.green()),
                        "Name sort preserves the search and orders Chinese wool names by pinyin");
                screen.queryBox().setValue("");
                sort(screen, Sort.VANILLA);
                check(allItems(screen).equals(vanillaColors), "Vanilla restores the complete original item order");
                click(screen, screen.nav("minecraft:building_blocks"));
                sort(screen, Sort.TYPE);
                var building = visibleItems(screen);
                check(adjacent(building, Items.OAK_PLANKS, Items.SPRUCE_PLANKS)
                                && adjacent(building, Items.OAK_STAIRS, Items.SPRUCE_STAIRS)
                                && adjacent(building, Items.OAK_SLAB, Items.SPRUCE_SLAB),
                        "Type groups planks, stairs and slabs with stable material order");
            }
            case 46 -> {
                capture(mc, "22-sort-type");
                sort(screen, Sort.NAME);
            }
            case 47 -> {
                capture(mc, "23-sort-name");
                scale(mc, screen, 0);
                click(screen, screen.sortButton());
            }
            case 48 -> {
                capture(mc, "24-sort-compact");
                click(screen, screen.sortOption(Sort.VANILLA));
                check(hover(screen, 0).is(Items.OAK_LOG) && new Library().settings.sort == Sort.VANILLA,
                        "Compact sort menu restores the vanilla building grid");
                scale(mc, screen, 2);
                checkManualOrder(screen);
                click(screen, screen.nav("saved"));
                check(screen.sortButton() == null && screen.gridColumns() == 9, "Sorting excludes saved hotbars");
                click(screen, screen.nav("inventory"));
                check(screen.sortButton() == null && slot(mc, 4).is(Items.CONCRETE.red()), "Sorting excludes player inventory");
                click(screen, screen.nav("minecraft:building_blocks"));
                click(screen, screen.nav("settings"));
                click(screen, new int[]{screen.width / 2 - 90, screen.height / 2 + 94});
                press(screen, KEY_ESCAPE);
                check(new Library().settings.sort == Sort.VANILLA && hover(screen, 0).is(Items.OAK_LOG),
                        "Settings reset restores vanilla order immediately");
                var server=mc.getSingleplayerServer();
                var id=mc.player.getUUID();
                server.execute(()->server.getPlayerList().getPlayer(id).setGameMode(GameType.SURVIVAL));
            }
            default -> throw new IllegalStateException("Unexpected step " + step);
        }
    }

    private static void sort(QuickPickScreen screen, Sort mode) {
        click(screen, screen.sortButton());
        click(screen, screen.sortOption(mode));
    }

    private static void checkModColors(Minecraft mc, QuickPickScreen screen) throws IOException {
        if (step == 1) {
            capture(mc, "00-all-items-modded");
            int[] scope = {screen.getGuiLeft()+screen.getXSize()-20,screen.getGuiTop()+10};
            click(screen,scope);
            for (String id : COLOR_MODS) {
                screen.queryBox().setValue("@"+id);
                check(!hover(screen,0).isEmpty(),"Search by mod in all items: "+id);
            }
            screen.queryBox().setValue("");
            click(screen,scope);
            if (new Library().settings.sort != Sort.VANILLA) sort(screen,Sort.VANILLA);
            click(screen,screen.nav("sources"));
        }
        int index = (step-1)/3;
        String mod = COLOR_MODS[index];
        String group = "source/" + mod;
        switch ((step-1)%3) {
            case 0 -> click(screen,screen.nav(group));
            case 1 -> {
                capture(mc,mod+"-default");
                modOriginal = modPaths(screen,mod);
                Catalog catalog = new Catalog();
                catalog.refresh();
                var expected = catalog.sources().stream().filter(g -> g.id().equals(mod)).findFirst().orElseThrow();
                check(modOriginal.size() == expected.items().size(), mod+" all "+expected.items().size()+" source entries visible");
                sort(screen, Sort.COLOR);
                modSorted = modPaths(screen,mod);
                check(modOriginal.size() == modSorted.size() && modOriginal.stream().sorted().toList()
                        .equals(modSorted.stream().sorted().toList()) && !modOriginal.equals(modSorted), mod+" complete reordered catalog");
                List<String> rows = new ArrayList<>(List.of("slot,default,color"));
                for (int i=0;i<modOriginal.size();i++) rows.add((i+1)+","+modOriginal.get(i)+","+modSorted.get(i));
                Files.write(screenshots.resolve(mod+"-order.csv"),rows);
            }
            case 2 -> {
                capture(mc,mod+"-color");
                String target;
                if (index==0) {
                    var dyes = List.of("red","brown","orange","yellow","lime","green","cyan","light_blue",
                            "blue","purple","magenta","pink","white","light_gray","gray","black");
                    var series = List.of("sofa","lamp","curtain","stool","tall_stool");
                    int previous = -1;
                    for (String dye : dyes) {
                        var positions = series.stream().map(s -> modSorted.indexOf(dye+"_"+s)).sorted().toList();
                        check(positions.getFirst()>previous && positions.getLast()-positions.getFirst()==series.size()-1,
                                mod+" "+dye+" five adjacent pieces in hue order "+positions);
                        previous = positions.getLast();
                    }
                    target = "light_blue_sofa";
                } else if (index==1) {
                    var dyes = List.of("amber","aqua","beige","coral","forest","ginger","indigo","maroon","mint",
                            "navy","olive","rose","slate","tan","teal","verdant");
                    for (String dye : dyes) {
                        var positions = modSorted.stream().filter(s -> s.startsWith(dye+"_")).map(modSorted::indexOf).toList();
                        check(positions.size()==14 && positions.getLast()-positions.getFirst()==positions.size()-1,
                                mod+" "+dye+" continuous materials "+positions);
                    }
                    target = "rose_concrete";
                } else {
                    var cracks=modSorted.stream().filter(s -> s.startsWith("stained_cracks_")).toList();
                    check(cracks.size()>150 && cracks.indexOf("stained_cracks_150")>=0
                            && cracks.indexOf("stained_cracks_150")<cracks.indexOf("stained_cracks_01"),
                            mod+" light crack texture before dark ("+cracks.size()+" variants)");
                    check(modSorted.indexOf("red_cut_granite")>=0 && modSorted.indexOf("red_cut_granite")<modSorted.indexOf("clay_brick")
                                    && modSorted.indexOf("clay_brick")<modSorted.indexOf("grey_cut_granite")
                                    && modSorted.indexOf("grey_cut_granite")<modSorted.indexOf("cobble"),
                            mod+" red granite, brick, light gray granite, darker cobble ordered by texture");
                    target = "red_cut_granite";
                }
                int i = modSorted.indexOf(target);
                if (i<0) throw new IllegalStateException("Missing "+target);
                drag(screen,screen.cell(i),screen.hotbar(index));
                check(BuiltInRegistries.ITEM.getKey(slot(mc,index).getItem()).toString().equals(mod+":"+target)
                        && screen.getMenu().getCarried().isEmpty(), mod+" sorted drag "+target);
                screen.queryBox().setValue("@"+mod);
                check(modPaths(screen,mod).equals(modSorted),mod+" global source search matches sorted tab");
                screen.queryBox().setValue("");
                sort(screen, Sort.VANILLA);
                check(modPaths(screen,mod).equals(modOriginal),mod+" exact default order restored");
                if (index==COLOR_MODS.length-1) finish(mc);
            }
        }
    }

    private static List<String> modPaths(QuickPickScreen screen, String mod) {
        return visibleItems(screen).stream().map(item -> {
            var id = BuiltInRegistries.ITEM.getKey(item);
            if (!id.getNamespace().equals(mod)) throw new IllegalStateException("Wrong source "+id);
            return id.getPath();
        }).toList();
    }

    // The 26.3 color tab spans multiple pages when JEI is present. Skip overlapping rows at the end.
    private static List<Item> allItems(QuickPickScreen screen) {
        List<Item> items = new ArrayList<>();
        int[] start = screen.cell(0);
        wheel(screen, start, 10000);
        while (true) {
            int first = screen.firstVisibleIndex();
            var page = visibleItems(screen);
            items.addAll(page.subList(items.size() - first, page.size()));
            wheel(screen, start, -screen.gridRows());
            if (screen.firstVisibleIndex() == first) break;
        }
        wheel(screen, start, 10000);
        return items;
    }

    private static List<Item> visibleItems(QuickPickScreen screen) {
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < screen.gridColumns() * screen.gridRows(); i++) {
            ItemStack item = hover(screen, i);
            if (item.isEmpty()) break;
            items.add(item.getItem());
        }
        return items;
    }

    private static boolean adjacent(List<Item> items, Item a, Item b) {
        return items.contains(a) && items.indexOf(b) == items.indexOf(a) + 1;
    }

    private static boolean separateColors(Item a, Item b, Item c, Item d) {
        if (!sortedColors.containsAll(List.of(a, b, c, d))) return false;
        int x = sortedColors.indexOf(a), y = sortedColors.indexOf(b);
        int u = sortedColors.indexOf(c), v = sortedColors.indexOf(d);
        return Math.max(x, y) < Math.min(u, v) || Math.max(u, v) < Math.min(x, y);
    }

    private static void checkManualOrder(QuickPickScreen screen) {
        click(screen, screen.nav("create"));
        for (char c : "手动排列".toCharArray()) screen.charTyped(new CharacterEvent(c));
        press(screen, KEY_RETURN);
        uid = new Library().categories().getLast().id();
        action(screen, 0);
        click(screen, screen.nav("minecraft:colored_blocks"));
        for (Item item : List.of(Items.WOOL.red(), Items.WOOL.white()))
            drag(screen, screen.cell(vanillaColors.indexOf(item)), screen.nav(uid));
        click(screen, screen.nav(uid));
        sort(screen, Sort.NAME);
        check(hover(screen, 0).is(Items.WOOL.white()) && category().itemId(0).equals("minecraft:red_wool"),
                "Sorting a custom category leaves its stored order untouched");
        int[] target = screen.nav(uid);
        screen.mouseClicked(mouse(target, MOUSE_BUTTON_RIGHT), false);
        screen.mouseReleased(mouse(target, MOUSE_BUTTON_RIGHT));
        if (screen.sortButton() != null) click(screen, screen.sortButton());
        check(screen.sortOption(Sort.COLOR) == null, "Manual editing locks the sort menu");
        drag(screen, screen.cell(0), screen.cell(1));
        check(category().itemId(0).equals("minecraft:white_wool") && new Library().settings.sort == Sort.NAME,
                "Manual drag operates on the original order and retains sort preference");
        action(screen, 5);
        press(screen, KEY_RETURN);
    }

    private static void move(QuickPickScreen screen, int[] xy) {
        screen.mouseMoved(xy[0], xy[1]);
    }

    private static ItemStack hover(QuickPickScreen screen, int index) {
        move(screen, screen.cell(index));
        var hovered = screen.getSlotUnderMouse();
        return hovered == null ? ItemStack.EMPTY : hovered.getItem().copy();
    }

    private static void wheel(QuickPickScreen screen, int[] xy, int amount) {
        screen.mouseScrolled(xy[0], xy[1], 0, amount);
    }

    private static void checkTextFocus(QuickPickScreen screen) {
        var query = screen.queryBox();
        click(screen, new int[]{query.getX() + 2, query.getY() + 2});
        move(screen, screen.cell(0));
        screen.keyPressed(new KeyEvent(KEY_S, 0, 0));
        check(screen.firstVisibleIndex() == 0 && query.isFocused(), "Focused search ignores S scrolling");
        screen.charTyped(new CharacterEvent('s'));
        screen.keyReleased(new KeyEvent(KEY_S, 0, 0));
        move(screen, screen.cell(0));
        screen.keyPressed(new KeyEvent(KEY_W, 0, 0));
        screen.charTyped(new CharacterEvent('w'));
        screen.keyReleased(new KeyEvent(KEY_W, 0, 0));
        check(query.getValue().equals("sw"), "Search accepts S and W as text");
        query.setValue("");
        for (char c : "钻石镐".toCharArray()) screen.charTyped(new CharacterEvent(c));
        check(query.getValue().equals("钻石镐") && hover(screen,0).is(Items.DIAMOND_PICKAXE),
                "Chinese characters reach the focused search box");
        var rightClick = mouse(new int[]{query.getX() + 2, query.getY() + 2}, MOUSE_BUTTON_RIGHT);
        screen.mouseClicked(rightClick, false);
        screen.mouseReleased(rightClick);
        check(query.getValue().isEmpty(), "Right-click clears the active search");
        press(screen, KEY_RETURN);
        int[] xy = screen.cell(0);
        var shiftClick = new MouseButtonEvent(xy[0], xy[1], new MouseButtonInfo(MOUSE_BUTTON_LEFT, MOD_SHIFT));
        screen.mouseClicked(shiftClick, false);
        screen.mouseReleased(shiftClick);
        var carried = screen.getMenu().getCarried();
        check(!carried.isEmpty() && carried.getCount() == carried.getMaxStackSize(), "Shift-click takes a full stack");
        click(screen, screen.cell(1));
        check(screen.getMenu().getCarried().isEmpty(), "Clicking a different prototype clears the cursor");
        click(screen, screen.nav("create"));
        move(screen, screen.cell(0));
        press(screen, KEY_S);
        press(screen, KEY_ESCAPE);
        check(screen.firstVisibleIndex() == 0, "Name dialog blocks S scrolling");
    }

    private static void openSlider(QuickPickScreen screen, int from, int to) {
        click(screen, screen.nav("settings"));
        int x = (screen.width - 292) / 2 + 131, y = (screen.height - 224) / 2 + 53;
        drag(screen, new int[]{x + 9 * (from - 12), y}, new int[]{x + 9 * (to - 12), y});
    }

    private static void exerciseGrid(Minecraft mc, QuickPickScreen screen, int pitch) {
        String label = pitch + "px ";
        int cols = screen.gridColumns(), rows = screen.gridRows();
        int[] start = screen.cell(0);
        check(new Library().settings.slotSize == pitch && cols == expandedGridWidth / pitch
                        && rows == (screen.getYSize() - 68) / pitch
                        && screen.cell(1)[0] - start[0] == pitch && screen.cell(cols)[1] - start[1] == pitch,
                label + "slider persisted and reflowed rows/columns");
        check(screen.hotbar(8)[0] - screen.hotbar(0)[0] == 8 * 18, label + "hotbar retains 18px pitch");
        wheel(screen, start, 10000);
        check(screen.firstVisibleIndex() == 0 && ItemStack.matches(hover(screen, 0), sourceItems.getFirst()),
                label + "first cell");
        wheel(screen, start, -10000);
        int last = sourceItems.size() - 1 - screen.firstVisibleIndex();
        check(last >= 0 && last < rows * cols && ItemStack.matches(hover(screen, last), sourceItems.getLast()),
                label + "last cell");
        // Slot 5 was emptied by the trash test. Clear the carried test stack between trials.
        if (last >= 0 && last < rows * cols) {
            drag(screen, screen.cell(last), screen.hotbar(4));
            check(ItemStack.matches(slot(mc, 4), sourceItems.getLast()) && screen.getMenu().getCarried().isEmpty(),
                    label + "dragged last item to hotbar");
            click(screen, screen.hotbar(4));
            click(screen, screen.cell(0));
            check(slot(mc, 4).isEmpty() && screen.getMenu().getCarried().isEmpty(), label + "cleared test stack");
        }
        screen.queryBox().setValue("zuanshigao");
        check(hover(screen, 0).is(Items.DIAMOND_PICKAXE), label + "pinyin search after scrolling");
        // Replace the previous search result with a different item before every shortcut test.
        screen.queryBox().setValue("minecraft:oak_log");
        hover(screen, 0);
        int key = mc.options.keyHotbarSlots[7].getDefaultKey().getValue();
        press(screen, key);
        check(slot(mc, 7).is(Items.OAK_LOG), label + "hotbar shortcut for item ID");
        screen.queryBox().setValue("zuanshigao");
        move(screen, screen.cell(0));
        press(screen, key);
        check(slot(mc, 7).is(Items.DIAMOND_PICKAXE), label + "hotbar shortcut for search result");
        screen.queryBox().setValue("");
        wheel(screen, screen.cell(0), 10000);
    }

    private static Library.Category category() {
        return new Library().categories().stream().filter(c->c.id().equals(uid)).findFirst().orElseThrow();
    }

    private static void action(QuickPickScreen screen,int index) {
        int width = Math.min(49, (screen.getXSize() - 11 - (screen.hotbar(0)[0] - 9 - screen.getGuiLeft())) / 6);
        click(screen,new int[]{screen.getGuiLeft()+screen.getXSize()-11-(6-index)*width+width/2,screen.hotbar(0)[1]-18});
    }

    private static MouseButtonEvent mouse(int[] xy, int button) {
        return new MouseButtonEvent(xy[0], xy[1], new MouseButtonInfo(button, 0));
    }

    private static void press(QuickPickScreen screen,int key) {
        screen.keyPressed(new KeyEvent(key, 0, 0));
        screen.keyReleased(new KeyEvent(key, 0, 0));
    }

    private static void drag(QuickPickScreen screen,int[] from,int[] to) {
        screen.mouseClicked(mouse(from, MOUSE_BUTTON_LEFT), false);
        screen.mouseDragged(mouse(to, MOUSE_BUTTON_LEFT),to[0]-from[0],to[1]-from[1]);
        screen.mouseReleased(mouse(to, MOUSE_BUTTON_LEFT));
    }

    private static ItemStack slot(Minecraft mc, int index) {
        return mc.player.getInventory().getItem(index);
    }

    private static void click(QuickPickScreen screen, int[] xy) {
        if (xy == null || xy[0] < 0 || xy[1] < 0 || xy[0] >= screen.width || xy[1] >= screen.height)
            throw new IllegalStateException("Target not visible at step " + step);
        screen.mouseMoved(xy[0], xy[1]);
        screen.mouseClicked(mouse(xy, MOUSE_BUTTON_LEFT), false);
        screen.mouseReleased(mouse(xy, MOUSE_BUTTON_LEFT));
    }

    private static void scale(Minecraft mc, QuickPickScreen screen, int requested) {
        // Change only the rendered GUI, never the game options or OS window.
        var window = mc.getWindow();
        int scale = window.calculateScale(requested, mc.isEnforceUnicode());
        window.setGuiScale(scale);
        screen.resize(window.getGuiScaledWidth(), window.getGuiScaledHeight());
        LOG.info("[QP-SMOKE] GUI {}x{} at scale {}", screen.width, screen.height, scale);
    }

    private static void capture(Minecraft mc, String name) throws IOException {
        Path file = screenshots.resolve(storage.getBaseDir().getFileName() + "-" + name + ".png");
        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(file);
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        });
        LOG.info("[QP-SMOKE] Screenshot {}", file);
    }

    private static void check(boolean ok, String label) {
        if (ok) LOG.info("[QP-SMOKE] OK {}", label);
        else {
            failures++;
            LOG.error("[QP-SMOKE] FAIL {}", label);
        }
    }

    private static void finish(Minecraft mc) {
        done = true;
        if (mc.level != null && !ownWorld(mc)) return;
        try {
            if (mc.level != null) {
                mc.disconnectFromWorld(net.minecraft.network.chat.CommonComponents.GUI_DISCONNECT);
            }
            if (storage != null && mc.getSingleplayerServer() == null) {
                try (var access = storage.validateAndCreateAccess(LEVEL)) {
                    access.deleteLevel();
                }
                Files.delete(storage.getBaseDir());
            }
        } catch (Exception error) {
            failures++;
            LOG.error("[QP-SMOKE] Temporary world cleanup failed", error);
        } finally {
            LOG.info("[QP-SMOKE] Finished with {} failure(s)", failures);
            mc.stop();
        }
    }
}
