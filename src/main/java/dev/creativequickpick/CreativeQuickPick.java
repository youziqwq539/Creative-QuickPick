package dev.creativequickpick;

import dev.creativequickpick.data.Library;
import dev.creativequickpick.search.Catalog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = "creative_quickpick", dist = Dist.CLIENT)
public final class CreativeQuickPick {
    private final Catalog catalog = new Catalog();
    private final BrowseState state = new BrowseState();
    private Library library;

    public CreativeQuickPick(IEventBus bus) {
        bus.addListener(this::registerReload);
        NeoForge.EVENT_BUS.addListener(this::opening);
        NeoForge.EVENT_BUS.addListener(this::logout);
        Catalog.warmUp();
    }

    private void registerReload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) manager -> catalog.invalidate());
    }

    private void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        catalog.invalidate();
        state.reset();
        library = null;
    }

    private void opening(ScreenEvent.Opening event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getNewScreen() == null || event.getNewScreen().getClass() != CreativeModeInventoryScreen.class
                || mc.player == null || mc.gameMode == null || !mc.gameMode.hasInfiniteItems()) return;
        if (library == null) library = new Library();
        if (!library.settings.remember) state.reset();
        event.setNewScreen(new QuickPickScreen(mc, library, catalog, state));
    }
}
