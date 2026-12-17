package dev.creativequickpick.search;

import net.fabricmc.fabric.api.tag.convention.v2.ConventionalItemTags;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.ARGB;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.MapColor;

import java.util.function.Predicate;

import static dev.creativequickpick.search.ColorOrder.rgbKey;

/** Client-thread colour estimates. The catalogue caches keys for the lifetime of the resources. */
final class ItemColors {
    private ItemColors() {}

    static int key(ItemStack stack) {
        if (stack.isEmpty()) return Integer.MAX_VALUE;
        var dyed = stack.get(DataComponents.DYED_COLOR);
        if (dyed != null) return rgbKey(dyed.rgb());

        // Vanilla servers need not supply Fabric's common dye tags. Use the registry
        // path as a fallback so e.g. red wool and red terracotta stay together there too.
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        Predicate<String> registered = path -> BuiltInRegistries.ITEM.containsKey(id.withPath(path));
        DyeColor named = null;
        for (DyeColor dye : DyeColor.values()) {
            if (stack.is(ConventionalItemTags.COLOR_DYED.pick(dye)) || stack.is(ConventionalItemTags.COLOR_DYES.pick(dye))) return dyeKey(dye);
            if (ColorOrder.dyeVariant(id.getPath(), dye.getName(), registered)) named = dye;
        }
        if (named != null) return dyeKey(named);

        Minecraft mc = Minecraft.getInstance();
        try {
            var model = new ItemStackRenderState();
            mc.getItemModelResolver().updateForTopItem(model, stack, ItemDisplayContext.GUI, mc.level, mc.player, 0);
            for (int i = 0; i < model.activeLayerCount; i++) {
                for (int tint : model.layers[i].tintLayers()) {
                    if (tint != -1 && ARGB.alpha(tint) != 0) return rgbKey(tint);
                }
            }
            var particle = model.pickParticleMaterial(RandomSource.create(42));
            int rgb = particle != null ? sample(particle.sprite(), 16) : -1;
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
    private static int faceColor(ItemStackRenderState model) {
        for (int i = 0; i < model.activeLayerCount; i++) {
            for (var quad : model.layers[i].quads.all()) {
                int rgb = sample(quad.materialInfo().sprite(), 64);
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
        var image = sprite.contents().originalImage;
        int frame = sprite.contents().isAnimated() ? sprite.contents().getUniqueFrames().getInt(0) : 0;
        int columns = image.getWidth() / w;
        int left = frame % columns * w, top = frame / columns * h;
        int dx = Math.ceilDiv(w, limit), dy = Math.ceilDiv(h, limit);
        int weight = 0, r = 0, g = 0, b = 0;
        for (int y = dy / 2; y < h; y += dy) {
            for (int x = dx / 2; x < w; x += dx) {
                int pixel = image.getPixel(left + x, top + y);
                int a = ARGB.alpha(pixel);
                weight += a;
                r += ARGB.red(pixel) * a;
                g += ARGB.green(pixel) * a;
                b += ARGB.blue(pixel) * a;
            }
        }
        return weight == 0 ? -1 : (r / weight << 16) | (g / weight << 8) | b / weight;
    }

}
