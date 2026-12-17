package dev.creativequickpick.search;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/** A material-independent group for catalogue display. Never changes the underlying stack. */
final class ItemKinds {
    private ItemKinds() {}

    // Tags take precedence over spelling. Test specific shapes before broader material groups.
    private record Kind(String name, String tag) {}
    private static final List<Kind> KINDS = List.of(
            new Kind("stairs", "minecraft:stairs"), new Kind("slab", "minecraft:slabs"),
            new Kind("wall", "minecraft:walls"), new Kind("fence_gate", "minecraft:fence_gates"),
            new Kind("fence", "minecraft:fences"), new Kind("door", "minecraft:doors"),
            new Kind("trapdoor", "minecraft:trapdoors"), new Kind("button", "minecraft:buttons"),
            new Kind("hanging_sign", "minecraft:hanging_signs"), new Kind("sign", "minecraft:signs"),
            new Kind("planks", "minecraft:planks"), new Kind("log", "minecraft:logs"),
            new Kind("leaves", "minecraft:leaves"), new Kind("sapling", "minecraft:saplings"),
            new Kind("flower", "minecraft:flowers"), new Kind("rail", "minecraft:rails"),
            new Kind("wool", "minecraft:wool"), new Kind("carpet", "minecraft:wool_carpets"),
            new Kind("concrete", "c:concretes"), new Kind("concrete_powder", "c:concrete_powders"),
            new Kind("glazed_terracotta", "c:glazed_terracottas"), new Kind("terracotta", "minecraft:terracotta"),
            new Kind("glass_pane", "c:glass_panes"), new Kind("glass", "c:glass_blocks"),
            new Kind("bed", "minecraft:beds"), new Kind("candle", "minecraft:candles"),
            new Kind("banner", "minecraft:banners"), new Kind("shulker_box", "c:shulker_boxes"),
            new Kind("ore", "c:ores"), new Kind("ingot", "c:ingots"),
            new Kind("nugget", "c:nuggets"), new Kind("dye", "c:dyes"),
            new Kind("pickaxe", "minecraft:pickaxes"), new Kind("axe", "minecraft:axes"),
            new Kind("shovel", "minecraft:shovels"), new Kind("hoe", "minecraft:hoes"),
            new Kind("sword", "minecraft:swords"), new Kind("arrow", "minecraft:arrows"),
            new Kind("helmet", "minecraft:head_armor"), new Kind("chestplate", "minecraft:chest_armor"),
            new Kind("leggings", "minecraft:leg_armor"), new Kind("boots", "minecraft:foot_armor"),
            new Kind("chest_boat", "minecraft:chest_boats"), new Kind("boat", "minecraft:boats"),
            new Kind("bucket", "c:buckets"), new Kind("music_disc", "c:music_discs"));
    private static final List<String> EXTRA = List.of("pressure_plate", "bricks", "spawn_egg",
            "smithing_template", "banner_pattern", "pottery_sherd", "coral_block", "coral_fan", "coral");

    static String key(ItemStack stack) {
        return classify(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                stack.getTags().map(tag -> tag.location().toString()).collect(Collectors.toSet()));
    }

    static String classify(String id, Set<String> tags) {
        for (Kind kind : KINDS) if (tags.contains(kind.tag())) return kind.name();
        // Vanilla servers may omit common tags. Match whole suffixes, longest overlaps first.
        String path = id.substring(Math.max(id.lastIndexOf(':'), id.lastIndexOf('/')) + 1);
        for (Kind kind : KINDS) if (matches(path, kind.name())) return kind.name();
        for (String name : EXTRA) if (matches(path, name)) return name;
        // Keep unknown types separate across mods, and variants of a single item together.
        return id;
    }

    private static boolean matches(String path, String name) {
        int start = path.length() - name.length();
        return path.endsWith(name) && (start == 0 || path.charAt(start - 1) == '_');
    }
}
