package dev.zexora.engine;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Simple FPS test: the camera turns one full circle while frame times are recorded.
 * Results go to chat and are appended to config/zexora-benchmarks.csv, so a
 * "before / after" comparison is possible on the same world and spot.
 */
public final class Benchmark {
    public static final int WARMUP_SECONDS = 30;
    public static final int MEASURE_SECONDS = 20;

    /** Result of one run. */
    public record Result(int frames, double avgFps, double low1PercentFps, double minFps, double maxFps,
                         double worstFrameMs, int viewDistance, long usedMemoryMiB) {}

    private static final Logger LOG = LoggerFactory.getLogger("ZexoraEngine");
    private static volatile boolean done;
    private static boolean running;
    private static long startNanos;
    private static long lastNanos;
    private static long[] frames = new long[0];
    private static int count;
    private static float startYaw;
    private static float startPitch;
    private static String label = "";
    private static boolean automated;
    private static double originX, originY, originZ;

    private Benchmark() {}

    public static boolean isRunning() { return running; }
    public static boolean isDone() { return done; }

    public static void start(MinecraftClient client, String runLabel) {
        if (client.player == null || client.world == null) return;
        running = true;
        label = runLabel;
        startNanos = System.nanoTime();
        lastNanos = 0;
        frames = new long[20000];
        count = 0;
        startYaw = client.player.getYaw();
        startPitch = client.player.getPitch();
        automated = "1".equals(System.getenv("ZEXORA_BENCH"));
        if (automated) {
            // Use the integrated server as authority, then mirror its fixed spectator camera.
            var server = client.getServer();
            if (server == null) { running = false; throw new IllegalStateException("Benchmark requires integrated server"); }
            var uuid = client.player.getUuid();
            var surface = new double[1];
            server.submit(() -> {
                var player = server.getPlayerManager().getPlayer(uuid);
                if (player == null) throw new IllegalStateException("Benchmark player missing");
                player.changeGameMode(net.minecraft.world.GameMode.SPECTATOR);
                // Stand on the real ground of a fixed column, so the scene is the same in every run.
                surface[0] = player.getServerWorld().getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, -10, 5);
                player.requestTeleport(-9.5, surface[0], 5.5);
            }).join();
            client.player.setPosition(-9.5, surface[0], 5.5);
            client.player.setVelocity(0, 0, 0);
        }
        originX=client.player.getX(); originY=client.player.getY(); originZ=client.player.getZ();
        if (automated) {
            client.player.setYaw(0f);
            LOG.info("Zexora Benchmark: scene label={} position={},{},{} yaw=0 pitch=0", label, originX, originY, originZ);
        }
        client.player.setPitch(0f);
    }

    public static void cancel(MinecraftClient client, String reason) {
        if (!running) return;
        restoreCamera(client);
        running = false;
        say(client, "Zexora FPS test stopped: " + reason);
        LOG.warn("Zexora Benchmark: cancelled label={} reason={}", label, reason);
        done = true;
    }

    /** Called once per frame at the end of the HUD render. */
    public static void onFrame(MinecraftClient client, DrawContext context) {
        if (!running) return;
        if (client.player == null || client.world == null) { running = false; return; }
        long now = System.nanoTime();
        double elapsed = (now - startNanos) / 1e9;
        double total = WARMUP_SECONDS + MEASURE_SECONDS;

        // A menu or the pause screen would spoil the numbers.
        if (client.currentScreen != null) { cancel(client, "a menu was opened"); return; }

        if (automated && client.player.squaredDistanceTo(originX, originY, originZ) > 0.01) { cancel(client, "player moved"); return; }
        client.player.setYaw((float) ((automated ? 0f : startYaw) + 360.0 * Math.max(0, elapsed - WARMUP_SECONDS) / MEASURE_SECONDS));
        client.player.setPitch(0f);

        if (elapsed >= WARMUP_SECONDS && lastNanos != 0 && count < frames.length) {
            frames[count++] = now - lastNanos;
        }
        lastNanos = elapsed >= WARMUP_SECONDS ? now : 0;

        int left = (int) Math.ceil(total - elapsed);
        String text = elapsed < WARMUP_SECONDS
                ? "Zexora FPS test: warming up " + (WARMUP_SECONDS - (int) elapsed) + " s"
                : "Zexora FPS test: " + left + " s left, do not touch the mouse";
        context.drawTextWithShadow(client.textRenderer, Text.literal(text), 6, 6, 0xffcc66);

        if (elapsed >= total) finish(client);
    }

    private static void finish(MinecraftClient client) {
        running = false;
        restoreCamera(client);
        Result r = summarize(Arrays.copyOf(frames, count),
                client.options.getViewDistance().getValue(), usedMemoryMiB());
        if (r == null) { say(client, "Zexora FPS test: not enough frames"); LOG.warn("Zexora Benchmark: cancelled label={} reason=not enough frames", label); done = true; return; }
        say(client, String.format("Zexora FPS test: average %.0f FPS, worst 1%% %.0f FPS, min %.0f, max %.0f (view distance %d)",
                r.avgFps(), r.low1PercentFps(), r.minFps(), r.maxFps(), r.viewDistance()));
        LOG.info(String.format(java.util.Locale.ROOT,
                "Zexora Benchmark: label=%s avg_fps=%.1f low1_fps=%.1f min_fps=%.1f max_fps=%.1f worst_ms=%.1f frames=%d view_distance=%d",
                label, r.avgFps(), r.low1PercentFps(), r.minFps(), r.maxFps(), r.worstFrameMs(), r.frames(), r.viewDistance()));
        done = true;
        try { append(r); }
        catch (IOException e) { say(client, "Could not write zexora-benchmarks.csv"); }
    }

    /** Pure maths, easy to check by hand. Frame times are in nanoseconds. */
    public static Result summarize(long[] frameNanos, int viewDistance, long usedMemoryMiB) {
        if (frameNanos.length < 30) return null;
        long[] sorted = frameNanos.clone();
        Arrays.sort(sorted);
        long sum = 0;
        for (long f : sorted) sum += f;
        double avgMs = sum / 1e6 / sorted.length;
        int worstCount = Math.max(1, (sorted.length + 99) / 100);
        long worstSum = 0;
        for (int i = sorted.length - worstCount; i < sorted.length; i++) worstSum += sorted[i];
        double low1Ms = worstSum / 1e6 / worstCount;
        double worstMs = sorted[sorted.length - 1] / 1e6;
        double bestMs = sorted[0] / 1e6;
        return new Result(sorted.length, 1000.0 / avgMs, 1000.0 / low1Ms, 1000.0 / worstMs, 1000.0 / bestMs,
                worstMs, viewDistance, usedMemoryMiB);
    }

    private static long usedMemoryMiB() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
    }

    private static void append(Result r) throws IOException {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("zexora-benchmarks.csv");
        boolean isNew = !Files.exists(file);
        String line = String.join(",", Instant.now().toString(), label.replace(',', ' '),
                Integer.toString(r.viewDistance()), Integer.toString(r.frames()),
                String.format(java.util.Locale.ROOT, "%.1f", r.avgFps()),
                String.format(java.util.Locale.ROOT, "%.1f", r.low1PercentFps()),
                String.format(java.util.Locale.ROOT, "%.1f", r.minFps()),
                String.format(java.util.Locale.ROOT, "%.1f", r.maxFps()),
                String.format(java.util.Locale.ROOT, "%.1f", r.worstFrameMs()),
                Long.toString(r.usedMemoryMiB())) + "\n";
        String header = "time,label,view_distance,frames,avg_fps,low1pct_fps,min_fps,max_fps,worst_frame_ms,used_mem_mib\n";
        Files.writeString(file, (isNew ? header : "") + line, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static void restoreCamera(MinecraftClient client) {
        if (client.player != null) {
            client.player.setYaw(startYaw);
            client.player.setPitch(startPitch);
        }
    }

    private static void say(MinecraftClient client, String message) {
        if (client.inGameHud != null) client.inGameHud.getChatHud().addMessage(Text.literal(message));
    }
}
