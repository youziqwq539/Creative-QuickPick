package dev.creativequickpick;

import dev.creativequickpick.data.Library;
import dev.creativequickpick.search.Catalog;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;

public final class CreativeQuickPick implements ClientModInitializer {
    private static final Catalog CATALOG = new Catalog();
    private static final BrowseState STATE = new BrowseState();
    private static Library library;

    @Override
    public void onInitializeClient() {
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                Identifier.fromNamespaceAndPath("creative_quickpick", "catalog"),
                (ResourceManagerReloadListener) manager -> CATALOG.invalidate());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            CATALOG.invalidate();
            STATE.reset();
            library = null;
        });
        Catalog.warmUp();
    }

    public static Screen replaceInventory(Screen screen) {
        if (screen == null || screen.getClass() != CreativeModeInventoryScreen.class) return screen;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.hasInfiniteMaterials()) return screen;
        if (library == null) library = new Library();
        if (!library.settings.remember) STATE.reset();
        return new QuickPickScreen(mc, library, CATALOG, STATE);
    }
}
