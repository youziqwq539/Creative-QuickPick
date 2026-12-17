package dev.creativequickpick.search;

import static dev.creativequickpick.search.ColorOrder.rgbKey;

import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.FastColor.ABGR32;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Client-thread colour estimates. The catalogue caches keys for the lifetime of the resources. */
final class ItemColors {
    private ItemColors() {}

    static int key(ItemStack stack) {
        if (stack.isEmpty()) return Integer.MAX_VALUE;
        var dyed = stack.get(DataComponents.DYED_COLOR);
        if (dyed != null) return rgbKey(dyed.rgb());

        // Vanilla servers need not supply NeoForge's common dye tags. Use the registry
        // path as a fallback so e.g. red wool and red terracotta stay together there too.
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        Predicate<String> registered = path -> BuiltInRegistries.ITEM.containsKey(id.withPath(path));
        DyeColor named = null;
        for (DyeColor dye : DyeColor.values()) {
            if (stack.is(dye.getDyedTag()) || stack.is(dye.getTag())) return dyeKey(dye);
            if (ColorOrder.dyeVariant(id.getPath(), dye.getName(), registered)) named = dye;
        }
        if (named != null) return dyeKey(named);

        Minecraft mc = Minecraft.getInstance();
        try {
            int tint = mc.getItemColors().getColor(stack, 0);
            if (tint != -1) return rgbKey(tint);
            var model = mc.getItemRenderer().getModel(stack, mc.level, mc.player, 0);
            int rgb = sample(model.getParticleIcon(ModelData.EMPTY),16);
            if (rgb < 0) rgb = faceColor(model);
            if (rgb >= 0) return rgbKey(rgb);
        } catch (RuntimeException ignored) {
            // Some custom renderers need an active render pass. Try the block's map colour.
        }
        if (stack.getItem() instanceof BlockItem block) {
            try {
                MapColor map = block.getBlock().defaultMapColor();
                if (map != null && map != MapColor.NONE) return rgbKey(map.col);
            } catch (RuntimeException ignored) {
                // A mod's map colour may also require world context.
            }
        }
        return Integer.MAX_VALUE;
    }

    private static int dyeKey(DyeColor dye) {
        // The vanilla green dye swatch is yellower than lime. Place it at green on the wheel.
        return rgbKey(dye == DyeColor.GREEN ? 0x167c16 : dye.getTextureDiffuseColor());
    }

    // Decals and other custom models can have visible faces but no particle texture.
    // Try unculled faces first, then directional faces. A denser sample catches fine lines.
    private static int faceColor(BakedModel model) {
        RandomSource random = RandomSource.create(42);
        Direction[] directions = Direction.values();
        for (int i = -1; i < directions.length; i++) {
            Direction face = i < 0 ? null : directions[i];
            random.setSeed(42);
            for (var quad : model.getQuads(null,face,random,ModelData.EMPTY,null)) {
                int rgb = sample(quad.getSprite(),64);
                if (rgb >= 0) return rgb;
            }
        }
        return -1;
    }

    /** Alpha-weighted first frame, with bounded work even for HD packs. */
    private static int sample(TextureAtlasSprite sprite, int limit) {
        if (sprite == null || MissingTextureAtlasSprite.getLocation().equals(sprite.contents().name())) return -1;
        int w = sprite.contents().width(), h = sprite.contents().height();
        if (w <= 0 || h <= 0) return -1;
        int dx = Math.ceilDiv(w, limit), dy = Math.ceilDiv(h, limit);
        int weight = 0, r = 0, g = 0, b = 0;
        for (int y = dy / 2; y < h; y += dy) {
            for (int x = dx / 2; x < w; x += dx) {
                // NativeImage#getPixelRGBA stores the red channel in the low byte.
                int pixel = sprite.getPixelRGBA(0, x, y);
                int a = ABGR32.alpha(pixel);
                weight += a;
                r += ABGR32.red(pixel) * a;
                g += ABGR32.green(pixel) * a;
                b += ABGR32.blue(pixel) * a;
            }
        }
        return weight == 0 ? -1 : (r / weight << 16) | (g / weight << 8) | b / weight;
    }

}
