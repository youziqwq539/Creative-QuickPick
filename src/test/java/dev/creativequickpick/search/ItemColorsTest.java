package dev.creativequickpick.search;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.junit.jupiter.api.Test;

class ItemColorsTest {
    @Test
    void onlyInfersDyesWhenBothWhiteAndBlackVariantsExist() {
        var ids = Set.of("white_wool", "black_wool", "white_tulip", "tiles/white_tile", "tiles/black_tile");
        assertTrue(ColorOrder.dyeVariant("red_wool", "red", ids::contains));
        assertTrue(ColorOrder.dyeVariant("tiles/light_blue_tile", "light_blue", ids::contains));
        assertFalse(ColorOrder.dyeVariant("red_sand", "red", ids::contains));
        assertFalse(ColorOrder.dyeVariant("red_tulip", "red", ids::contains));
        assertFalse(ColorOrder.dyeVariant("redstone", "red", path -> true));
    }

    @Test
    void ordersWarmAndCoolShadesAroundTheWheel() {
        ascending(0xf00010, 0xff0000, 0x835432, 0xf9801d, 0xfed83d, 0x80c71f, 0x00ff00,
                0x169c9c, 0x3ab3da, 0x3c44aa, 0x8932b8, 0xc74ebd, 0xf38baa);
    }

    @Test
    void followsPinkWithNeutralShadesFromWhiteToBlack() {
        ascending(0xf38baa, 0xf9fffe, 0x9d9d97, 0x777777, 0x474f52, 0x1d1d21, 0x000000);
        assertEquals(ColorOrder.rgbKey(0xffffff), ColorOrder.rgbKey(0xf9fffe));
    }

    @Test
    void brighterShadesComeFirstAndArgbTintMatchesRgb() {
        ascending(0x00ffff, 0x008888, 0x004444);
        assertEquals(ColorOrder.rgbKey(0xff112233), ColorOrder.rgbKey(0x112233));
    }

    private static void ascending(int... colors) {
        for (int i = 1; i < colors.length; i++) {
            assertTrue(ColorOrder.rgbKey(colors[i - 1]) < ColorOrder.rgbKey(colors[i]),
                    "Expected #%06x before #%06x".formatted(colors[i - 1], colors[i]));
        }
    }
}
