package dev.quickpickpeer;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.Util;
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
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.slf4j.Logger;

/** Development-only loopback peer with no dependency on the mod under test. */
@Mod(value = "quickpick_peer", dist = Dist.CLIENT)
@EventBusSubscriber(modid = "quickpick_peer", value = Dist.CLIENT)
public final class Peer {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int PORT = Integer.getInteger("qp.port", 0);
    private static final String HOST = "127.0.0.1";
    private static final long DEADLINE = Util.getMillis() + 210_000;
    private static Path control;
    private static boolean ready, sawTester, sawPickaxe, finished;
    private static int frames, emptyChecks;

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Post event) {
        if (!finished && !FMLEnvironment.production) frames++;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (finished || FMLEnvironment.production) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (PORT <= 0 || PORT > 65535 || !"QPObserver".equals(mc.getUser().getName())
                    || ModList.get().isLoaded("creative_quickpick")) {
                finished = true;
                LOG.error("[QP-PEER] Refusing unexpected instance, username, mod list or port");
                return;
            }
            if (Util.getMillis() > DEADLINE) throw new IllegalStateException("Timed out on " + mc.screen);
            if (control == null) {
                if (!mc.isGameLoadFinished() || mc.getOverlay() != null) return;
                if (!(mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) return;
                if (mc.level != null || mc.getConnection() != null) return;
                control = mc.gameDirectory.toPath().toAbsolutePath().normalize().getParent().resolve("control");
                Files.createDirectories(control);
                LOG.info("[QP-PEER] Connecting to {}:{} without Creative QuickPick", HOST, PORT);
                var data = new ServerData("Local multiplayer test", HOST + ":" + PORT, ServerData.Type.OTHER);
                ConnectScreen.startConnecting(new TitleScreen(), mc, new ServerAddress(HOST, PORT), data, false, null);
                return;
            }
            if (mc.screen instanceof DisconnectedScreen disconnected) {
                throw new IllegalStateException(disconnected.getNarrationMessage().getString());
            }
            if (mc.player != null && mc.level != null && mc.gameMode != null && mc.getConnection() != null) {
                if (!mc.player.getInventory().isEmpty() || !mc.player.inventoryMenu.getCarried().isEmpty()) {
                    throw new IllegalStateException("Unexpected observer inventory contents");
                }
                emptyChecks++;
                if (mc.screen instanceof PauseScreen) mc.setScreen(null);
                if (!ready && mc.getOverlay() == null && mc.screen == null) {
                    if (!mc.gameMode.hasInfiniteItems()) return;
                    mc.setScreen(new InventoryScreen(mc.player));
                    if (mc.screen == null || mc.screen.getClass() != CreativeModeInventoryScreen.class) {
                        throw new IllegalStateException("Wrong inventory " + mc.screen);
                    }
                    mc.screen.onClose();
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
        var other = mc.level.getPlayerByUUID(tester.getProfile().getId());
        if (other == null || other == mc.player) return;
        mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, other.position().add(0, 1, 0));
        mc.getToasts().clear();
        if (!other.getMainHandItem().is(Items.DIAMOND_PICKAXE)) {
            frames = 0;
            return;
        }
        if (frames < 3 || mc.screen != null || mc.getOverlay() != null) return;
        Path file = Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots")).resolve("peer.png");
        try (var snapshot = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            snapshot.writeToFile(file);
        }
        sawPickaxe = true;
        LOG.info("[QP-PEER] OK QPTester holds minecraft:diamond_pickaxe, distance {}, screenshot {}",
                mc.player.distanceTo(other), file);
        Files.writeString(control.resolve("peer-saw-pickaxe"), "minecraft:diamond_pickaxe");
    }

    private static void stop(Minecraft mc) {
        finished = true;
        try {
            if (mc.level != null) {
                mc.level.disconnect();
                mc.disconnect();
            }
        } finally {
            mc.stop();
        }
    }
}
