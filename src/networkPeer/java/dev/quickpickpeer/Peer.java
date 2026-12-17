package dev.quickpickpeer;

import com.mojang.logging.LogUtils;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.util.Util;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Development-only loopback peer with no dependency on the mod under test. */
public final class Peer implements ClientModInitializer {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int PORT = Integer.getInteger("qp.port", 0);
    private static final String HOST = "127.0.0.1";
    private static final long DEADLINE = Util.getMillis() + 210_000;
    private static Path control;
    private static boolean ready, sawTester, sawPickaxe, finished;
    private static int frames, emptyChecks;

    @Override
    public void onInitializeClient() {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment()) return;
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) ->
                ScreenEvents.afterExtract(screen).register((s, graphics, x, y, delta) -> frame()));
        LevelExtractionEvents.END_EXTRACTION.register(context -> {
            if (Minecraft.getInstance().gui.screen() == null) frame();
        });
        ClientTickEvents.END_CLIENT_TICK.register(Peer::tick);
    }

    private static void frame() {
        if (!finished) frames++;
    }

    private static void tick(Minecraft mc) {
        if (finished) return;
        try {
            if (PORT <= 0 || PORT > 65535 || !"QPObserver".equals(mc.getUser().getName())
                    || FabricLoader.getInstance().isModLoaded("creative_quickpick")) {
                finished = true;
                LOG.error("[QP-PEER] Refusing unexpected instance, username, mod list or port");
                return;
            }
            if (Util.getMillis() > DEADLINE) throw new IllegalStateException("Timed out on " + mc.gui.screen());
            if (control == null) {
                if (!mc.isGameLoadFinished() || mc.gui.overlay() != null) return;
                if (!(mc.gui.screen() instanceof TitleScreen || mc.gui.screen() instanceof AccessibilityOnboardingScreen)) return;
                if (mc.level != null || mc.getConnection() != null) return;
                control = mc.gameDirectory.toPath().toAbsolutePath().normalize().getParent().resolve("control");
                Files.createDirectories(control);
                LOG.info("[QP-PEER] Connecting to {}:{} without Creative QuickPick", HOST, PORT);
                var data = new ServerData("Local multiplayer test", HOST + ":" + PORT, ServerData.Type.OTHER);
                ConnectScreen.startConnecting(new TitleScreen(), mc, new ServerAddress(HOST, PORT), data, false, null);
                return;
            }
            if (mc.gui.screen() instanceof DisconnectedScreen disconnected) {
                throw new IllegalStateException(disconnected.getNarrationMessage().getString());
            }
            if (mc.player != null && mc.level != null && mc.gameMode != null && mc.getConnection() != null) {
                if (!mc.player.getInventory().isEmpty() || !mc.player.inventoryMenu.getCarried().isEmpty()) {
                    throw new IllegalStateException("Unexpected observer inventory contents");
                }
                emptyChecks++;
                if (mc.gui.screen() instanceof PauseScreen) mc.gui.setScreen(null);
                if (!ready && mc.gui.overlay() == null && mc.gui.screen() == null) {
                    if (!mc.player.hasInfiniteMaterials()) return;
                    mc.gui.setScreen(new InventoryScreen(mc.player));
                    if (mc.gui.screen() == null || mc.gui.screen().getClass() != CreativeModeInventoryScreen.class) {
                        throw new IllegalStateException("Wrong inventory " + mc.gui.screen());
                    }
                    mc.gui.screen().onClose();
                    LOG.info("[QP-PEER] OK Vanilla CreativeModeInventoryScreen on QPObserver");
                    ready = true;
                    Files.writeString(control.resolve("peer-ready"), "QPObserver");
                }
                if (ready && !sawPickaxe) observe(mc);
            }
            if (Files.exists(control.resolve("finish"))) {
                if (!ready || !sawTester || !sawPickaxe) throw new IllegalStateException("Missing peer evidence");
                LOG.info("[QP-PEER] OK Observer inventory remained empty through {} ticks", emptyChecks);
                LOG.info("[QP-PEER] Finished with 0 failure(s)");
                stop(mc);
            }
        } catch (Exception e) {
            LOG.error("[QP-PEER] FAIL Observer check", e);
            stop(mc);
        }
    }

    private static void observe(Minecraft mc) throws IOException {
        var tester = mc.getConnection().getPlayerInfo("QPTester");
        if (tester == null) return;
        if (!sawTester) {
            sawTester = true;
            LOG.info("[QP-PEER] OK QPTester present in server player list");
        }
        var other = mc.level.getPlayerByUUID(tester.getProfile().id());
        if (other == null || other == mc.player) return;
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, other.position().add(0, 1, 0));
        mc.gui.toastManager().clear();
        if (!other.getMainHandItem().is(Items.DIAMOND_PICKAXE)) {
            frames = 0;
            return;
        }
        if (frames < 3 || mc.gui.screen() != null || mc.gui.overlay() != null) return;
        Path file = Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots")).resolve("peer.png");
        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(file);
            } catch (IOException error) {
                throw new java.io.UncheckedIOException(error);
            }
        });
        sawPickaxe = true;
        LOG.info("[QP-PEER] OK QPTester holds minecraft:diamond_pickaxe, distance {}, screenshot {}",
                mc.player.distanceTo(other), file);
        Files.writeString(control.resolve("peer-saw-pickaxe"), "minecraft:diamond_pickaxe");
    }

    private static void stop(Minecraft mc) {
        finished = true;
        try {
            if (mc.level != null) {
                mc.disconnectFromWorld(net.minecraft.network.chat.CommonComponents.GUI_DISCONNECT);
            }
        } finally {
            mc.stop();
        }
    }
}
