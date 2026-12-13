package dev.creativequickpick;

import dev.creativequickpick.data.Library;
import dev.creativequickpick.search.Catalog;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

import static dev.creativequickpick.Layout.NAV;

final class Navigation {
    record Entry(String id, String name, ItemStack icon, List<ItemStack> items, int custom) {
        boolean group() { return items != null; }
        boolean heading() { return icon == null; }
    }

    final Entry inventory = button("inventory", Items.CHEST.getDefaultInstance());
    final Entry saved = button("saved", Items.BOOKSHELF.getDefaultInstance());
    final Entry settings = button("settings", Items.COMPARATOR.getDefaultInstance());
    final List<Entry> rows = new ArrayList<>();
    private final BrowseState state;
    private final Library library;
    private final Catalog catalog;
    private Layout layout;

    Navigation(Layout layout, Library library, Catalog catalog, BrowseState state) {
        this.layout = layout;
        this.library = library;
        this.catalog = catalog;
        this.state = state;
        rebuild();
    }

    private Entry button(String id, ItemStack icon) {
        return new Entry(id, I18n.get("quickpick." + id), icon, null, -1);
    }

    private void heading(String id) {
        if (!layout.compact()) rows.add(button(id, null));
    }

    void resize(Layout next) {
        boolean changeHeadings = next.compact() != layout.compact();
        layout = next;
        if (changeHeadings) rebuild();
        else scroll(0);
    }

    void rebuild() {
        rows.clear();
        rows.add(button("create", Items.WRITABLE_BOOK.getDefaultInstance()));
        int i = 0;
        for (var c : library.categories()) {
            rows.add(new Entry(c.id(), c.name(), c.icon().isEmpty() ? Items.BUNDLE.getDefaultInstance() : c.icon(), c.items(), i++));
        }
        rows.add(button(state.showSources ? "groups" : "sources", Items.COMPASS.getDefaultInstance()));
        if (state.showSources) {
            for (Catalog.Group g : catalog.sources()) {
                rows.add(new Entry("source/" + g.id(), g.name(), g.icon(), g.items(), -1));
            }
        } else {
            for (boolean vanilla : new boolean[]{true, false}) {
                boolean first = true;
                for (Catalog.Group g : catalog.groups()) {
                    if (vanilla != g.vanilla()) continue;
                    if (first) heading(vanilla ? "minecraft" : "mods");
                    first = false;
                    rows.add(new Entry(g.id(), g.name(), g.icon(), g.items(), -1));
                }
            }
        }
        scroll(0);
    }

    Entry get(String id) {
        if (id.equals(inventory.id())) return inventory;
        if (id.equals(saved.id())) return saved;
        if (id.equals(settings.id())) return settings;
        for (Entry e : rows) if (id.equals(e.id())) return e;
        return null;
    }

    Entry defaultEntry() {
        for (Entry e : rows) if (e.group() && e.custom() == -1) return e;
        for (Entry e : rows) if (e.group()) return e;
        return inventory;
    }

    Entry at(double x, double y) {
        if (x < layout.left()+2 || x >= layout.left()+layout.side()-2) return null;
        if (y >= layout.top()+4 && y < layout.top()+44) return y < layout.top()+24 ? inventory : saved;
        if (y >= layout.bottom()-24 && y < layout.bottom()-4) return settings;
        if (y < layout.navY() || y >= layout.navY() + layout.navRows() * NAV) return null;
        int i = state.sidebar + ((int)y - layout.navY()) / NAV;
        return i < rows.size() ? rows.get(i) : null;
    }

    int y(Entry e) {
        if (inventory.equals(e)) return layout.top()+4;
        if (saved.equals(e)) return layout.top()+24;
        if (settings.equals(e)) return layout.bottom()-24;
        return layout.navY() + (rows.indexOf(e) - state.sidebar) * NAV;
    }

    void reveal(Entry e) {
        int i = rows.indexOf(e);
        if (i >= 0) state.sidebar = Math.clamp(state.sidebar, Math.max(0, i-layout.navRows()+1), i);
        scroll(0);
    }

    void scroll(int diff) {
        state.sidebar = Math.clamp(state.sidebar+diff, 0, Math.max(0, rows.size()-layout.navRows()));
    }
}
