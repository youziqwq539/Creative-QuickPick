package dev.creativequickpick.search;

import com.ibm.icu.text.CollationKey;
import com.ibm.icu.text.Collator;
import dev.creativequickpick.data.Settings.Sort;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenCustomHashMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.SessionSearchTrees;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackLinkedSet;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.CreativeModeTabSearchRegistry;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;

/**
 * Client-thread view of the creative tabs built for this player. Treat returned stacks as
 * read-only prototypes and copy them before changing their count or components.
 */
public final class Catalog {
    public record Group(String id, String name, ItemStack icon, List<ItemStack> items, boolean vanilla) {}

    private final Pinyin pinyin = new Pinyin();
    private final Map<List<ItemStack>, CreativeModeTab> tabByItems = new IdentityHashMap<>();
    private final Map<ItemStack, String> names = new Object2ObjectOpenCustomHashMap<>(ItemStackLinkedSet.TYPE_AND_TAG);
    private final Map<ItemStack, String> origins = new Object2ObjectOpenCustomHashMap<>(ItemStackLinkedSet.TYPE_AND_TAG);
    private final Map<ItemStack, Integer> colors = new Object2ObjectOpenCustomHashMap<>(ItemStackLinkedSet.TYPE_AND_TAG);
    private final Map<ItemStack, String> kinds = new Object2ObjectOpenCustomHashMap<>(ItemStackLinkedSet.TYPE_AND_TAG);
    private final Map<ItemStack, CollationKey> nameKeys = new Object2ObjectOpenCustomHashMap<>(ItemStackLinkedSet.TYPE_AND_TAG);
    private Collator collator;
    private final Map<String, String> modNames = new HashMap<>();
    private ClientPacketListener connection;
    private Language language;
    private Collection<ItemStack> searchContents;
    private List<Group> groups = List.of();
    private List<Group> sources = List.of();
    private List<ItemStack> all = List.of();
    private List<ItemStack> available = List.of();

    public static void warmUp() {
        Pinyin.warmUp();
    }

    public List<Group> groups() { return groups; }
    public List<Group> sources() { return sources; }

    /** Only the stacks allowed in creative global search. */
    public List<ItemStack> all() { return all; }

    /** Global search plus stacks visible only inside their parent tab(s). */
    public List<ItemStack> available() { return available; }

    /** Release session and translated data on logout or resource reload. */
    public void invalidate() {
        connection = null;
        language = null;
        searchContents = null;
        groups = sources = List.of();
        all = available = List.of();
        tabByItems.clear();
        names.clear();
        origins.clear();
        colors.clear();
        kinds.clear();
        nameKeys.clear();
        collator = null;
        modNames.clear();
        pinyin.clear();
    }

    /** Call after vanilla has updated tabs for the current feature flags and permissions. */
    public void refresh() {
        ClientPacketListener current = Minecraft.getInstance().getConnection();
        Language currentLanguage = Language.getInstance();
        Collection<ItemStack> search = CreativeModeTabs.searchTab().getDisplayItems();
        // CreativeModeTab.buildContents replaces the collection on every rebuild.
        if (searchContents == search && language == currentLanguage && connection == current) return;
        invalidate();
        connection = current;
        language = currentLanguage;
        all = List.copyOf(search);
        Set<ItemStack> visible = ItemStackLinkedSet.createTypeAndComponentsSet();
        visible.addAll(all);
        List<Group> tabs = new ArrayList<>();
        for (CreativeModeTab tab : CreativeModeTabRegistry.getSortedCreativeModeTabs()) {
            addTab(tab, visible, tabs);
        }
        // NeoForge keeps the operator category outside the normal tab ordering.
        for (CreativeModeTab tab : CreativeModeTabRegistry.getDefaultTabs()) {
            addTab(tab, visible, tabs);
        }
        groups = List.copyOf(tabs);
        visible.removeIf(ItemStack::isEmpty);
        available = List.copyOf(visible);
        Map<String, List<ItemStack>> byMod = new HashMap<>();
        for (ItemStack stack : available) {
            String mod = creator(stack);
            origins.put(stack, mod);
            byMod.computeIfAbsent(mod, id -> new ArrayList<>()).add(stack);
        }
        sources = byMod.entrySet().stream().map(entry -> {
            String id = entry.getKey();
            String title = modNames.computeIfAbsent(id, Catalog::modName);
            List<ItemStack> items = List.copyOf(entry.getValue());
            return new Group(id, title, items.getFirst(), items, id.equals("minecraft"));
        }).sorted(Comparator.comparing(Group::vanilla).reversed()
                .thenComparing(Group::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Group::id)).toList();
        searchContents = search;
    }

    private void addTab(CreativeModeTab tab, Set<ItemStack> visible, List<Group> tabs) {
        if (tab.getType() != CreativeModeTab.Type.CATEGORY || !tab.hasAnyItems()) return;
        ResourceLocation key = CreativeModeTabRegistry.getName(tab);
        if (key == null) return;
        List<ItemStack> items = List.copyOf(tab.getDisplayItems());
        tabs.add(new Group(key.toString(), tab.getDisplayName().getString(), tab.getIconItem(), items,
                key.getNamespace().equals("minecraft")));
        visible.addAll(items);
        if (tab.hasSearchBar()) tabByItems.put(items, tab);
    }

    private static String creator(ItemStack stack) {
        // The NeoForge hook understands e.g. modded potions and enchantments on vanilla items.
        String mod = stack.getItem().getCreatorModId(stack);
        return mod == null || mod.isBlank() ? BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace() : mod;
    }

    private static String modName(String id) {
        return ModList.get().getModContainerById(id).map(mod -> mod.getModInfo().getDisplayName()).orElse(id);
    }

    public List<ItemStack> search(String query, List<ItemStack> scope) {
        return search(query, scope, true);
    }

    /** Always sort the filtered view, never a tab, a library document or a vanilla slot list. */
    public List<ItemStack> ordered(List<ItemStack> stacks, Sort sort) {
        if (stacks.size() < 2) return stacks;
        return switch (sort) {
            case VANILLA -> stacks;
            case COLOR -> ItemOrder.group(stacks, ItemStack::isEmpty,
                    stack -> colors.computeIfAbsent(stack, ItemColors::key), new TreeMap<>());
            case TYPE -> ItemOrder.group(stacks, ItemStack::isEmpty,
                    stack -> kinds.computeIfAbsent(stack, ItemKinds::key), new LinkedHashMap<>());
            case NAME -> {
                if (collator == null) {
                    collator = ItemOrder.collator(Minecraft.getInstance().getLanguageManager().getSelected());
                }
                yield ItemOrder.group(stacks, ItemStack::isEmpty,
                        stack -> nameKeys.computeIfAbsent(stack, s -> collator.getCollationKey(displayName(s))),
                        new TreeMap<>());
            }
        };
    }

    private String displayName(ItemStack stack) {
        return names.computeIfAbsent(stack, item -> item.getHoverName().getString());
    }

    /** Null scope searches globally. Preserve the tab's own order and component variants. */
    public List<ItemStack> search(String query, List<ItemStack> scope, boolean usePinyin) {
        List<ItemStack> candidates = scope == null ? all : scope;
        if (query.isBlank() || candidates.isEmpty()) return candidates;
        SearchQuery parsed = SearchQuery.parse(query, pinyin, usePinyin);
        Set<ItemStack> vanilla = vanillaMatches(parsed, candidates);
        List<ItemStack> result = new ArrayList<>();
        for (ItemStack stack : candidates) {
            if (stack.isEmpty()) continue;
            if (vanilla.contains(stack) || matches(stack, parsed)) result.add(stack);
        }
        return List.copyOf(result);
    }

    private boolean matches(ItemStack stack, SearchQuery query) {
        return switch (query.mode()) {
            case SOURCE -> {
                String mod = origins.computeIfAbsent(stack, Catalog::creator);
                yield mod.contains(query.text()) || query.matchesName().test(modNames.computeIfAbsent(mod, Catalog::modName));
            }
            case TAG -> stack.getTags().anyMatch(tag ->
                    query.matchesId(tag.location().getNamespace(), tag.location().getPath()));
            case ITEM -> {
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
                yield query.matchesId(id.getNamespace(), id.getPath())
                        || (id.getNamespace().contains(query.namespace()) &&
                        query.matchesName().test(displayName(stack)));
            }
        };
    }

    private Set<ItemStack> vanillaMatches(SearchQuery query, List<ItemStack> candidates) {
        if (connection == null || query.mode() == SearchQuery.Mode.SOURCE) return Set.of();
        SessionSearchTrees trees = connection.searchTrees();
        CreativeModeTab tab = tabByItems.getOrDefault(candidates, CreativeModeTabs.searchTab());
        Set<ItemStack> result = ItemStackLinkedSet.createTypeAndComponentsSet();
        if (query.mode() == SearchQuery.Mode.TAG) {
            result.addAll(trees.creativeTagSearch(CreativeModeTabSearchRegistry.getTagSearchKey(tab)).search(query.text()));
        } else {
            result.addAll(trees.creativeNameSearch(CreativeModeTabSearchRegistry.getNameSearchKey(tab)).search(query.text()));
        }
        return result;
    }
}
