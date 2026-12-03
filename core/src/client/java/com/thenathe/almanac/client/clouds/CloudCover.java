package com.thenathe.almanac.client.clouds;

import com.thenathe.almanac.api.CloudCells;
import com.thenathe.almanac.api.Storm;
import java.util.List;

/**
 * Where the sky has cloud, cell by cell, for Almanac's own clouds: banks of cloud over the storms, each the shape of
 * the storm's lobed outline ({@link Storm#lobes}) and ragged at its edge, and thin scattered clumps of fair-weather
 * cloud away from them. Pure arithmetic on the storms near the camera
 * and the weather tick, so it can be tested without the game.
 *
 * <p>Fair-weather cloud is a pattern carried by the prevailing wind ({@code driftX}, {@code driftZ}: how far the wind
 * has carried it); a storm's cloud goes with the storm, and its ragged edge with it, so a storm's outline keeps its
 * shape as it travels. Near a storm fair-weather cloud thickens, so a bank builds up ahead of the storm and trails
 * behind it.
 */
public final class CloudCover {
    /** The side of one cloud cell, in blocks: vanilla's. */
    public static final double CELL = 12.0;
    /** The scale of fair-weather clumps, in blocks. */
    private static final double CLUMP_SCALE = 84.0;
    /** The scale of the finer break-up of clumps and of storm edges, in blocks. */
    private static final double DETAIL_SCALE = 30.0;
    /** Fair-weather cloud forms where the clump pattern is above this: roughly a tenth of the sky. */
    static final double FAIR_THRESHOLD = 0.66;
    /**
     * Within this part of the way to the storm's lobed outline the deck is solid but for a few breaks. The outline's
     * heart is large enough that this still covers the rain core.
     */
    static final double CORE = 0.8;
    /** Past the storm's edge, out to this part of its size, the deck frays into the fair-weather cloud. */
    static final double FRAY = 1.2;
    /** Out to this part of a storm's size, fair-weather cloud thickens towards the storm. */
    static final double HALO = 1.8;

    private final Shape[] storms;
    private final double weatherTick;
    private final double driftX;
    private final double driftZ;
    private final long seed;

    /** One storm, with what each cell's question needs worked out once, its lobed outline among it. */
    private record Shape(double centreX, double centreZ, double cos, double sin, double major, double minor,
                         double size, double strength, boolean thunder, long noise, double halo, double[] along,
                         double[] across, double[] radius) {
        static Shape of(Storm storm, double weatherTick) {
            List<Storm.Lobe> lobes = storm.lobes();
            double[] along = new double[lobes.size()];
            double[] across = new double[lobes.size()];
            double[] radius = new double[lobes.size()];
            double furthest = 0.0;
            for (int lobe = 0; lobe < lobes.size(); lobe++) {
                along[lobe] = lobes.get(lobe).along();
                across[lobe] = lobes.get(lobe).across();
                radius[lobe] = lobes.get(lobe).radius();
                furthest = Math.max(furthest, Math.hypot(along[lobe], across[lobe]) + HALO * radius[lobe]);
            }
            double size = storm.size(weatherTick);
            return new Shape(storm.centreX(weatherTick), storm.centreZ(weatherTick), Math.cos(storm.angle()),
                    Math.sin(storm.angle()), storm.majorAxis(), storm.minorAxis(), size, storm.strength(), storm.thunder(),
                    storm.id(), storm.majorAxis() * size * furthest, along, across, radius);
        }

        /** Whether a cell can be within the storm's halo at all: a cheap square test before the lobes. */
        boolean near(double x, double z) {
            return Math.abs(x - centreX) <= halo && Math.abs(z - centreZ) <= halo;
        }

        /**
         * How far the cell is inside the storm's lobed outline now ({@link Storm#lobeDistance}): 1 on the outline's
         * edge, less inside it.
         */
        double reach(double x, double z) {
            double dx = x - centreX;
            double dz = z - centreZ;
            double u = (dx * cos + dz * sin) / (major * size);
            double v = (-dx * sin + dz * cos) / (minor * size);
            double nearest = Double.MAX_VALUE;
            for (int lobe = 0; lobe < radius.length; lobe++) {
                double a = u - along[lobe];
                double b = v - across[lobe];
                nearest = Math.min(nearest, Math.sqrt(a * a + b * b) / radius[lobe]);
            }
            return nearest;
        }
    }

    public CloudCover(List<Storm> storms, double weatherTick, double driftX, double driftZ, long seed) {
        this.weatherTick = weatherTick;
        this.driftX = driftX;
        this.driftZ = driftZ;
        this.seed = seed;
        this.storms = storms.stream().filter(storm -> storm.size(weatherTick) > 0.02)
                .map(storm -> Shape.of(storm, weatherTick)).toArray(Shape[]::new);
    }

    public double weatherTick() {
        return weatherTick;
    }

    /** Whether the cloud cell centred at {@code (x, z)} has cloud. */
    public boolean cloudAt(double x, double z) {
        return kind(cellAt(x, z)) != CloudCells.NONE;
    }

    /** A cell's kind ({@link CloudCells#NONE} to {@link CloudCells#DECK}) from {@link #cellAt}. */
    static byte kind(int cell) {
        return (byte) (cell & 0xFF);
    }

    /** A cell's shade, 0 to 1, from {@link #cellAt}. */
    static float shade(int cell) {
        return (cell >>> 8) / 255.0F;
    }

    /**
     * The cloud cell centred at {@code (x, z)}: its kind in the low byte, its shade (0 to 255) above. A storm's deck is
     * darker the heavier the storm and the nearer its heart, and darker still over a thunderstorm; its frayed edge is
     * lighter; fair-weather cloud is white.
     */
    int cellAt(double x, double z) {
        double nearest = Double.MAX_VALUE;
        Shape nearestStorm = null;
        for (Shape storm : storms) {
            if (!storm.near(x, z)) {
                continue;
            }
            double reach = storm.reach(x, z);
            if (reach < nearest) {
                nearest = reach;
                nearestStorm = storm;
            }
        }
        if (nearestStorm != null && nearest <= FRAY) {
            // In the storm's own frame, so its outline travels with it.
            double detail = noise(x - nearestStorm.centreX(), z - nearestStorm.centreZ(), DETAIL_SCALE,
                    nearestStorm.noise());
            double heart = Math.max(0.0, 1.0 - nearest / FRAY);
            double shade = Math.min(1.0, (0.3 + 0.4 * nearestStorm.strength() + (nearestStorm.thunder() ? 0.2 : 0.0))
                    * (0.6 + 0.4 * heart));
            if (nearest <= CORE) {
                // A few breaks in a light storm's deck, almost none in a heavy one's.
                if (detail > 0.1 * (1.0 - nearestStorm.strength())) {
                    return CloudCells.DECK | (int) Math.round(shade * 255) << 8;
                }
                return CloudCells.NONE;
            }
            if (detail > (nearest - CORE) / (FRAY - CORE)) {
                return CloudCells.EDGE | (int) Math.round(shade * 0.6 * 255) << 8;
            }
        }
        double fairX = x - driftX;
        double fairZ = z - driftZ;
        double clump = 0.7 * noise(fairX, fairZ, CLUMP_SCALE, seed) + 0.3 * noise(fairX, fairZ, DETAIL_SCALE, seed ^ 0x5DEECE66DL);
        double threshold = FAIR_THRESHOLD;
        if (nearest < HALO) {
            // Thickening towards the storm: at its edge the threshold has come down to the deck's.
            threshold -= (FAIR_THRESHOLD - 0.35) * (HALO - Math.max(nearest, 1.0)) / (HALO - 1.0);
        }
        return clump > threshold ? CloudCells.FAIR : CloudCells.NONE;
    }

    /**
     * Almanac's clouds within {@code radius} cells of a block position, on a grid whose cell 0 starts at the wind's
     * drift: what {@code AlmanacApi.cloudCells} answers, cell for cell what {@link #fill} gives the renderer.
     */
    public CloudCells around(double x, double z, int radius) {
        int centreX = (int) Math.floor((x - driftX) / CELL);
        int centreZ = (int) Math.floor((z - driftZ) / CELL);
        int side = 2 * radius + 1;
        byte[] kinds = new byte[side * side];
        float[] shades = new float[side * side];
        for (int j = 0; j < side; j++) {
            for (int i = 0; i < side; i++) {
                int cell = cellAt(driftX + (centreX - radius + i + 0.5) * CELL, driftZ + (centreZ - radius + j + 0.5) * CELL);
                kinds[i + j * side] = kind(cell);
                shades[i + j * side] = shade(cell);
            }
        }
        return new CloudCells(CELL, driftX, driftZ, centreX - radius, centreZ - radius, side, side, kinds, shades,
                weatherTick);
    }

    /**
     * Fills a square of cells around a centre cell for vanilla's cloud renderer: {@code cells[(i mod side) + (j mod
     * side) * side]} for frame cells {@code i, j} within {@code radius} of the centre, where frame cell {@code i}
     * lies at {@code originX + i * CELL} in the world. Each filled cell says which of its neighbours are empty, as
     * vanilla's own cloud cells do; every other cell is left empty. Returns how many cells have cloud.
     */
    public int fill(long[] cells, int side, int centreCellX, int centreCellZ, int radius, double originX, double originZ) {
        java.util.Arrays.fill(cells, 0L);
        int span = 2 * radius + 3;
        boolean[] cloud = new boolean[span * span];
        for (int dz = -radius - 1; dz <= radius + 1; dz++) {
            for (int dx = -radius - 1; dx <= radius + 1; dx++) {
                double x = originX + (centreCellX + dx + 0.5) * CELL;
                double z = originZ + (centreCellZ + dz + 0.5) * CELL;
                cloud[(dx + radius + 1) + (dz + radius + 1) * span] = cloudAt(x, z);
            }
        }
        int count = 0;
        for (int dz = -radius; dz <= radius; dz++) {
            for (int dx = -radius; dx <= radius; dx++) {
                int at = (dx + radius + 1) + (dz + radius + 1) * span;
                if (!cloud[at]) {
                    continue;
                }
                boolean north = !cloud[at - span];
                boolean east = !cloud[at + 1];
                boolean south = !cloud[at + span];
                boolean west = !cloud[at - 1];
                int index = Math.floorMod(centreCellX + dx, side) + Math.floorMod(centreCellZ + dz, side) * side;
                cells[index] = 0xFFFFFFFFL << 4 | (north ? 1 : 0) << 3 | (east ? 1 : 0) << 2 | (south ? 1 : 0) << 1
                        | (west ? 1 : 0);
                count++;
            }
        }
        return count;
    }

    /** Smooth value noise between 0 and 1 at a scale, from a hash of the lattice corners. */
    static double noise(double x, double z, double scale, long seed) {
        double gx = x / scale;
        double gz = z / scale;
        long i = (long) Math.floor(gx);
        long j = (long) Math.floor(gz);
        double fx = smooth(gx - i);
        double fz = smooth(gz - j);
        double a = corner(i, j, seed);
        double b = corner(i + 1, j, seed);
        double c = corner(i, j + 1, seed);
        double d = corner(i + 1, j + 1, seed);
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fz;
    }

    private static double smooth(double t) {
        return t * t * (3.0 - 2.0 * t);
    }

    private static double corner(long i, long j, long seed) {
        long hash = seed ^ (i * 0x9E3779B97F4A7C15L) ^ (j * 0xC2B2AE3D27D4EB4FL);
        hash = (hash ^ (hash >>> 30)) * 0xBF58476D1CE4E5B9L;
        hash = (hash ^ (hash >>> 27)) * 0x94D049BB133111EBL;
        hash ^= hash >>> 31;
        return (hash >>> 11) * 0x1.0p-53;
    }
}
