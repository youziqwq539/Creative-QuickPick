package dev.creativequickpick.search;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.junit.jupiter.api.Test;

class ItemKindsTest {
    private static String untagged(String id) {
        return ItemKinds.classify(id, Set.of());
    }

    @Test
    void usesTagsForUnconventionallyNamedItemsAndRespectsShapePriority() {
        assertEquals(untagged("minecraft:oak_stairs"), ItemKinds.classify("mod:marble_steps", Set.of("minecraft:stairs")));
        assertEquals("slab", ItemKinds.classify("mod:cut_glass", Set.of("minecraft:slabs", "c:glass_blocks")));
        assertEquals("glass", ItemKinds.classify("mod:crystal", Set.of("c:glass_blocks")));
    }

    @Test
    void groupsVariantsWithoutTagsIncludingOnVanillaServers() {
        for (String kind : new String[] {"stairs", "slab", "wall", "log", "wool", "concrete", "concrete_powder",
                "glass", "glass_pane", "pressure_plate", "axe", "pickaxe", "spawn_egg"}) {
            assertEquals(kind, untagged("example:blocks/custom_" + kind));
        }
        assertEquals(untagged("minecraft:red_stained_glass"), untagged("mod:blue_stained_glass"));
        assertNotEquals(untagged("minecraft:blue_stained_glass"), untagged("minecraft:blue_stained_glass_pane"));
    }

    @Test
    void handlesOverlappingSuffixesAndUnrelatedNames() {
        assertEquals("glazed_terracotta", untagged("minecraft:blue_glazed_terracotta"));
        assertEquals("terracotta", untagged("minecraft:blue_terracotta"));
        assertEquals("hanging_sign", untagged("minecraft:oak_hanging_sign"));
        assertEquals("minecraft:stone_axe_head", untagged("minecraft:stone_axe_head"));
        assertNotEquals(untagged("moda:machine"), untagged("modb:machine"));
        assertEquals("mod:catalog", untagged("mod:catalog"));
    }
}
