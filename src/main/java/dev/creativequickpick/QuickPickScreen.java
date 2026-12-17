package dev.creativequickpick;

import dev.creativequickpick.Layout.Rect;
import dev.creativequickpick.Navigation.Entry;
import dev.creativequickpick.data.Library;
import dev.creativequickpick.data.Settings.Sort;
import dev.creativequickpick.data.Settings;
import dev.creativequickpick.mixin.CreativeAccess;
import dev.creativequickpick.search.Catalog;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.PreeditEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.*;

import java.util.*;

import static com.mojang.blaze3d.platform.InputConstants.*;
import static dev.creativequickpick.Layout.*;

/** A view onto the vanilla picker. Extra cells never become network inventory slots. */
public final class QuickPickScreen extends CreativeModeInventoryScreen {
    private static final int WHITE = 0xfff4f6f6, MUTED = 0xffbac1c3, LINE = 0x53646a6c;
    private static final boolean JEI_LOADED = FabricLoader.getInstance().isModLoaded("jei");
    private final Library library;
    private final Settings settings;
    private final Catalog catalog;
    private final BrowseState state;
    private List<ItemStack> available;
    private Layout layout;
    private Navigation nav;
    private AbstractWidget pressedTool;
    private int toolHeight;
    private Entry active;
    private List<ItemStack> items = List.of();
    private EditBox query;
    private boolean global, suppressChar, delegated, scrolling;
    private boolean loadHeld, saveHeld;
    private int scroll, lastShift, hotSelected;
    private long transition, hotTransition;
    private float markerFrom, hotFrom;
    private int hoverIndex = -1;
    private ItemStack dragStack = ItemStack.EMPTY;
    private Entry dragCategory;
    private int dragIndex = -1, pressX, pressY;
    private String editId;
    private final Set<ItemStack> selected = ItemStackLinkedSet.createTypeAndComponentsSet();
    private final Set<Integer> missing = new HashSet<>();
    private final ScrollKeys scrollKeys = new ScrollKeys();
    private int cursorX, cursorY;
    private boolean wasActive;
    private int anchorIndex;
    private long foldStart;
    private int foldFrom;
    private Layout foldTarget;
    private boolean initialGlobal, initialPinyin;
    private Sort initialSort;
    private SortMenu sortMenu;
    private String message = "";
    private long messageUntil;
    private SettingsPanel options;
    private String dialog;
    private EditBox name;
    private Component tip;
    private ItemStack tipStack;

    QuickPickScreen(Minecraft mc, Library library, Catalog catalog, BrowseState state) {
        super(mc.player, mc.player.connection.enabledFeatures(), mc.options.operatorItemsTab().get());
        this.library = library;
        this.settings = library.settings;
        this.catalog = catalog;
        this.state = state;
        global = settings.globalSearch;
    }

    private static String tr(String key, Object... args) { return I18n.get("quickpick." + key, args); }
    private int accent() { return 0xff000000 | settings.accent; }
    private boolean inventory() { return active == nav.inventory; }
    private boolean saved() { return active == nav.saved; }
    private boolean searching() { return !query.getValue().isBlank(); }
    private boolean editing() { return editId != null; }
    private boolean ownList() { return editing() && editId.equals(active.id()) && !searching(); }
    private Sort currentSort() { return active.group() && !ownList() ? settings.sort : Sort.VANILLA; }
    private int columns() { return layout.columns(saved()); }
    private int visibleRows() { return layout.rows(saved()); }
    private int limit() { return layout.rowLimit(items.size(), saved()); }
    private int bottomY() { return layout.hotY() - 15; }
    private void info(String key, Object... args) { message = tr(key, args); messageUntil = Util.getMillis()+2000; }

    @Override protected void init() {
        super.init();
        if (!minecraft.player.hasInfiniteMaterials()) return;
        // Fabric adds vanilla tab paging buttons. Our sidebar already lists every page.
        pressedTool = null;
        toolHeight = 0;
        for (var child : List.copyOf(children())) {
            if (child instanceof Button b && b.getWidth()==10 && b.getHeight()==12 && b.getY()==topPos+4
                    && ((b.getX()==leftPos+171 && b.getMessage().getString().equals("<"))
                    || (b.getX()==leftPos+181 && b.getMessage().getString().equals(">"))))
                removeWidget(b);
        }
        catalog.refresh();
        available = catalog.available();
        library.refresh(available);
        relayout();
        arrangeTools();
    }

    @Override public void resize(int w, int h) { init(w,h); }

    private boolean tool(AbstractWidget widget) {
        return widget.visible && (widget instanceof AbstractButton
                || (!(widget instanceof EditBox) && widget.getWidth()<=40 && widget.getHeight()<=40));
    }

    // ScreenEvents.AFTER_INIT can add more widgets after init(). Re-evaluate visibility and positions
    // before both drawing and hit testing, including after changing GUI scale.
    private void arrangeTools() {
        int x = 0, y = 0, row = 0;
        for (AbstractWidget widget : Screens.getWidgets(this)) {
            if (!tool(widget)) continue;
            if (x>0 && x+widget.getWidth()>imageWidth) {
                x = 0;
                y += row+2;
                row = 0;
            }
            widget.setPosition(leftPos+x, y+2);
            x += widget.getWidth()+3;
            row = Math.max(row,widget.getHeight());
        }
        int next = row==0 ? 0 : y+row+4;
        if (next != toolHeight) {
            toolHeight = next;
            foldTarget = null;
            reflow(fitLayout());
        }
        if (next>0) {
            for (AbstractWidget widget : Screens.getWidgets(this))
                if (tool(widget))
                    widget.setY(widget.getY()+topPos-next);
        }
    }

    private Layout fitLayout() {
        return Layout.fit(width, height, settings, toolHeight, JEI_LOADED);
    }

    private void relayout() {
        String old = query == null ? "" : query.getValue();
        boolean focused = query != null && query.isFocused();
        int oldAnchor = anchorIndex;
        foldTarget = null;
        scrollKeys.reset();
        layout = fitLayout();
        leftPos = layout.left();
        topPos = layout.top();
        imageWidth = layout.panelWidth();
        imageHeight = layout.panelHeight();
        nav = new Navigation(layout, library, catalog, state);
        query = new EditBox(font, layout.queryX()+4, topPos+10, layout.queryWidth()-8, 11, Component.literal(tr("search")));
        query.setBordered(false);
        query.setMaxLength(128);
        query.setHint(Component.literal(tr("search")));
        query.setResponder(value -> refreshResults());
        Entry entry = nav.get(state.selected);
        choose(entry == null ? nav.defaultEntry() : entry, false);
        if (active.group()) {
            if (!old.isEmpty()) query.setValue(old);
            query.setFocused(focused);
            if (searching()) restoreAnchor(oldAnchor);
        }
        hotFrom = hotSelected = minecraft.player.getInventory().getSelectedSlot();
        transition = hotTransition = 0;
        if (options != null) options = new SettingsPanel(settings,width,height);
        if (dialog != null) {
            String value = name.getValue();
            showDialog(dialog);
            name.setValue(value);
        }
    }

    // All frames of a reflow use the same item index. Repeatedly rounding the old
    // row to the new column count would move the player farther up on each frame.
    private void restoreAnchor(int index) {
        anchorIndex = index;
        scroll = layout.scrollFor(index, items.size(), saved());
        hoverIndex = -1;
        hoveredSlot = null;
    }

    /** Resize only the view, without selecting a tab, losing input or rebuilding the menu. */
    private void reflow(Layout next) {
        if (next.equals(layout)) return;
        boolean changeNav = layout.compact()!=next.compact() || layout.navRows()!=next.navRows();
        layout = next;
        leftPos = layout.left();
        topPos = layout.top();
        imageWidth = layout.panelWidth();
        imageHeight = layout.panelHeight();
        nav.resize(next);
        if (changeNav) {
            active = nav.get(state.selected);
            nav.reveal(active);
            if (dragCategory != null) dragCategory = nav.get(dragCategory.id());
        }
        query.setX(layout.queryX()+4);
        query.setY(topPos+10);
        query.setWidth(layout.queryWidth()-8);
        restoreAnchor(anchorIndex);
    }

    private void toggleSidebar() {
        settings.sidebarCollapsed = !settings.sidebarCollapsed;
        foldFrom = layout.side();
        foldTarget = fitLayout();
        foldStart = Util.getMillis();
        library.saveSettings();
        animateSidebar();
    }

    private void animateSidebar() {
        if (foldTarget == null) return;
        int side = Math.round(foldFrom + (foldTarget.side()-foldFrom)*progress(foldStart));
        reflow(foldTarget.withSide(side));
        if (side==foldTarget.side()) foldTarget=null;
    }

    private void previewSettings() {
        foldTarget=null;
        reflow(fitLayout());
    }

    @Override public void containerTick() {
        super.containerTick();
        if (minecraft.gui.screen() != this || !minecraft.player.hasInfiniteMaterials()) return;
        repeatScroll();
        catalog.refresh();
        if (catalog.available() != available) {
            available = catalog.available();
            library.refresh(available);
            stopEditing();
            relayout();
        }
    }

    private void cancelDrag() {
        isQuickCrafting = false;
        quickCraftSlots.clear();
        setDragging(false);
        dragStack = ItemStack.EMPTY;
        dragCategory = null;
        dragIndex = hoverIndex = -1;
        delegated = scrolling = false;
        if (nav != null) nav.release();
        hoveredSlot = null;
    }

    private void choose(Entry next, boolean animate) {
        sortMenu = null;
        float oldY = animate ? markerY() : 0;
        cancelDrag();
        active = next;
        state.selected = active.id();
        nav.reveal(active);
        CreativeModeTab tab = inventory() ? BuiltInRegistries.CREATIVE_MODE_TAB.getValue(CreativeModeTabs.INVENTORY)
                : saved() ? BuiltInRegistries.CREATIVE_MODE_TAB.getValue(CreativeModeTabs.HOTBAR)
                : CreativeModeTabs.getDefaultTab();
        ((CreativeAccess)(Object)this).quickpick$selectTab(tab);
        query.setFocused(false);
        if (query.getValue().isEmpty()) refreshResults();
        else query.setValue(""); // The query responder refreshes the new tab.
        markerFrom = animate ? oldY : nav.y(active);
        transition = animate ? Util.getMillis() : 0;
        lastShift = offset();
    }

    private void refreshResults() {
        if (inventory()) items = List.of();
        else if (saved()) items = menu.items;
        else {
            List<ItemStack> source = searching()
                    ? catalog.search(query.getValue(), global ? null : active.items(), settings.pinyin)
                    : active.items();
            items = catalog.ordered(source, currentSort());
        }
        restoreAnchor(searching() ? 0 : state.offset(active.id(),currentSort()));
    }

    private void closeSortMenu(Sort choice) {
        sortMenu = null;
        if (choice != null && choice != settings.sort) {
            settings.sort = choice;
            library.saveSettings();
            refreshResults();
        }
    }

    private void setScroll(int row) {
        scroll = Math.clamp(row,0,limit());
        anchorIndex = scroll * columns();
        if (!searching()) state.remember(active.id(),currentSort(),anchorIndex);
        hoverIndex = -1;
        hoveredSlot = null;
    }

    private void refreshLibrary() {
        nav.rebuild();
        Entry current = nav.get(state.selected);
        if (current == null) choose(nav.defaultEntry(),false);
        else {
            active = current;
            refreshResults();
        }
    }

    // Preserve the native 45 + 9 picker slots. findSlot() and keyboard shortcuts both
    // see the exact same hovered slot. A prototype copy only enters the display container.
    private void point(int x, int y) {
        cursorX = x;
        cursorY = y;
        hoveredSlot = null;
        hoverIndex = -1;
        if (dialog != null || options != null || sortMenu != null) return;
        if (inventory()) {
            for (int i=5; i<=46; i++) {
                if (layout.inventory(i,lastShift).hit(x,y)) {
                    hoveredSlot = menu.getSlot(i);
                    break;
                }
            }
        } else {
            int i = layout.gridIndex(x,y,scroll,saved(),lastShift);
            if (i >= 0 && i < items.size()) {
                hoverIndex = i;
                ItemStack stack = items.get(i);
                if (!stack.isEmpty() && !editing()) {
                    Slot proxy = menu.getSlot(0);
                    if (!ItemStack.matches(proxy.getItem(),stack)) proxy.set(stack.copy());
                    hoveredSlot = proxy;
                }
            } else if (!editing()) {
                for (int k=0; k<9; k++) if (layout.hotbar(k).hit(x,y)) hoveredSlot = menu.getSlot(45+k);
            }
        }
    }

    @Override protected boolean isHovering(int x,int y,int w,int h,double mx,double my) {
        return hoveredSlot != null && hoveredSlot.x == x && hoveredSlot.y == y;
    }

    @Override protected boolean insideScrollbar(double x,double y) { return false; }
    @Override protected boolean checkTabClicked(CreativeModeTab tab,double x,double y) { return false; }
    @Override public void mouseMoved(double x,double y) {
        if (sortMenu != null) sortMenu.move(layout,x,y);
        point((int)x,(int)y);
    }

    public int[] cell(int i) {
        return layout.cell(i,saved(),lastShift).center();
    }
    public int[] foldButton() { return layout.canFold() ? layout.foldButton().center() : null; }
    public int[] sortButton() { return active.group() ? layout.sortButton().center() : null; }
    public int[] sortOption(Sort mode) { return sortMenu != null ? layout.sortOption(mode).center() : null; }
    public Slot getSlotUnderMouse() { return hoveredSlot; }
    public int getGuiLeft() { return leftPos; }
    public int getGuiTop() { return topPos; }
    public int getXSize() { return imageWidth; }
    public int getYSize() { return imageHeight; }
    public int gridColumns() { return columns(); }
    public int gridRows() { return visibleRows(); }
    public int firstVisibleIndex() { return scroll * columns(); }
    public int sidebarOffset() { return state.sidebar; }
    public int[] hotbar(int i) { return layout.hotbar(i).center(); }
    public int[] nav(String id) {
        Entry entry=nav.get(id);
        if (entry==null) return null;
        return new int[]{leftPos+13,nav.y(entry)+10};
    }
    public EditBox queryBox() { return query; }

    private float progress(long start) {
        if (settings.duration == 0 || start == 0) return 1;
        float t = Math.clamp((float)(Util.getMillis()-start)/settings.duration,0f,1f);
        return 1 - (1-t)*(1-t)*(1-t);
    }

    private float markerY() {
        int y = nav.y(active);
        return markerFrom + (y-markerFrom) * progress(transition);
    }

    private int offset() { return Math.round(3*(1-progress(transition))); }
    private float hotPosition() { return hotFrom + (hotSelected-hotFrom)*progress(hotTransition); }


    private void startEditing(Entry e) {
        stopEditing();
        editId = e.id();
        choose(e, false);
    }

    private void stopEditing() {
        editId = null;
        selected.clear();
        missing.clear();
        dragIndex = -1;
    }

    private void action(String key) {
        if (key.equals("edit")) {
            startEditing(active);
            return;
        }
        Entry target = nav.get(editId);
        int dest = target.custom();
        switch (key) {
            case "done" -> {
                stopEditing();
                choose(target,true);
            }
            case "remove" -> {
                Set<Integer> remove = new HashSet<>(missing);
                for (int i=0;i<target.items().size();i++) {
                    if (selected.contains(target.items().get(i))) remove.add(i);
                }
                if (remove.isEmpty()) { info("selectFirst"); return; }
                library.removeAll(dest,remove);
                selected.clear();
                missing.clear();
                refreshLibrary();
                info("removed",remove.size());
            }
            case "add" -> {
                if (selected.isEmpty()) { info("selectFirst"); return; }
                int count = library.add(dest,selected);
                selected.clear();
                missing.clear();
                refreshLibrary();
                info("added",count,target.name());
            }
            case "icon" -> {
                if (selected.size()!=1) { info("oneIcon"); return; }
                library.setIcon(dest,selected.iterator().next());
                selected.clear();
                refreshLibrary();
                info("iconSet");
            }
            case "resetIcon" -> {
                library.setIcon(dest,ItemStack.EMPTY);
                refreshLibrary();
            }
            case "delete", "rename" -> showDialog(key);
        }
    }

    private void showDialog(String kind) {
        dialog = kind;
        scrollKeys.reset();
        query.setFocused(false);
        cancelDrag();
        name = new EditBox(font,width/2-100,height/2-10,200,18,Component.literal(tr(kind)));
        name.setMaxLength(48);
        if (kind.equals("rename")) {
            name.setValue(nav.get(editId).name());
            name.setHighlightPos(0);
        }
        name.setFocused(!kind.equals("delete"));
    }

    private void confirmDialog() {
        String value = name.getValue().strip();
        if (!dialog.equals("delete") && value.isBlank()) return;
        switch (dialog) {
            case "create" -> {
                int index = library.create(value,ItemStack.EMPTY);
                if (index < 0) return;
                nav.rebuild();
                startEditing(nav.get(library.categories().get(index).id()));
            }
            case "rename" -> {
                library.rename(nav.get(editId).custom(),value);
                refreshLibrary();
            }
            case "delete" -> {
                library.delete(nav.get(editId).custom());
                state.offsets.remove(editId);
                stopEditing();
                refreshLibrary();
            }
        }
        dialog = null;
    }

    private void applySettings() {
        options = null;
        library.saveSettings();
        previewSettings();
        if (initialGlobal!=settings.globalSearch) global = settings.globalSearch;
        if (initialSort!=settings.sort || (searching() && (initialGlobal!=settings.globalSearch || initialPinyin!=settings.pinyin))) {
            refreshResults();
        }
    }

    private List<String> actions() {
        if (!editing()) return active.custom() >= 0 ? List.of("edit") : List.of();
        return List.of("done","add","remove","icon","rename","delete");
    }

    private Rect actionRect(int index) {
        int w = Math.min(49,columnsForActions()/Math.max(1,actions().size()));
        return new Rect(layout.end()-(actions().size()-index)*w,bottomY(),w-1,13);
    }
    private int columnsForActions() { return layout.bodyWidth(); }
    private Rect queryRect() { return new Rect(layout.queryX(),topPos+5,layout.queryWidth(),17); }
    private Rect scopeRect() { return new Rect(layout.end()-layout.scopeWidth(),topPos+5,layout.scopeWidth(),17); }
    private Rect confirmRect() { return new Rect(width/2+2,height/2+17,98,17); }
    private Rect cancelRect() { return new Rect(width/2-100,height/2+17,98,17); }
    private Rect track() { return layout.gridTrack(saved()); }

    private void navClick(Entry entry, int button) {
        if (entry == null || entry.heading()) return;
        switch (entry.id()) {
            case "settings" -> {
                scrollKeys.reset();
                initialGlobal=settings.globalSearch;
                initialPinyin=settings.pinyin;
                initialSort=settings.sort;
                options = new SettingsPanel(settings,width,height);
            }
            case "create" -> showDialog("create");
            case "sources", "groups" -> {
                state.showSources = !state.showSources;
                nav.rebuild();
                choose(nav.defaultEntry(),true);
            }
            case "inventory", "saved" -> {
                stopEditing();
                choose(entry,true);
            }
            default -> {
                if (entry.custom() >= 0 && button == MOUSE_BUTTON_RIGHT) startEditing(entry);
                else if (entry.custom() >= 0 && button == MOUSE_BUTTON_LEFT) dragCategory = entry;
                else choose(entry,true);
            }
        }
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double x = event.x(), y = event.y();
        int button = event.button();
        if (sortMenu != null) {
            closeSortMenu(button == MOUSE_BUTTON_LEFT ? sortMenu.at(layout,x,y) : null);
            return true;
        }
        if (options != null) {
            if (options.click(event,doubleClick)) applySettings();
            else previewSettings();
            return true;
        }
        if (dialog != null) {
            if (cancelRect().hit(x,y)) dialog = null;
            else if (confirmRect().hit(x,y)) confirmDialog();
            else if (!dialog.equals("delete")) name.mouseClicked(event,doubleClick);
            return true;
        }
        if (nav.dragging()) return true;
        arrangeTools();
        for (AbstractWidget widget : Screens.getWidgets(this)) {
            if (tool(widget) && widget.isMouseOver(x,y)) {
                if (menu.getCarried().isEmpty() && !isQuickCrafting && dragStack.isEmpty()) {
                    query.setFocused(false);
                    scrollKeys.reset();
                    pressedTool = widget;
                    if (!widget.mouseClicked(event,doubleClick)) pressedTool = null;
                }
                return true;
            }
        }
        delegated = false;
        pressX = (int)x;
        pressY = (int)y;
        point(pressX,pressY);
        if (layout.canFold() && layout.foldButton().hit(x,y)) {
            if (button == MOUSE_BUTTON_LEFT && dragStack.isEmpty() && dragIndex<0 && !isQuickCrafting) toggleSidebar();
            return true;
        }
        if (active.group() && queryRect().hit(x,y)) {
            scrollKeys.reset();
            if (button == MOUSE_BUTTON_RIGHT) query.setValue("");
            query.setFocused(true);
            query.mouseClicked(event,doubleClick);
            return true;
        }
        query.setFocused(false);
        if (active.group() && layout.sortButton().hit(x,y)) {
            if (button == MOUSE_BUTTON_LEFT && !ownList() && dragStack.isEmpty() && dragIndex < 0 && !isQuickCrafting) {
                scrollKeys.reset();
                cancelDrag();
                sortMenu = new SortMenu(settings.sort);
            }
            return true;
        }
        if (active.group() && scopeRect().hit(x,y)) {
            global = !global;
            refreshResults();
            return true;
        }
        if (x >= leftPos && x < leftPos+layout.side() && y>=topPos && y<layout.bottom()) {
            if (button == MOUSE_BUTTON_LEFT && nav.overTrack(x,y)) {
                scrollKeys.reset();
                nav.press(y);
            } else navClick(nav.at(x,y),button);
            return true;
        }
        List<String> controls = actions();
        for (int i=0; i<controls.size(); i++) {
            if (actionRect(i).hit(x,y)) {
                String id = controls.get(i);
                action(id.equals("icon") && button == MOUSE_BUTTON_RIGHT ? "resetIcon" : id);
                return true;
            }
        }
        if (!inventory() && limit()>0 && track().hit(x,y)) {
            scrolling = true;
            dragScroll(y);
            return true;
        }
        if (editing()) {
            if (hoverIndex >= 0) dragIndex = hoverIndex;
            return true;
        }
        if (hoverIndex >= 0 && items.get(hoverIndex).isEmpty()) return true;
        // A left-drag from the catalogue is a preview until release, so adding to a
        // category never changes the cursor stack or sends an inventory click.
        if (active.group() && hoverIndex >= 0 && button == MOUSE_BUTTON_LEFT && menu.getCarried().isEmpty()
                && hoveredSlot != null && hoveredSlot.mayPickup(minecraft.player)) {
            dragStack = items.get(hoverIndex);
            return true;
        }
        delegated = true;
        return super.mouseClicked(event,doubleClick);
    }

    private void dragScroll(double y) {
        Rect track = track();
        int thumb = thumbHeight();
        setScroll((int)Math.round((y-track.y()-thumb/2.0)*limit()/Math.max(1,track.h()-thumb)));
    }
    private int thumbHeight() { return Math.max(12,track().h()*visibleRows()/(limit()+visibleRows())); }

    @Override public boolean mouseDragged(MouseButtonEvent event,double dx,double dy) {
        double x = event.x(), y = event.y();
        int button = event.button();
        if (options!=null) {
            options.drag(x,y,button);
            previewSettings();
            return true;
        }
        if (dialog!=null || sortMenu!=null) return true;
        point((int)x,(int)y);
        if (pressedTool != null) {
            pressedTool.mouseDragged(event,dx,dy);
            return true;
        }
        if (nav.dragging()) {
            if (button == MOUSE_BUTTON_LEFT) nav.drag(y);
            return true;
        }
        if (scrolling) dragScroll(y);
        if (delegated) return super.mouseDragged(event,dx,dy);
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        double x = event.x(), y = event.y();
        int button = event.button();
        if (options!=null) {
            options.release(x,y,button);
            previewSettings();
            return true;
        }
        if (dialog!=null || sortMenu!=null) return true;
        point((int)x,(int)y);
        if (pressedTool != null) {
            AbstractWidget tool = pressedTool;
            pressedTool = null;
            tool.mouseReleased(event);
            return true;
        }
        if (nav.dragging()) {
            if (button == MOUSE_BUTTON_LEFT) nav.release();
            return true;
        }
        scrolling = false;
        if (delegated) {
            delegated = false;
            return super.mouseReleased(event);
        }
        Entry destination = nav.at(x,y);
        if (dragCategory != null) {
            Entry source = dragCategory;
            dragCategory = null;
            if (destination != null && destination.custom() >= 0 && destination != source) {
                library.moveCategory(source.custom(),destination.custom());
                refreshLibrary();
            } else if (destination == source) choose(source,true);
            return true;
        }
        if (dragIndex >= 0) {
            int from = dragIndex;
            dragIndex = -1;
            if (from>=items.size()) return true;
            ItemStack stack = items.get(from);
            if (destination != null && destination.custom() >= 0 && !stack.isEmpty()) {
                int n = library.add(destination.custom(),List.of(stack));
                refreshLibrary();
                info("added",n,destination.name());
            } else if (ownList() && hoverIndex>=0 && hoverIndex!=from) {
                library.moveItem(active.custom(),from,hoverIndex);
                missing.clear();
                refreshLibrary();
            } else if (hoverIndex==from) {
                if (stack.isEmpty() && ownList()) {
                    if (!missing.add(from)) missing.remove(from);
                } else if (!stack.isEmpty() && !stack.has(DataComponents.CREATIVE_SLOT_LOCK)) {
                    if (!selected.add(stack)) selected.remove(stack);
                }
            }
            return true;
        }
        if (!dragStack.isEmpty()) {
            ItemStack stack = dragStack;
            dragStack = ItemStack.EMPTY;
            if (destination != null && destination.custom() >= 0) {
                int n = library.add(destination.custom(),List.of(stack));
                refreshLibrary();
                info("added",n,destination.name());
            } else if (destination == null && menu.getCarried().isEmpty()) {
                Slot proxy = menu.getSlot(0);
                proxy.set(stack.copy());
                super.slotClicked(proxy,0,0,event.hasShiftDown()?ContainerInput.QUICK_MOVE:ContainerInput.PICKUP);
                if (hoveredSlot!=null && hoveredSlot.index>=45 && !menu.getCarried().isEmpty()) {
                    super.slotClicked(hoveredSlot,hoveredSlot.index,0,ContainerInput.PICKUP);
                }
            }
        }
        return true;
    }

    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if (dialog!=null || options!=null || sortMenu!=null || dy==0) return true;
        if (x<leftPos || x>=layout.right() || y<topPos || y>=layout.bottom()) return false;
        scrollBy((int)Math.copySign(Math.max(1,Math.round(Math.abs(dy))),-dy),(int)x,(int)y);
        return true;
    }

    private void scrollBy(int diff,int x,int y) {
        if (diff==0 || nav.dragging()) return;
        if (x>=leftPos && x<leftPos+layout.side() && y>=topPos && y<layout.bottom()) nav.scroll(diff);
        else if (!inventory()) setScroll(scroll+diff);
        point(x,y);
    }

    private static int direction(int key) {
        return key==KEY_W ? -1 : key==KEY_S ? 1 : 0;
    }

    private void repeatScroll() {
        boolean activeWindow = minecraft.isWindowActive();
        if ((wasActive && !activeWindow) || dialog!=null || options!=null || sortMenu!=null || query.isFocused()) {
            scrollKeys.reset();
        } else {
            scrollBy(scrollKeys.poll(Util.getMillis()),cursorX,cursorY);
        }
        wasActive = activeWindow;
    }

    @Override public void removed() {
        pressedTool = null;
        scrollKeys.reset();
        super.removed();
    }

    @Override public boolean keyPressed(KeyEvent event) {
        int key = event.key(), mods = event.modifiers();
        suppressChar = false;
        if (sortMenu != null) {
            if (key == KEY_ESCAPE || minecraft.options.keyInventory.matches(event)) closeSortMenu(null);
            else if (key == KEY_RETURN || key == KEY_NUMPADENTER) closeSortMenu(sortMenu.focused());
            else if (key == KEY_UP || key == KEY_DOWN) sortMenu.step(key == KEY_UP ? -1 : 1);
            return true;
        }
        if (options != null) {
            if (options.key(event)) applySettings();
            return true;
        }
        if (dialog!=null) {
            if (key==KEY_ESCAPE) dialog = null;
            else if (key==KEY_RETURN || key==KEY_NUMPADENTER) confirmDialog();
            else if (!dialog.equals("delete")) name.keyPressed(event);
            return true;
        }
        if (query.isFocused()) {
            if (key==KEY_ESCAPE) {
                if (searching()) query.setValue("");
                else query.setFocused(false);
            } else if (key==KEY_RETURN || key==KEY_NUMPADENTER) query.setFocused(false);
            else query.keyPressed(event);
            return true;
        }
        if (minecraft.options.keyChat.matches(event) || (key == KEY_F && event.hasControlDown())) {
            if (!active.group()) choose(nav.defaultEntry(),false);
            scrollKeys.reset();
            query.setFocused(true);
            suppressChar = true;
            return true;
        }
        if (editing() && key==KEY_ESCAPE) { action("done"); return true; }
        if (direction(key)!=0 && (mods & (MOD_CONTROL | MOD_ALT | MOD_SUPER))==0) {
            scrollBy(scrollKeys.press(direction(key),Util.getMillis()),cursorX,cursorY);
            return true;
        }
        if (key==KEY_PAGEUP || key==KEY_PAGEDOWN) {
            setScroll(scroll + (key==KEY_PAGEUP ? -1 : 1)*visibleRows());
            point(cursorX,cursorY);
            return true;
        }
        if (!editing() && dragStack.isEmpty()) {
            if (minecraft.options.keyLoadHotbarActivator.matches(event)) loadHeld = true;
            if (minecraft.options.keySaveHotbarActivator.matches(event)) saveHeld = true;
            for (int i=0;i<9;i++) {
                if (!minecraft.options.keyHotbarSlots[i].matches(event)) continue;
                boolean load = loadHeld || minecraft.options.keyLoadHotbarActivator.isDown();
                boolean save = saveHeld || minecraft.options.keySaveHotbarActivator.isDown();
                if (load || save) {
                    handleHotbarLoadOrSave(minecraft,i,load,save);
                    if (saved()) choose(active,false);
                    return true;
                }
            }
        }
        if (editing() && key!=KEY_ESCAPE && !minecraft.options.keyInventory.matches(event)) return true;
        return super.keyPressed(event);
    }

    @Override public boolean isInputCaptured() {
        return dialog != null || options != null || sortMenu != null
                || (query != null && query.isFocused()) || super.isInputCaptured();
    }

    @Override public boolean preeditUpdated(PreeditEvent event) {
        if (sortMenu != null || options != null) return false;
        if (dialog != null) return !dialog.equals("delete") && name.preeditUpdated(event);
        return query.isFocused() && query.preeditUpdated(event);
    }

    @Override public boolean charTyped(CharacterEvent event) {
        if (sortMenu!=null) return true;
        if (options!=null) { options.type(event); return true; }
        if (dialog!=null) { if (!dialog.equals("delete")) name.charTyped(event); return true; }
        return !suppressChar && query.isFocused() && query.charTyped(event);
    }

    @Override public boolean keyReleased(KeyEvent event) {
        int key = event.key();
        suppressChar = false;
        scrollKeys.release(direction(key));
        if (minecraft.options.keyLoadHotbarActivator.matches(event)) loadHeld=false;
        if (minecraft.options.keySaveHotbarActivator.matches(event)) saveHeld=false;
        return super.keyReleased(event);
    }

    private String fit(String text,int w) {
        if (font.width(text)<=w) return text;
        return font.plainSubstrByWidth(text,Math.max(0,w-font.width("…")))+"…";
    }

    private void button(GuiGraphicsExtractor g, Rect rect, String label, boolean hover) {
        int x=rect.x(),y=rect.y();
        g.fill(x,y,x+rect.w(),y+rect.h(),hover ? 0x594a5b63 : 0x69080d11);
        g.outline(x,y,rect.w(),rect.h(),hover ? accent() : LINE);
        String shortLabel = fit(label,rect.w()-3);
        g.text(font,shortLabel,x+(rect.w()-font.width(shortLabel))/2,y+(rect.h()-8)/2,WHITE,false);
        if (hover && !shortLabel.equals(label)) tip = Component.literal(label);
    }

    private void row(GuiGraphicsExtractor g, Entry entry, int y, int mx, int my) {
        int left = leftPos+4, right = leftPos+layout.side()-4;
        if (entry.heading()) {
            int w = font.width(entry.name());
            g.text(font,entry.name(),left+3,y+6,MUTED,false);
            if (left+w+10 < right) g.fill(left+w+8,y+10,right,y+11,LINE);
            return;
        }
        boolean hover = !nav.dragging() && nav.at(mx,my)==entry;
        boolean current = active==entry;
        if (hover || current) g.fill(left,y,right,y+NAV,current ? 0x2bcbc0b6 : 0x1df2ffff);
        if (entry.id().equals(editId)) g.outline(left,y,right-left,NAV,accent());
        int iconX=left+3;
        g.item(entry.icon(),iconX,y+2);
        if (!layout.compact()) {
            String label = fit(entry.name(),right-left-23);
            g.text(font,label,left+22,y+6,current || hover ? WHITE : 0xffd8dedf,false);
            if (hover && !label.equals(entry.name())) tip = Component.literal(entry.name());
        } else if (hover) tip = Component.literal(entry.name());
        if (hover && entry.custom()>=0) tip=Component.literal(tr("categoryTip",entry.name()));
        if (hover && entry==nav.saved) {
            tip=Component.literal(tr("presets",minecraft.options.keySaveHotbarActivator.getTranslatedKeyMessage().getString(),
                    minecraft.options.keyLoadHotbarActivator.getTranslatedKeyMessage().getString()));
        }
    }

    private void sidebar(GuiGraphicsExtractor g,int mx,int my) {
        int boundary=leftPos+layout.side();
        g.fill(boundary,topPos+5,boundary+1,layout.bottom()-5,LINE);
        row(g,nav.inventory,nav.y(nav.inventory),mx,my);
        row(g,nav.saved,nav.y(nav.saved),mx,my);
        row(g,nav.settings,nav.y(nav.settings),mx,my);
        int y=layout.navY();
        int shown=Math.min(layout.navRows(),nav.rows.size()-state.sidebar);
        for (int i=0;i<shown;i++) row(g,nav.rows.get(i+state.sidebar),y+i*NAV,mx,my);
        int marker = Math.round(markerY());
        if (active==nav.inventory || active==nav.saved || progress(transition)<1
                || (marker>=y && marker<y+shown*NAV)) {
            marker=Math.clamp(marker,topPos+4,layout.bottom()-44);
            g.fill(leftPos+3,marker+2,leftPos+5,marker+NAV-2,accent());
        }
        if (nav.rows.size()>shown) {
            Rect bar = nav.track(), thumb = nav.thumb();
            g.fill(thumb.x(),bar.y(),thumb.x()+thumb.w(),bar.y()+bar.h(),0x38000000);
            g.fill(thumb.x(),thumb.y(),thumb.x()+thumb.w(),thumb.y()+thumb.h(),
                    nav.overTrack(mx,my) || nav.dragging() ? accent() : 0xabc8d1d2);
        }
    }

    private void foldControl(GuiGraphicsExtractor g, int mx, int my) {
        Rect r=layout.foldButton();
        boolean hover=r.hit(mx,my);
        int ink=hover ? accent() : WHITE;
        int x=r.x(), y=r.y();
        g.fill(x,y,x+r.w(),y+r.h(),hover ? 0x70455259 : 0x65080d11);
        g.outline(x,y,r.w(),r.h(),hover ? accent() : LINE);
        // Draw a small sidebar and chevron so the control does not depend on font glyphs.
        g.fill(x+3,y+4,x+4,y+13,MUTED);
        for (int i=-3;i<=3;i++) {
            int px=x+(settings.sidebarCollapsed ? 10-Math.abs(i) : 7+Math.abs(i));
            g.fill(px,y+8+i,px+2,y+9+i,ink);
        }
        if (hover) tip=Component.literal(tr(settings.sidebarCollapsed ? "expand" : "collapse"));
    }

    private void header(GuiGraphicsExtractor g,int mx,int my,float partial) {
        int x=layout.gx(),y=topPos+10;
        if (layout.canFold()) {
            foldControl(g,mx,my);
            x+=21;
        }
        int space=(active.group()?layout.sortButton().x()-5:layout.end())-x;
        String title=searching() && global ? tr("results") : active.name();
        String count=active.group() ? "  "+tr("count",items.size()) : "";
        boolean showCount=font.width(title+count)<=space;
        String text=fit(title,space);
        g.text(font,text,x,y,WHITE,false);
        if (showCount) g.text(font,count,x+font.width(text),y,MUTED,false);
        else if (mx>=x && mx<x+space && my>=y-4 && my<y+12) tip=Component.literal(title+count);
        if (!active.group()) return;
        Rect sort = layout.sortButton();
        SortMenu.renderButton(g,font,sort,currentSort(),ownList(),sortMenu!=null,sort.hit(mx,my),accent());
        if (sort.hit(mx,my)) tip=Component.literal(ownList() ? tr("sort.locked")
                : tr("sort.hint",SortMenu.label(currentSort())));
        Rect box=queryRect(),scope=scopeRect();
        g.fill(box.x(),box.y(),scope.x(),box.y()+box.h(),0x83070d0f);
        g.outline(box.x(),box.y(),box.w(),box.h(),query.isFocused()?accent():LINE);
        query.extractRenderState(g,mx,my,partial);
        String label=tr(global?"all":"local");
        button(g,scope,layout.scopeWidth()<30 ? tr(global?"shortAll":"shortLocal") : label,scope.hit(mx,my));
        if (scope.hit(mx,my)) tip=Component.literal(tr("scopeHint",label));
        if (box.hit(mx,my) && !query.isFocused()) tip=Component.literal(tr("searchHint"));
    }

    private void drawStack(GuiGraphicsExtractor g,ItemStack stack,int x,int y) {
        if (!stack.isEmpty()) {
            g.item(stack,x+1,y+1);
            g.itemDecorations(font,stack,x+1,y+1);
        }
    }

    private void slot(GuiGraphicsExtractor g, Rect r, ItemStack stack, boolean hover, boolean checked) {
        int x=r.x(), y=r.y(), size=r.w();
        g.fill(x,y,x+size-1,y+size-1,checked ? 0x695c4235 : 0x98080c0f);
        g.fill(x,y+size-1,x+size-1,y+size,0x41697276);
        g.fill(x+size-1,y,x+size,y+size,0x41697276);
        if (size==STEP) drawStack(g,stack,x,y);
        else if (!stack.isEmpty()) {
            float scale=size/(float)STEP;
            g.pose().pushMatrix();
            g.pose().translate(x,y);
            g.pose().scale(scale,scale);
            drawStack(g,stack,0,0);
            g.pose().popMatrix();
        }
        if (checked || hover) {
            int mark=1+Math.round(size*4f/STEP);
            if (checked) g.fill(x+1,y+1,x+mark,y+mark,accent());
            g.outline(x,y,size,size,hover ? WHITE : accent());
            if (hover && !stack.isEmpty()) tipStack=stack;
        }
    }

    private void content(GuiGraphicsExtractor g,int mx,int my) {
        boolean presets=saved();
        int x=layout.gridX(presets), y=layout.gy()+lastShift;
        int cols=columns(), rows=visibleRows(), step=layout.step(presets);
        int first=scroll*cols;
        for (int j=0;j<cols*rows;j++) {
            int index=first+j;
            Rect r=layout.cell(j,presets,lastShift);
            ItemStack stack=index<items.size()?items.get(index):ItemStack.EMPTY;
            boolean placeholder=active.custom()>=0 && !searching() && index<items.size() && stack.isEmpty();
            boolean checked=editing() && (placeholder ? ownList() && missing.contains(index) : selected.contains(stack));
            slot(g,r,stack,index==hoverIndex,checked);
            if (placeholder) {
                g.centeredText(font,"?",r.x()+step/2,r.y()+(step-8)/2,MUTED);
                if (index==hoverIndex) tip=Component.literal(tr("missing",library.categories().get(active.custom()).itemId(index)));
            }
            if (presets && j%9==0 && x>=layout.gx()+12) g.text(font,Integer.toString(scroll+j/9+1),r.x()-10,r.y()+5,MUTED,false);
        }
        if (items.isEmpty()) {
            String msg=fit(tr(searching()?"none":"empty"),cols*step-8);
            int center=y+rows*step/2;
            g.fill(x,center-10,x+cols*step,center+10,0xe5182024);
            g.centeredText(font,msg,x+cols*step/2,center-4,WHITE);
        }
        if (limit()>0) {
            Rect bar=track();
            int h=thumbHeight(), pos=bar.y()+(bar.h()-h)*scroll/limit();
            g.fill(bar.x()+2,bar.y(),bar.x()+5,bar.y()+bar.h(),0x6006080a);
            g.fill(bar.x()+2,pos,bar.x()+5,pos+h,bar.hit(mx,my)||scrolling ? accent() : 0x9bc7ced1);
        }
    }

    private void playerPage(GuiGraphicsExtractor g,int mx,int my) {
        int x=layout.savedX(),y=layout.invY()+lastShift;
        InventoryScreen.extractEntityInInventoryFollowsMouse(g,x+44,y-48,x+119,y-3,19,0.0625f,mx,my,minecraft.player);
        for (int i=5;i<=46;i++) {
            if (i>=36 && i<45) continue;
            Rect r=layout.inventory(i,lastShift);
            Slot actual=menu.getSlot(i);
            boolean hover=actual==hoveredSlot;
            ItemStack stack=i==46?ItemStack.EMPTY:actual.getItem();
            slot(g,r,stack,hover,false);
            if (stack.isEmpty() && (i<=8 || i>=45)) {
                if (i==46) g.centeredText(font,"×",r.x()+9,r.y()+5,0xffff9884);
                else {
                    Item example=switch(i) {
                        case 5 -> Items.LEATHER_HELMET;
                        case 6 -> Items.LEATHER_CHESTPLATE;
                        case 7 -> Items.LEATHER_LEGGINGS;
                        case 8 -> Items.LEATHER_BOOTS;
                        default -> Items.SHIELD;
                    };
                    g.item(example.getDefaultInstance(),r.x()+1,r.y()+1);
                    g.fill(r.x()+1,r.y()+1,r.x()+17,r.y()+17,0xb011161b);
                }
                if (hover) tip=Component.literal(tr("slot"+i));
            }
        }
    }

    private void footer(GuiGraphicsExtractor g,int mx,int my) {
        int sel=minecraft.player.getInventory().getSelectedSlot();
        if (sel!=hotSelected) {
            hotFrom=hotPosition();
            hotSelected=sel;
            hotTransition=Util.getMillis();
        }
        for (int i=0;i<9;i++) {
            Rect r=layout.hotbar(i);
            Slot s=menu.getSlot((inventory()?36:45)+i);
            slot(g,r,s.getItem(),s==hoveredSlot,false);
        }
        g.outline(layout.gx()+Math.round(hotPosition()*STEP)-1,layout.hotY()-1,STEP+2,STEP+2,accent());
        List<String> buttons=actions();
        int end=buttons.isEmpty()?layout.end():actionRect(0).x()-3;
        String label=editing()?tr("editing",nav.get(editId).name(),selected.size()+missing.size()):tr("hotbar");
        if (end>layout.gx()+20) g.text(font,fit(label,end-layout.gx()),layout.gx(),bottomY()+3,MUTED,false);
        for (int i=0;i<buttons.size();i++) {
            String id=buttons.get(i);
            Rect r=actionRect(i);
            String caption=tr(id);
            if (id.equals("add") && font.width(caption)+14<=r.w()) caption+=" "+selected.size();
            button(g,r,caption,r.hit(mx,my));
            if (r.hit(mx,my)) tip=Component.literal(tr(id+"Hint"));
        }
        String note=editing() && font.width(label)>end-layout.gx() ? label : "";
        if (Util.getMillis()<messageUntil) note=message;
        if (!library.error().isBlank()) note=tr("diskError");
        int space=layout.end()-layout.gx()-9*STEP-6;
        if (!note.isEmpty() && (space>=font.width(note) || !editing() || end<=layout.gx()+20)) {
            if (space>=font.width(note)) g.text(font,note,layout.end()-font.width(note),layout.hotY()+5,WHITE,false);
            else {
                note=fit(note,imageWidth-10);
                int cx=leftPos+imageWidth/2, y=topPos>=19 ? topPos-12 : topPos+imageHeight/2;
                if (topPos>=19 || Util.getMillis()<messageUntil || !library.error().isBlank()) {
                    g.fill(cx-font.width(note)/2-5,y-4,cx+font.width(note)/2+5,y+12,0xf01b2226);
                    g.centeredText(font,note,cx,y,WHITE);
                }
            }
        }
    }

    private void popup(GuiGraphicsExtractor g,int mx,int my,float partial) {
        g.fill(0,0,width,height,0x9205090b);
        int x=width/2,y=height/2;
        g.fill(x-110,y-40,x+110,y+43,0xff1e262a);
        g.outline(x-110,y-40,220,83,LINE);
        g.text(font,tr(dialog),x-100,y-29,WHITE,false);
        if (dialog.equals("delete")) g.text(font,fit(tr("confirmDelete",nav.get(editId).name()),200),x-100,y-4,0xffffaf95,false);
        else name.extractRenderState(g,mx,my,partial);
        button(g,cancelRect(),tr("cancel"),cancelRect().hit(mx,my));
        button(g,confirmRect(),tr(dialog.equals("delete")?"delete":"confirm"),confirmRect().hit(mx,my));
    }

    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float partial) {
        if (layout==null) return;
        arrangeTools();
        animateSidebar();
        lastShift=offset();
        point(mx,my);
        repeatScroll();
        tip=null;
        tipStack=ItemStack.EMPTY;
        int color=(Math.round(settings.opacity*2.55f)<<24) | 0x151d21;
        g.fill(leftPos,topPos,layout.right(),layout.bottom(),color);
        g.outline(leftPos,topPos,imageWidth,imageHeight,0x9b485357);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float partial) {
        if (layout==null) return;
        sidebar(g,mx,my);
        header(g,mx,my,partial);
        if (inventory()) playerPage(g,mx,my);
        else content(g,mx,my);
        float fade=1-progress(transition);
        if (fade>0) {
            g.fill(layout.gx(),layout.gy(),layout.end(),bottomY(),(Math.round(fade*170)<<24)|0x131a1c);
        }
        footer(g,mx,my);
        boolean blocked = options!=null || dialog!=null || sortMenu!=null;
        for (AbstractWidget widget : Screens.getWidgets(this)) {
            if (tool(widget))
                widget.extractRenderState(g,blocked ? -1 : mx,blocked ? -1 : my,partial);
        }
        ScreenEvents.afterForeground(this).invoker().afterForeground(this,g,mx,my,partial);
        // JEI draws container overlays at the start of this vanilla pass, even with an empty cursor.
        // Let vanilla draw the real carried stack once. QuickPick only adds its local drag preview.
        extractCarriedItem(g,mx,my);
        g.nextStratum();
        if (options!=null) options.render(g,mx,my,partial,layout);
        else if (dialog!=null) popup(g,mx,my,partial);
        else if (sortMenu!=null) sortMenu.render(g,font,layout,accent());
        else if (menu.getCarried().isEmpty()) {
            ItemStack cursor=dragStack;
            if (cursor.isEmpty() && Math.abs(mx-pressX)+Math.abs(my-pressY)>4) {
                if (dragIndex>=0 && dragIndex<items.size()) cursor=items.get(dragIndex);
                if (dragCategory!=null) cursor=dragCategory.icon();
            }
            if (!cursor.isEmpty()) drawStack(g,cursor,mx-9,my-9);
            else if (tip!=null) g.setTooltipForNextFrame(font,tip,mx,my);
            else if (!tipStack.isEmpty()) g.setTooltipForNextFrame(font,tipStack,mx,my);
        }
    }
}
