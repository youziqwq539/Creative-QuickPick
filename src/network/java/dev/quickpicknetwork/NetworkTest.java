package dev.quickpicknetwork;

import com.mojang.logging.LogUtils;
import dev.creativequickpick.QuickPickScreen;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

@Mod(value = "quickpick_network", dist = Dist.CLIENT)
@EventBusSubscriber(modid = "quickpick_network", value = Dist.CLIENT)
public final class NetworkTest {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int PORT = Integer.getInteger("qp.port", 0);
    private static final String HOST = "127.0.0.1:" + PORT;
    private static final long DEADLINE = Util.getMillis()+215_000;
    private static Path control, images;
    private static CompletableFuture<Void> resources;
    private static long after;
    private static int frames;
    private static Phase phase = Phase.TITLE;

    private enum Phase {
        TITLE, LOADING, JOIN, READY, FIRST, PICKED, FOLD, GEAR, EQUIPPED, LEAVE,
        RECONNECT, REJOIN, RESTORE, RESTORED, SURVIVAL, SURVIVAL_OPEN, CREATIVE,
        CREATIVE_OPEN, FINISH, STOPPED
    }

    private static void next(Phase value, int delay) {
        LOG.info("[QP-NET] {}", value);
        phase = value;
        after = Util.getMillis()+delay;
        frames = 0;
    }

    private static void signal(String name) throws IOException {
        Files.writeString(control.resolve(name), "ok");
    }

    private static boolean ready(String name) {
        return Files.exists(control.resolve(name));
    }

    @SubscribeEvent
    public static void frame(RenderFrameEvent.Post event) {
        if (Util.getMillis() >= after && frames < 4) frames++;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (FMLEnvironment.production || PORT<1024 || PORT>65535 || phase==Phase.STOPPED) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (Util.getMillis()>DEADLINE) throw new AssertionError("Timeout in " + phase + " on " + mc.screen);
            if (control!=null && ready("abort")) { stop(mc); return; }
            if (mc.getOverlay()!=null || frames<2) return;
            if (mc.screen instanceof DisconnectedScreen) throw new AssertionError("Connection lost during " + phase);
            run(mc);
        } catch (Exception | AssertionError e) {
            LOG.error("[QP-NET] FAIL in {}", phase, e);
            if (control!=null) {
                try { Files.writeString(control.resolve("tester-failed"),phase+" "+e); }
                catch (IOException ignored) {}
            }
            stop(mc);
        }
    }

    private static void run(Minecraft mc) throws IOException {
        switch (phase) {
            case TITLE -> {
                if (!mc.isGameLoadFinished() || !(mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) return;
                Path dir=mc.gameDirectory.toPath().toAbsolutePath().normalize();
                if (!dir.endsWith("tester") || mc.level!=null || !mc.getUser().getName().equals("QPTester"))
                    throw new AssertionError("Not the isolated multiplayer test instance");
                control=dir.getParent().resolve("control");
                if (!Files.isDirectory(control)) throw new AssertionError("No test controller");
                images=Files.createDirectories(dir.resolve("screenshots"));
                mc.setScreen(new TitleScreen());
                mc.getLanguageManager().setSelected("zh_cn");
                resources=mc.reloadResourcePacks();
                next(Phase.LOADING,0);
            }
            case LOADING -> {
                if (!resources.isDone()) return;
                resources.join();
                check(Items.DIAMOND_PICKAXE.getDescription().getString().equals("钻石镐"),"Loaded Chinese resource names");
                connect(mc);
                next(Phase.JOIN,350);
            }
            case JOIN, REJOIN -> {
                if (mc.player==null || mc.level==null || mc.gameMode==null || mc.getConnection()==null ||
                        (mc.screen!=null && !(mc.screen instanceof PauseScreen))) return;
                check(mc.getSingleplayerServer()==null && !mc.getConnection().getConnection().isMemoryConnection()
                        && mc.getCurrentServer()!=null && HOST.equals(mc.getCurrentServer().ip),"Dedicated TCP connection to loopback");
                check(mc.gameMode.hasInfiniteItems() && !mc.player.hasPermissions(2),"Creative without operator permissions");
                if (phase==Phase.JOIN) {
                    signal("tester-ready");
                    next(Phase.READY,100);
                } else {
                    check(hasPeer(mc),"Observer still online after rejoin");
                    open(mc);
                    next(Phase.RESTORE,550);
                }
            }
            case READY -> {
                if (!ready("start") || !hasPeer(mc)) return;
                check(hasPeer(mc),"Both players online");
                open(mc);
                next(Phase.FIRST,550);
            }
            case FIRST -> {
                capture(mc,"01-joined");
                InventoryChecks.first(mc,picker(mc));
                signal("first-done");
                next(Phase.PICKED,550);
            }
            case PICKED -> {
                if (!ready("first-ok")) return;
                capture(mc,"02-category");
                InventoryChecks.second(mc,picker(mc));
                next(Phase.FOLD,650);
            }
            case FOLD -> {
                capture(mc,"03-folded");
                InventoryChecks.folded(mc,picker(mc));
                next(Phase.GEAR,550);
            }
            case GEAR -> {
                capture(mc,"04-before-rejoin");
                signal("equipped");
                next(Phase.EQUIPPED,150);
            }
            case EQUIPPED -> {
                if (!ready("reconnect")) return;
                picker(mc).onClose();
                next(Phase.LEAVE,250);
            }
            case LEAVE -> {
                mc.level.disconnect();
                mc.disconnect();
                mc.setScreen(new TitleScreen());
                next(Phase.RECONNECT,1700);
            }
            case RECONNECT -> {
                check(mc.level==null && mc.player==null,"Client fully disconnected");
                connect(mc);
                next(Phase.REJOIN,650);
            }
            case RESTORE -> {
                InventoryChecks.rejoined(mc,picker(mc));
                next(Phase.RESTORED,550);
            }
            case RESTORED -> {
                capture(mc,"05-rejoined");
                signal("rejoined");
                next(Phase.SURVIVAL,100);
            }
            case SURVIVAL -> {
                if (mc.gameMode.hasInfiniteItems() || !(mc.screen instanceof InventoryScreen)) return;
                check(mc.screen.getClass()==InventoryScreen.class,"Server survival mode closed the picker");
                mc.screen.onClose();
                mc.setScreen(new InventoryScreen(mc.player));
                next(Phase.SURVIVAL_OPEN,550);
            }
            case SURVIVAL_OPEN -> {
                check(!mc.gameMode.hasInfiniteItems() && mc.screen!=null && mc.screen.getClass()==InventoryScreen.class,
                        "Reopening in survival keeps vanilla inventory");
                capture(mc,"06-survival");
                signal("survival-ok");
                next(Phase.CREATIVE,100);
            }
            case CREATIVE -> {
                if (!mc.gameMode.hasInfiniteItems()) return;
                if (mc.screen!=null) mc.screen.onClose();
                open(mc);
                next(Phase.CREATIVE_OPEN,500);
            }
            case CREATIVE_OPEN -> {
                check(picker(mc)!=null && hasPeer(mc),"QuickPick restored after creative mode returned");
                capture(mc,"07-creative");
                LOG.info("[QP-NET] All client checks passed");
                signal("tester-ok");
                next(Phase.FINISH,0);
            }
            case FINISH -> { if (ready("finish")) stop(mc); }
            case STOPPED -> {}
        }
    }

    private static boolean hasPeer(Minecraft mc) {
        return mc.getConnection().getOnlinePlayers().stream().anyMatch(p -> p.getProfile().getName().equals("QPObserver"));
    }

    private static void connect(Minecraft mc) {
        ServerData data=new ServerData("QuickPick local test",HOST,ServerData.Type.OTHER);
        ConnectScreen.startConnecting(new TitleScreen(),mc,ServerAddress.parseString(HOST),data,false,null);
    }

    private static void open(Minecraft mc) {
        mc.getToasts().clear();
        mc.setScreen(new InventoryScreen(mc.player));
        mc.getWindow().setGuiScale(2);
        picker(mc).resize(mc,mc.getWindow().getGuiScaledWidth(),mc.getWindow().getGuiScaledHeight());
        check(mc.screen.width==640 && mc.screen.height==360,"Creative QuickPick opened at 640x360");
    }

    private static QuickPickScreen picker(Minecraft mc) {
        if (mc.screen instanceof QuickPickScreen screen) return screen;
        throw new AssertionError("Expected QuickPick, found "+mc.screen);
    }

    private static void capture(Minecraft mc,String name) throws IOException {
        try (var image=Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(images.resolve(name+".png"));
        }
    }

    private static void check(boolean ok,String label) {
        if (!ok) throw new AssertionError(label);
        LOG.info("[QP-NET] OK {}",label);
    }

    private static void stop(Minecraft mc) {
        phase=Phase.STOPPED;
        if (mc.level!=null) {
            mc.level.disconnect();
            mc.disconnect();
        }
        mc.stop();
    }
}
