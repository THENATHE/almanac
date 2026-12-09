package com.thenathe.almanac.client.clouds;

import com.thenathe.almanac.api.AlmanacApi;
import com.thenathe.almanac.api.CloudCells;
import com.thenathe.almanac.api.Storm;
import com.thenathe.almanac.api.Wind;
import com.thenathe.almanac.client.ClientConfig;
import com.thenathe.almanac.internal.Services;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Almanac's own clouds without LiteLights: vanilla's cloud layer, drawn by vanilla's own renderer with the player's
 * cloud setting (off, fast or fancy), but with cloud where the weather is (vanilla-like clumps about twice vanilla's
 * size in fair weather, closing into a whole deck over the storms) in place of vanilla's one even pattern, and carried
 * by the prevailing wind. Under a storm vanilla's cloud colour darkens with the rain and thunder there.
 *
 * <p>Almanac only changes which of vanilla's cloud cells are filled and how the layer drifts
 * ({@code CloudRendererMixin}). A mod that draws clouds of its own in vanilla's place (LiteLights' clouds) stops
 * vanilla's from being drawn, and then there is nothing here to change: Almanac notices that vanilla's clouds haven't
 * been drawn for a while and does no work, and starts again as soon as they are. Set to vanilla's layer
 * ({@code ClientConfig.clouds}), without
 * regional weather and outside the overworld, vanilla's clouds are left as they are.
 *
 * <p>Render thread only; the cells are worked out on Almanac's weather thread and handed over when done.
 */
public final class ClientClouds {
    /** The cells are worked out again this often, in game ticks, as the storms move. */
    static final int REFRESH_TICKS = 10;
    /** After this many frames with vanilla's clouds prepared but never drawn, another mod is taken to draw them. */
    static final int FRAMES_UNDRAWN = 120;
    /** The fair-weather pattern; only how it looks, so the same in every world. */
    private static final long FAIR_WEATHER_SEED = 0x434C_4F55_4453L;

    private static @Nullable ClientLevel level;
    // How far the prevailing wind has carried the clouds, added up tick by tick on the client thread; read from any.
    private static volatile double driftX;
    private static volatile double driftZ;
    private static double lastWeatherTick = Double.NaN;
    private static @Nullable ClientLevel driftLevel;
    /** The cells vanilla draws now, and a second set the background thread fills; they swap when it is done. */
    private static CloudRenderer.@Nullable TextureData grid;
    private static CloudRenderer.@Nullable TextureData spare;
    private static int side;
    private static long refreshedAt = Long.MIN_VALUE;
    private static int refreshedCellX = Integer.MIN_VALUE;
    private static int refreshedCellZ = Integer.MIN_VALUE;
    private static boolean changed;
    private static int framesUndrawn;
    /** Whether vanilla last drew its clouds into layers of their own (Improved Transparency), where Layered can't go. */
    private static boolean drawnInLayers;
    private static final AtomicBoolean working = new AtomicBoolean();
    // The centre cell of the cells last handed over; the background thread only.
    private static int shownCellX = Integer.MIN_VALUE;
    private static int shownCellZ = Integer.MIN_VALUE;
    private static final AtomicLong unchanged = new AtomicLong();
    private static final AtomicLong unchangedNanos = new AtomicLong();
    private static volatile @Nullable Filled filled;
    // For the QA driver: what the clouds have cost.
    private static long refreshes;
    private static long refreshNanos;
    private static int lastCount;
    private static int lastStorms;

    /** A set of cells the background thread has filled, and what it cost. */
    private record Filled(CloudRenderer.TextureData cells, int count, int storms, long nanos) {
    }

    private ClientClouds() {
    }

    /**
     * Before vanilla prepares its clouds each frame: the cells to draw, or null to leave vanilla's own. Has the
     * background thread work the cells out again when they are due (the storms move, or the camera reaches another
     * cell) and takes them up once they are ready; {@link #takeChanged} then says the mesh must be built again.
     */
    public static CloudRenderer.@Nullable TextureData prepare(int range, Vec3 camera, float partialTick) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel current = minecraft.level;
        framesUndrawn++;
        CloudStyle style = ClientConfig.get().clouds;
        boolean layeredDraws = style == CloudStyle.LAYERED && !drawnInLayers && AlmanacCloudSettings.almanacDraws();
        if (current == null || style == CloudStyle.VANILLA || layeredDraws || framesUndrawn > FRAMES_UNDRAWN
                || !AlmanacApi.regionalWeather(current)) {
            forget();
            return null;
        }
        OptionalDouble tick = AlmanacApi.weatherTick(current, partialTick);
        if (tick.isEmpty()) {
            forget();
            return null;
        }
        double weatherTick = tick.getAsDouble();
        if (current != level) {
            forget();
            level = current;
        }
        int radius = (int) Math.ceil(range * 16 / CloudCover.CELL);
        int wanted = 2 * radius + 8;
        if (side != wanted) {
            side = wanted;
            grid = new CloudRenderer.TextureData(new long[side * side], side, side);
            spare = new CloudRenderer.TextureData(new long[side * side], side, side);
            filled = null;
            refreshedAt = Long.MIN_VALUE;
        }
        Filled ready = filled;
        if (ready != null && ready.cells().width() == side) {
            filled = null;
            spare = grid;
            grid = ready.cells();
            lastCount = ready.count();
            lastStorms = ready.storms();
            refreshNanos += ready.nanos();
            refreshes++;
            changed = true;
        }
        // Where vanilla's renderer will put the camera in the layer, with the layer offset by the drift.
        double period = side * CloudCover.CELL;
        double cloudX = frameX(camera.x);
        double cloudZ = frameZ(camera.z);
        cloudX -= Math.floor(cloudX / period) * period;
        cloudZ -= Math.floor(cloudZ / period) * period;
        int cellX = (int) Math.floor(cloudX / CloudCover.CELL);
        int cellZ = (int) Math.floor(cloudZ / CloudCover.CELL);
        long gameTick = current.getGameTime();
        boolean due = cellX != refreshedCellX || cellZ != refreshedCellZ || gameTick - refreshedAt >= REFRESH_TICKS
                || gameTick < refreshedAt;
        if (due && filled == null && working.compareAndSet(false, true)) {
            refreshedAt = gameTick;
            refreshedCellX = cellX;
            refreshedCellZ = cellZ;
            CloudRenderer.TextureData target = spare;
            CloudRenderer.TextureData shown = grid;
            double originX = camera.x - cloudX;
            double originZ = camera.z - cloudZ;
            double cameraX = camera.x;
            double cameraZ = camera.z;
            double carriedX = driftX;
            double carriedZ = driftZ;
            try {
                Services.weather().background().execute(() -> {
                    try {
                        long started = System.nanoTime();
                        double reach = (radius + 2) * CloudCover.CELL * Math.sqrt(2.0);
                        List<Storm> storms = AlmanacApi.stormsNear(current, cameraX, cameraZ, reach);
                        CloudCover cover = new CloudCover(storms, weatherTick, carriedX, carriedZ, FAIR_WEATHER_SEED);
                        int count = cover.fill(target.cells(), target.width(), cellX, cellZ, radius, originX, originZ);
                        // Vanilla builds its mesh again only for cells that changed: storms move a few blocks in half
                        // a second, so most refreshes change nothing.
                        if (shown == null || cellX != shownCellX || cellZ != shownCellZ
                                || !Arrays.equals(target.cells(), shown.cells())) {
                            shownCellX = cellX;
                            shownCellZ = cellZ;
                            filled = new Filled(target, count, storms.size(), System.nanoTime() - started);
                        } else {
                            unchangedNanos.addAndGet(System.nanoTime() - started);
                            unchanged.incrementAndGet();
                        }
                    } finally {
                        working.set(false);
                    }
                });
            } catch (RuntimeException refused) {
                working.set(false);
            }
        }
        return grid;
    }

    /** Whether the cells changed since vanilla last built its mesh; clears the mark. */
    public static boolean takeChanged() {
        boolean was = changed;
        changed = false;
        return was;
    }

    /** Vanilla drew its clouds this frame, so no other mod draws them in its place. */
    public static void drawn() {
        framesUndrawn = 0;
        drawnInLayers = false;
    }

    /** Vanilla drew its clouds this frame into layers of their own (Improved Transparency). */
    public static void drawnWithImprovedTransparency() {
        framesUndrawn = 0;
        drawnInLayers = true;
    }

    /** Whether vanilla's clouds have gone undrawn long enough that another mod is taken to draw them. */
    public static boolean anotherModDraws() {
        return framesUndrawn > FRAMES_UNDRAWN;
    }

    /** Whether vanilla last drew its clouds into layers of their own (Improved Transparency). */
    public static boolean drawnInLayers() {
        return drawnInLayers;
    }

    /** How far the prevailing wind has carried the clouds along x since joining, in blocks. */
    public static double driftX() {
        return driftX;
    }

    public static double driftZ() {
        return driftZ;
    }

    /** Where the camera is in vanilla's cloud layer along x, before the layer's wrap: the layer goes with the wind. */
    public static double frameX(double cameraX) {
        return cameraX - driftX;
    }

    public static double frameZ(double cameraZ) {
        return cameraZ - driftZ;
    }

    /**
     * Once a client tick: adds how far the prevailing wind carried the clouds since the last tick, whether or not
     * Almanac draws them (another mod may ask for the cells, {@link #around}).
     */
    public static void tick(Minecraft minecraft) {
        ClientLevel current = minecraft.level;
        OptionalDouble tick = current == null ? OptionalDouble.empty() : AlmanacApi.weatherTick(current, 0.0F);
        if (tick.isEmpty()) {
            lastWeatherTick = Double.NaN;
            driftLevel = null;
            return;
        }
        double weatherTick = tick.getAsDouble();
        if (current != driftLevel) {
            driftLevel = current;
            lastWeatherTick = weatherTick;
            return;
        }
        double elapsed = weatherTick - lastWeatherTick;
        lastWeatherTick = weatherTick;
        if (!(elapsed > 0.0) || elapsed > 200.0) {
            return;
        }
        Wind wind = AlmanacApi.prevailingWind(current, weatherTick).orElse(null);
        if (wind != null) {
            driftX += wind.velocityX() * elapsed;
            driftZ += wind.velocityZ() * elapsed;
        }
    }

    /** {@code AlmanacApi.cloudCells}: the cells around a place, worked out on the caller's thread. */
    public static @Nullable CloudCells around(Level asked, double x, double z, int radius) {
        OptionalDouble tick = AlmanacApi.weatherTick(asked, 0.0F);
        if (tick.isEmpty()) {
            return null;
        }
        double reach = (radius + 2) * CloudCover.CELL * Math.sqrt(2.0);
        List<Storm> storms = AlmanacApi.stormsNear(asked, x, z, reach);
        return new CloudCover(storms, tick.getAsDouble(), driftX, driftZ, FAIR_WEATHER_SEED).around(x, z, radius);
    }

    private static void forget() {
        level = null;
        refreshedAt = Long.MIN_VALUE;
        refreshedCellX = Integer.MIN_VALUE;
    }

    // The render thread's time in vanilla's cloud prepare (where its mesh is built), Almanac's cells or vanilla's.
    private static final long[] prepareFrames = new long[2];
    private static final long[] prepareNanos = new long[2];
    private static final long[] prepareMost = new long[2];

    /** Vanilla's cloud prepare took this long this frame, with Almanac's cells or its own. Render thread. */
    public static void prepared(long nanos, boolean almanac) {
        int at = almanac ? 1 : 0;
        prepareFrames[at]++;
        prepareNanos[at] += nanos;
        prepareMost[at] = Math.max(prepareMost[at], nanos);
    }

    /** Starts the render thread's reading again. */
    public static void resetPrepared() {
        java.util.Arrays.fill(prepareFrames, 0L);
        java.util.Arrays.fill(prepareNanos, 0L);
        java.util.Arrays.fill(prepareMost, 0L);
    }

    /** What the clouds are doing and have cost, for the QA driver. */
    public static String describe() {
        long same = unchanged.get();
        return String.format(Locale.ROOT, "clouds %s, %d refreshes, %.3f ms each, %d unchanged, %.3f ms each, %d cells "
                        + "with cloud, %d storms, drift %.1f %.1f, frames undrawn %d",
                grid != null && level != null ? "almanac" : "vanilla", refreshes,
                refreshes == 0 ? 0.0 : refreshNanos / 1e6 / refreshes, same, same == 0 ? 0.0 : unchangedNanos.get() / 1e6 / same,
                lastCount, lastStorms, driftX, driftZ, framesUndrawn)
                + String.format(Locale.ROOT, " | prepare per frame: vanilla %d frames %.3f ms avg %.2f ms most, almanac %d "
                        + "frames %.3f ms avg %.2f ms most", prepareFrames[0],
                prepareFrames[0] == 0 ? 0.0 : prepareNanos[0] / 1e6 / prepareFrames[0], prepareMost[0] / 1e6,
                prepareFrames[1], prepareFrames[1] == 0 ? 0.0 : prepareNanos[1] / 1e6 / prepareFrames[1],
                prepareMost[1] / 1e6);
    }
}
