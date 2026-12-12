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
            // Comparison scenes: each is placed, then photographed 4 s later. Alpha3WorldTest teleports the player
            // away and switches to spectator, so the placement happens after the world is ready.
            int scene = 0;
            int phaseAt = -1;
            boolean scenePlaced = false;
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
                        mc.execute(() -> placeForComparison(mc, 0));
                    } else if (seconds - readySince >= 30) {
                        var at = mc.player.getBlockPos();
                        boolean near = true;
                        for (int dx = -2; dx <= 2; dx++)
                            for (int dz = -2; dz <= 2; dz++)
                                near &= mc.world.getChunkManager().isChunkLoaded((at.getX() >> 4) + dx, (at.getZ() >> 4) + dz);
                        if (near) {
                            readyLogged = true;
                            phaseAt = seconds + 3;
                            LOG.info("Zexora AutoTest: world ready");
                        }
                    }
                } else if (!BENCH) {
                    readySince = -1;
                }
                if (readyLogged && scene < SCENES.length && seconds >= phaseAt && mc.world != null && mc.currentScreen == null) {
                    final int s = scene;
                    if (!scenePlaced) {
                        scenePlaced = true;
                        settleReset();
                        mc.execute(() -> placeForComparison(mc, s));
                        phaseAt = seconds + 4;
                    } else if (!settled(mc) && settleWaited < SETTLE_MAX_SECONDS) {
                        // Wait until the native sections and the terrain stop changing; a shot taken mid-build differs by chance.
                        phaseAt = seconds + 1;
                    } else {
                        if (settleStableSecs < SETTLE_STABLE_SECONDS)
                            LOG.warn("Zexora AutoTest: scene {} not settled after {} s, shooting anyway", s, settleWaited);
                        else
                            LOG.info("Zexora AutoTest: scene {} settled after {} s, native sections={}", s, settleWaited, WorldMeshPreview.activeSections());
                        scenePlaced = false;
                        mc.execute(() -> saveComparisonShot(mc, s));
                        scene++;
                        phaseAt = seconds + 2;
                    }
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
     * Comparison scenes, identical in every AutoTest row: x, z, yaw, pitch. They lie inside the chunks loaded
     * around the spawn. Scene 0 is the original view; scene 1 stands at a chunk corner looking up; scene 2 looks
     * down at the ground.
     */
    static final double[][] SCENES = {
            {-9.5, 5.5, 0, 0},
            {15.5, 15.5, 90, 10},
            {-20.5, -10.5, 270, -30},
            // Scene 3 is not fixed: it looks at the first leaves block found in the loaded area (see placeForComparison).
            {0, 0, 180, -15},
            // Scene 4 is a showcase: one block of each partial, cutout and glass type on a stone platform in the air.
            {6.5, 0.5, 0, 40},
            // Scene 5 is the fluid showcase (see buildFluidShowcase): looks down from the north edge at the pools.
            {10.5, 14.5, 170, -40},
            // Scene 6 is a close-up of the waterfall ledge (x 14..15, y base+5) from the west, at the same height.
            {17.5, 7.5, 90, -15},
    };
    static final int LEAVES_SCENE = 3;
    static final int SHOWCASE_SCENE = 4;
    static final int FLUID_SCENE = 5;
    static final int FLUID_CLOSEUP_SCENE = 6;
    /**
     * Fluid showcase on a stone platform at y = base (built fresh by every row): still water and lava pools with
     * stone rims, a glass wall across the water, a submerged block, a waterfall off a ledge, and water on the chunk
     * border at x = 16. Water and lava are placed as sources; the world makes the flow.
     */
    private static void buildFluidShowcase(net.minecraft.server.world.ServerWorld world, int base) {
        var air = net.minecraft.block.Blocks.AIR.getDefaultState();
        var stone = net.minecraft.block.Blocks.STONE.getDefaultState();
        var water = net.minecraft.block.Blocks.WATER.getDefaultState();
        var lava = net.minecraft.block.Blocks.LAVA.getDefaultState();
        var glass = net.minecraft.block.Blocks.GLASS.getDefaultState();
        var cobble = net.minecraft.block.Blocks.COBBLESTONE.getDefaultState();
        for (int x = 0; x <= 19; x++)
            for (int z = 0; z <= 15; z++) {
                world.setBlockState(new net.minecraft.util.math.BlockPos(x, base, z), stone, 3);
                for (int y = base + 1; y <= base + 10; y++)
                    world.setBlockState(new net.minecraft.util.math.BlockPos(x, y, z), air, 3);
            }
        // Water pool x 1..6, z 1..6: stone floor at base+1, rim walls up to base+2, water source at base+2.
        for (int x = 0; x <= 7; x++)
            for (int z = 0; z <= 7; z++) {
                boolean rim = x == 0 || x == 7 || z == 0 || z == 7;
                var at = new net.minecraft.util.math.BlockPos(x, base + 1, z);
                world.setBlockState(at, stone, 3);
                if (rim) world.setBlockState(new net.minecraft.util.math.BlockPos(x, base + 2, z), stone, 3);
                else world.setBlockState(new net.minecraft.util.math.BlockPos(x, base + 2, z), water, 3);
            }
        world.setBlockState(new net.minecraft.util.math.BlockPos(4, base + 2, 4), cobble, 3); // submerged block
        for (int z = 1; z <= 6; z++) // glass wall across the water
            world.setBlockState(new net.minecraft.util.math.BlockPos(3, base + 2, z), glass, 3);
        // Lava pool x 9..13, z 1..5: same layout as the water pool.
        for (int x = 8; x <= 14; x++)
            for (int z = 0; z <= 6; z++) {
                boolean rim = x == 8 || x == 14 || z == 0 || z == 6;
                world.setBlockState(new net.minecraft.util.math.BlockPos(x, base + 1, z), stone, 3);
                world.setBlockState(new net.minecraft.util.math.BlockPos(x, base + 2, z), rim ? stone : lava, 3);
            }
        // Waterfall: a stone ledge at y = base+5 with a water source on top; the water falls off the edge.
        for (int x = 14; x <= 15; x++)
            for (int z = 6; z <= 9; z++)
                world.setBlockState(new net.minecraft.util.math.BlockPos(x, base + 5, z), stone, 3);
        world.setBlockState(new net.minecraft.util.math.BlockPos(14, base + 6, 7), water, 3);
        // Water across the chunk border at x = 16.
        world.setBlockState(new net.minecraft.util.math.BlockPos(16, base + 2, 13), water, 3);
        LOG.info("Zexora AutoTest: fluid showcase built at y={}", base + 1);
    }
    /** Builds the showcase platform in clear air above the terrain: stone at base, one block per type at base + 1. */
    private static void buildShowcase(net.minecraft.server.world.ServerWorld world, int base) {
        var air = net.minecraft.block.Blocks.AIR.getDefaultState();
        for (int x = 0; x <= 13; x++)
            for (int z = 0; z <= 11; z++) {
                world.setBlockState(new net.minecraft.util.math.BlockPos(x, base, z),
                        net.minecraft.block.Blocks.STONE.getDefaultState(), 3);
                for (int y = base + 1; y <= base + 4; y++)
                    world.setBlockState(new net.minecraft.util.math.BlockPos(x, y, z), air, 3);
            }
        var layers = net.minecraft.state.property.Properties.LAYERS;
        var slabType = net.minecraft.state.property.Properties.SLAB_TYPE;
        var persistent = net.minecraft.state.property.Properties.PERSISTENT;
        Object[][] items = {
                {1, 2, net.minecraft.block.Blocks.OAK_STAIRS.getDefaultState()},
                {3, 2, net.minecraft.block.Blocks.STONE_SLAB.getDefaultState()},
                {5, 2, net.minecraft.block.Blocks.SNOW.getDefaultState().with(layers, 4)},
                {7, 2, net.minecraft.block.Blocks.OAK_FENCE.getDefaultState()},
                {9, 2, net.minecraft.block.Blocks.OAK_LEAVES.getDefaultState().with(persistent, true)},
                {11, 2, net.minecraft.block.Blocks.GLASS.getDefaultState()},
                {1, 5, net.minecraft.block.Blocks.GRASS_BLOCK.getDefaultState()},
                {3, 5, net.minecraft.block.Blocks.SHORT_GRASS.getDefaultState()},
                {5, 5, net.minecraft.block.Blocks.DANDELION.getDefaultState()},
                {7, 5, net.minecraft.block.Blocks.STONE_BRICK_SLAB.getDefaultState().with(slabType, net.minecraft.block.enums.SlabType.TOP)},
                {9, 5, net.minecraft.block.Blocks.SNOW.getDefaultState().with(layers, 8)},
                {11, 5, net.minecraft.block.Blocks.ICE.getDefaultState()},
                {1, 8, net.minecraft.block.Blocks.STONE_STAIRS.getDefaultState()},
                {3, 8, net.minecraft.block.Blocks.OAK_LEAVES.getDefaultState().with(persistent, true)},
                {5, 8, net.minecraft.block.Blocks.WATER.getDefaultState()},
                {7, 8, net.minecraft.block.Blocks.LAVA.getDefaultState()},
                {9, 8, net.minecraft.block.Blocks.COBBLESTONE_WALL.getDefaultState()},
        };
        // A slope-like row: dirt with snow layers 1..8 on top, as on the real hills.
        for (int x = 1; x <= 8; x++) {
            world.setBlockState(new net.minecraft.util.math.BlockPos(x, base + 1, 11),
                    net.minecraft.block.Blocks.DIRT.getDefaultState(), 3);
            world.setBlockState(new net.minecraft.util.math.BlockPos(x, base + 2, 11),
                    net.minecraft.block.Blocks.SNOW.getDefaultState().with(layers, x), 3);
        }
        for (Object[] item : items) {
            world.setBlockState(new net.minecraft.util.math.BlockPos((int) item[0], base + 1, (int) item[1]),
                    (net.minecraft.block.BlockState) item[2], 3);
        }
        LOG.info("Zexora AutoTest: showcase built at y={} with {} blocks", base + 1, items.length);
    }

    /** Places the player for one comparison scene: the ground of its column, fixed rotation, survival, no HUD. */
    private static void placeForComparison(MinecraftClient client, int scene) {
        if (client.player == null || client.getServer() == null) return;
        var server = client.getServer();
        var uuid = client.player.getUuid();
        var surface = new double[1];
        var target = SCENES[scene].clone();
        server.submit(() -> {
            var player = server.getPlayerManager().getPlayer(uuid);
            if (player == null) throw new IllegalStateException("AutoTest player missing");
            var world = player.getServerWorld();
            if (scene == LEAVES_SCENE) {
                // Look at the first leaves block in the loaded area, from 6 blocks north of it (yaw 180 faces -Z).
                net.minecraft.util.math.BlockPos hit = null;
                search:
                for (int y = 60; y <= 120; y++)
                    for (int bx = -40; bx <= 30; bx++)
                        for (int bz = -40; bz <= 30; bz++) {
                            var pos = new net.minecraft.util.math.BlockPos(bx, y, bz);
                            if (world.getBlockState(pos).isIn(net.minecraft.registry.tag.BlockTags.LEAVES)) {
                                hit = pos;
                                break search;
                            }
                        }
                if (hit == null) {
                    LOG.warn("Zexora AutoTest: no leaves found for the leaves scene, using the spawn view");
                } else {
                    target[0] = hit.getX() + 0.5;
                    target[1] = hit.getZ() + 6.5;
                    LOG.info("Zexora AutoTest: leaves scene target block={},{},{}", hit.getX(), hit.getY(), hit.getZ());
                }
            }
            if (scene == SHOWCASE_SCENE) {
                // A fixed height above all terrain, so every row builds and shoots the same scene.
                int base = 200;
                buildShowcase(world, base);
                surface[0] = base + 1;
            } else if (scene == FLUID_SCENE || scene == FLUID_CLOSEUP_SCENE) {
                int base = 260;
                if (scene == FLUID_SCENE) buildFluidShowcase(world, base);
                surface[0] = base + 1;
            } else {
                surface[0] = world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING,
                        (int) Math.floor(target[0]), (int) Math.floor(target[1]));
            }
            // The teleport packet carries the server's rotation, so set it here, or the client keeps the old view.
            player.setYaw((float) target[2]);
            player.setPitch((float) target[3]);
            // Survival, as in the vanilla row: the Alpha3 checks leave the player in spectator mode.
            player.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
            player.requestTeleport(target[0], surface[0], target[1]);
        }).join();
        client.player.setPosition(target[0], surface[0], target[1]);
        client.player.setVelocity(0, 0, 0);
        client.player.setYaw((float) target[2]);
        client.player.setPitch((float) target[3]);
        client.options.hudHidden = true;
        LOG.info("Zexora AutoTest: camera scene={} at {},{},{} yaw={} pitch={} hud=hidden", scene,
                target[0], surface[0], target[1], target[2], target[3]);
    }

    private static final int SETTLE_STABLE_SECONDS = 3;
    private static final int SETTLE_MAX_SECONDS = 30;
    private static int settleActive = -1, settleStableSecs, settleWaited;

    private static void settleReset() {
        settleActive = -1;
        settleStableSecs = 0;
        settleWaited = 0;
    }

    /** Called once per second while a scene waits for its shot: true after the scene has stopped changing. */
    private static boolean settled(MinecraftClient mc) {
        int active = WorldMeshPreview.activeSections();
        boolean terrainIdle = mc.worldRenderer != null && mc.worldRenderer.isTerrainRenderComplete();
        settleStableSecs = (active == settleActive && terrainIdle) ? settleStableSecs + 1 : 0;
        settleActive = active;
        settleWaited++;
        return settleStableSecs >= SETTLE_STABLE_SECONDS;
    }

    /**
     * Writes the game's own framebuffer to ZEXORA_SHOT_PATH. No window chrome, no X capture timing. The log line
     * records the camera and HUD state, so a picture mismatch can be explained from the log.
     */
    private static void saveComparisonShot(MinecraftClient client, int scene) {
        String base = System.getenv("ZEXORA_SHOT_PATH");
        if (base == null || base.isEmpty() || client.player == null) return;
        String path = base.replace(".png", "-" + scene + ".png");
        LOG.info("Zexora AutoTest: camera at shot scene={} pos={},{},{} yaw={} pitch={} hud={}", scene,
                client.player.getX(), client.player.getY(), client.player.getZ(),
                client.player.getYaw(), client.player.getPitch(), client.options.hudHidden);
        try (var image = net.minecraft.client.util.ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            image.writeTo(java.nio.file.Path.of(path));
            LOG.info("Zexora AutoTest: comparison shot saved scene={} {}x{}", scene, image.getWidth(), image.getHeight());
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
