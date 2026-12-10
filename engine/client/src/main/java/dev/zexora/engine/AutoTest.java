package dev.zexora.engine;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Element;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.world.CreateWorldScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * CI helper, active only when ZEXORA_AUTOTEST=1.
 * Instead of guessing mouse coordinates it presses the real menu buttons by their
 * translated labels: "Singleplayer" on the title screen, then "Create New World".
 */
public final class AutoTest {
    private static final Logger LOG = LoggerFactory.getLogger("ZexoraEngine");
    private static final boolean ON = "1".equals(System.getenv("ZEXORA_AUTOTEST"));
    private static final long WAIT_MS = 4000;
    private static final boolean BENCH = "1".equals(System.getenv("ZEXORA_BENCH"));
    private static final boolean PREPARE = "1".equals(System.getenv("ZEXORA_BENCH_PREPARE"));
    private static final String BENCH_LABEL = System.getenv("ZEXORA_BENCH_LABEL") == null ? "bench" : System.getenv("ZEXORA_BENCH_LABEL");

    private static Screen current;
    private static long shownAt;
    private static boolean pressed;
    private static boolean reportedMissing;
    private static long pressedAt;
    private static int attempts;

    private AutoTest() {}

    /**
     * Once per second asks the game thread to run the button presser (so it does not depend on
     * a mixin firing) and every 10 s writes what the game is doing, plus the render thread's stack
     * every 30 s, so a stuck start-up can be diagnosed from the CI log alone.
     */
    public static void startWatchdog() {
        if (!ON) return;
        Thread thread = new Thread(() -> {
            int seconds = 0;
            int worldSince = -1;
            boolean benchStarted = false;
            // AutoTest screenshot readiness: no loading screen and nearby chunks loaded for 30 s.
            boolean readyLogged = false;
            int readySince = -1;
            // The comparison picture is taken by the game itself, 5 s after the world is ready.
            int shotAt = -1;
            boolean shotDone = false;
            // Alpha3WorldTest teleports the player to its test area and switches to spectator, so the camera is
            // placed again after those checks, then the picture is taken 5 s later.
            int placeAt = -1;
            boolean placedAgain = false;
            while (true) {
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                seconds++;
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc == null) continue;
                mc.execute(() -> { if (mc.currentScreen != null) onScreen(mc.currentScreen); });
                // Benchmark mode: once in the world, let chunks load for 30 s, then run the FPS test.
                if (BENCH && !benchStarted && mc.world != null && mc.player != null) {
                    if (worldSince < 0) worldSince = seconds;
                    else if (seconds - worldSince >= 30) {
                        benchStarted = true;
                        LOG.info("Zexora Benchmark: starting label={}", BENCH_LABEL);
                        mc.execute(() -> {
                            if (PREPARE) {
                                // The reference world keeps its natural generated terrain; the benchmark stands on its surface.
                                LOG.info("Zexora Benchmark: saving reference world");
                                mc.scheduleStop();
                            } else Benchmark.start(mc, BENCH_LABEL);
                        });
                    }
                }
                if (!BENCH && !readyLogged && mc.world != null && mc.player != null
                        && mc.currentScreen == null && mc.getOverlay() == null) {
                    if (readySince < 0) {
                        readySince = seconds;
                        mc.execute(() -> placeForComparison(mc));
                    } else if (seconds - readySince >= 30) {
                        var at = mc.player.getBlockPos();
                        boolean near = true;
                        for (int dx = -2; dx <= 2; dx++)
                            for (int dz = -2; dz <= 2; dz++)
                                near &= mc.world.getChunkManager().isChunkLoaded((at.getX() >> 4) + dx, (at.getZ() >> 4) + dz);
                        if (near) {
                            readyLogged = true;
                            placeAt = seconds + 3;
                            shotAt = seconds + 8;
                            LOG.info("Zexora AutoTest: world ready");
                        }
                    }
                } else if (!BENCH) {
                    readySince = -1;
                }
                if (placeAt > 0 && !placedAgain && seconds >= placeAt && mc.world != null && mc.currentScreen == null) {
                    placedAgain = true;
                    mc.execute(() -> placeForComparison(mc));
                }
                if (shotAt > 0 && !shotDone && seconds >= shotAt && mc.world != null && mc.currentScreen == null) {
                    shotDone = true;
                    mc.execute(() -> saveComparisonShot(mc));
                }
                if (seconds % 10 != 0) continue;
                Screen screen = mc.currentScreen;
                LOG.info("Zexora AutoTest: t={}s screen={} overlay={} world={} fps={}", seconds,
                        screen == null ? "none" : screen.getClass().getSimpleName(),
                        mc.getOverlay() == null ? "none" : mc.getOverlay().getClass().getSimpleName(),
                        mc.world != null, mc.getCurrentFps());
                if (seconds % 30 == 0) {
                    for (var entry : Thread.getAllStackTraces().entrySet()) {
                        if (!entry.getKey().getName().equals("Render thread")) continue;
                        StringBuilder trace = new StringBuilder();
                        StackTraceElement[] frames = entry.getValue();
                        for (int i = 0; i < Math.min(14, frames.length); i++) trace.append("\n    ").append(frames[i]);
                        LOG.info("Zexora AutoTest: render thread at{}", trace);
                    }
                }
            }
        }, "zexora-autotest-watchdog");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Same camera in every AutoTest row, so the screenshots can be compared: a fixed column (the same one the
     * benchmark uses), looking along yaw 0 and pitch 0, with the HUD hidden so only terrain is compared.
     */
    private static void placeForComparison(MinecraftClient client) {
        if (client.player == null || client.getServer() == null) return;
        var server = client.getServer();
        var uuid = client.player.getUuid();
        var surface = new double[1];
        server.submit(() -> {
            var player = server.getPlayerManager().getPlayer(uuid);
            if (player == null) throw new IllegalStateException("AutoTest player missing");
            surface[0] = player.getServerWorld().getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, -10, 5);
            // The teleport packet carries the server's rotation, so set it here, or the client keeps the old view.
            player.setYaw(0f);
            player.setPitch(0f);
            // Survival, as in the vanilla row: the Alpha3 checks leave the player in spectator mode.
            player.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
            player.requestTeleport(-9.5, surface[0], 5.5);
        }).join();
        client.player.setPosition(-9.5, surface[0], 5.5);
        client.player.setVelocity(0, 0, 0);
        client.player.setYaw(0f);
        client.player.setPitch(0f);
        client.options.hudHidden = true;
        LOG.info("Zexora AutoTest: camera fixed at -9.5,{},5.5 yaw=0 pitch=0 hud=hidden", surface[0]);
    }

    /**
     * Writes the game's own framebuffer to ZEXORA_SHOT_PATH. No window chrome, no X capture timing. The log line
     * records the camera and HUD state, so a picture mismatch can be explained from the log.
     */
    private static void saveComparisonShot(MinecraftClient client) {
        String path = System.getenv("ZEXORA_SHOT_PATH");
        if (path == null || path.isEmpty() || client.player == null) return;
        LOG.info("Zexora AutoTest: camera at shot pos={},{},{} yaw={} pitch={} hud={}",
                client.player.getX(), client.player.getY(), client.player.getZ(),
                client.player.getYaw(), client.player.getPitch(), client.options.hudHidden);
        try (var image = net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            image.writeTo(java.nio.file.Path.of(path));
            LOG.info("Zexora AutoTest: comparison shot saved {}x{}", image.getWidth(), image.getHeight());
        } catch (java.io.IOException e) {
            LOG.warn("Zexora AutoTest: comparison shot failed", e);
        }
    }

    /** Called every frame a screen is rendered. */
    public static void onScreen(Screen screen) {
        if (!ON) return;
        // The title screen also renders helper screens (e.g. Realms notifications) every frame;
        // only the screen that is actually open counts, otherwise the wait timer keeps resetting.
        if (screen != MinecraftClient.getInstance().currentScreen) return;
        if (screen != current) {
            current = screen;
            shownAt = System.currentTimeMillis();
            pressed = false;
            reportedMissing = false;
            attempts = 0;
        }
        // A press that did nothing is retried every 10 s, up to 5 times.
        if (pressed && attempts < 5 && System.currentTimeMillis() - pressedAt > 10000 && !(screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) pressed = false;
        if (pressed || System.currentTimeMillis() - shownAt < WAIT_MS) return;

        // First-launch accessibility screen: leave it for the title screen.
        if (screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen")) {
            pressed = true;
            LOG.info("Zexora AutoTest: leaving the first-launch accessibility screen");
            MinecraftClient.getInstance().setScreen(new TitleScreen());
            return;
        }

        if (screen instanceof CreateWorldScreen create) {
            create.getWorldCreator().setSeed("20261208");
        }
        String key;
        if (screen instanceof TitleScreen) key = "menu.singleplayer";
        else if (screen instanceof CreateWorldScreen) key = "selectWorld.create";
        else return;

        String label = Text.translatable(key).getString();
        List<String> seen = new ArrayList<>();
        for (Element element : screen.children()) {
            if (!(element instanceof ButtonWidget button)) continue;
            String text = button.getMessage().getString();
            seen.add(text);
            if (button.active && text.equals(label)) {
                pressed = true;
                pressedAt = System.currentTimeMillis();
                attempts++;
                LOG.info("Zexora AutoTest: pressing '{}' on {} (attempt {}); buttons {}", label, screen.getClass().getSimpleName(), attempts, seen);
                button.onPress();
                return;
            }
        }
        if (!reportedMissing) {
            reportedMissing = true;
            LOG.warn("Zexora AutoTest: button '{}' not found on {}; buttons: {}", label, screen.getClass().getSimpleName(), seen);
        }
    }
}
