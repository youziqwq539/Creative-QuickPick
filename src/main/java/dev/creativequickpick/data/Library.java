package dev.creativequickpick.data;

import com.google.gson.JsonParseException;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Client-thread library shared by every world and server in this instance. */
public final class Library {
    private static final Logger LOG = LoggerFactory.getLogger(Library.class);
    private static final int VERSION = 1;
    private final JsonFile<Settings> preferences;
    private final JsonFile<Document> file;
    private final Supplier<HolderLookup.Provider> registries;
    private final Map<Ref, ItemStack> available = new HashMap<>();
    private final List<Category> categories;
    public final Settings settings;

    public Library() {
        this(FMLPaths.CONFIGDIR.get().resolve("creative_quickpick"),
                () -> Minecraft.getInstance().level.registryAccess());
    }

    Library(Path directory, Supplier<HolderLookup.Provider> registries) {
        this.registries = registries;
        preferences = new JsonFile<>(directory.resolve("settings.json"), Settings.class);
        file = new JsonFile<>(directory.resolve("categories.json"), Document.class);
        settings = preferences.load(Settings::new, Settings::normalize);
        categories = file.load(() -> new Document(VERSION, new ArrayList<>()), Document::validate).categories;
        categories.forEach(category -> category.resolve(available));
    }

    public void saveSettings() {
        settings.normalize();
        preferences.save(settings);
    }

    public String error() {
        return file.error().isEmpty() ? preferences.error() : file.error();
    }

    public List<Category> categories() {
        return Collections.unmodifiableList(categories);
    }

    /**
     * Rebind by exact persisted key. Never reconstruct arbitrary stacks from disk.
     * A missing mod, disabled feature or unavailable variant keeps its original slot.
     */
    public void refresh(List<ItemStack> catalog) {
        available.clear();
        Set<String> ids = new HashSet<>();
        for (Category category : categories) {
            if (category.icon != null) ids.add(category.icon.id);
            for (Ref slot : category.slots) ids.add(slot.id);
        }
        if (!ids.isEmpty()) {
            for (ItemStack stack : catalog) {
                if (!stack.isEmpty() && ids.contains(itemId(stack))) remember(stack);
            }
        }
        categories.forEach(category -> category.resolve(available));
    }

    public int create(String name, ItemStack icon) {
        if (name == null || name.isBlank()) return -1;
        Category category = new Category();
        category.name = name.strip();
        category.icon = remember(icon);
        categories.add(category);
        changed(category);
        return categories.size() - 1;
    }

    public void rename(int index, String name) {
        if (name == null || name.isBlank()) return;
        categories.get(index).name = name.strip();
        save();
    }

    public void setIcon(int index, ItemStack icon) {
        Category category = categories.get(index);
        category.icon = remember(icon);
        changed(category);
    }

    public void delete(int index) {
        categories.remove(index);
        save();
    }

    /** Destination is the final index, in either direction. */
    public void moveCategory(int from, int to) {
        move(categories, from, to);
        save();
    }

    public int add(int category, Collection<ItemStack> stacks) {
        Category target = categories.get(category);
        Set<Ref> seen = new HashSet<>(target.slots);
        int previous = target.slots.size();
        for (ItemStack stack : stacks) {
            Ref ref = remember(stack);
            if (ref != null && seen.add(ref)) target.slots.add(ref);
        }
        int added = target.slots.size() - previous;
        if (added > 0) changed(target);
        return added;
    }

    public void remove(int category, int item) {
        removeAll(category, List.of(item));
    }

    /** Indices refer to the original order, including missing entries. */
    public void removeAll(int category, Collection<Integer> indices) {
        Category target = categories.get(category);
        Set<Integer> removed = new HashSet<>(indices);
        List<Ref> kept = new ArrayList<>();
        for (int i = 0; i < target.slots.size(); i++) {
            if (!removed.contains(i)) kept.add(target.slots.get(i));
        }
        if (kept.size() != target.slots.size()) {
            target.slots = kept;
            changed(target);
        }
    }

    public void moveItem(int category, int from, int to) {
        Category target = categories.get(category);
        move(target.slots, from, to);
        changed(target);
    }

    private static <T> void move(List<T> list, int from, int to) {
        if (from != to && from >= 0 && to >= 0 && from < list.size() && to < list.size()) {
            list.add(to, list.remove(from));
        }
    }

    private void changed(Category category) {
        category.resolve(available);
        save();
    }

    private void save() {
        file.save(new Document(VERSION, categories));
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private Ref remember(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        String id = itemId(stack);
        try {
            // SNBT sorts compound keys and preserves NBT numeric types. The single-item
            // codec omits the outer count while retaining counts inside containers.
            String components = null;
            if (!stack.isComponentsPatchEmpty()) {
                CompoundTag tag = (CompoundTag) ItemStack.SINGLE_ITEM_CODEC.encodeStart(
                        registries.get().createSerializationContext(NbtOps.INSTANCE), stack).getOrThrow();
                if (tag.contains("components")) components = tag.getCompound("components").toString();
            }
            Ref ref = new Ref(id, components);
            available.computeIfAbsent(ref, key -> stack.copyWithCount(1));
            return ref;
        } catch (RuntimeException failure) {
            // A broken third-party codec must not invalidate other saved entries.
            LOG.warn("Could not index creative item {}", id, failure);
            return null;
        }
    }

    private record Ref(String id, String components) {
        void validate() {
            if (id == null || id.isBlank()) throw new JsonParseException("Missing item ID");
        }
    }

    private record Document(int version, List<Category> categories) {
        void validate() {
            if (version > VERSION) throw new UnsupportedOperationException("Newer category format " + version);
            if (version != VERSION || categories == null) throw new JsonParseException("Invalid category document");
            Set<String> ids = new HashSet<>();
            for (Category category : categories) {
                if (category == null || category.id == null || category.id.isBlank() || !ids.add(category.id)
                        || category.name == null || category.name.isBlank() || category.slots == null) {
                    throw new JsonParseException("Invalid category");
                }
                if (category.icon != null) category.icon.validate();
                for (Ref ref : category.slots) {
                    if (ref == null) throw new JsonParseException("Invalid item");
                    ref.validate();
                }
            }
        }
    }

    public static final class Category {
        private final String id = UUID.randomUUID().toString();
        private String name;
        private Ref icon;
        private List<Ref> slots = new ArrayList<>();
        private transient ItemStack resolvedIcon;
        private transient List<ItemStack> resolved;

        private Category() {}

        public String id() { return id; }
        public String name() { return name; }
        public ItemStack icon() { return resolvedIcon; }
        public List<ItemStack> items() { return resolved; }
        public String itemId(int index) { return slots.get(index).id; }

        private void resolve(Map<Ref, ItemStack> available) {
            resolvedIcon = available.getOrDefault(icon, ItemStack.EMPTY);
            resolved = slots.stream().map(ref -> available.getOrDefault(ref, ItemStack.EMPTY)).toList();
        }
    }
}
