package com.thenathe.almanac.client.clouds;

import com.thenathe.almanac.api.CloudCells;
import com.thenathe.almanac.api.Storm;
import java.util.Arrays;
import java.util.List;

/**
 * Where the sky has cloud, cell by cell, for Almanac's own clouds: vanilla-like clumps about twice vanilla's size in
 * fair weather, growing towards a storm until over it the sky is all but covered, and darker the stormier. Pure
 * arithmetic on the storms near the camera and the weather tick, so it can be tested without the game.
 *
 * <p>The clumps are one pattern carried by the prevailing wind ({@code driftX}, {@code driftZ}: how far the wind has
 * carried it), cut at a share of the sky: the fair-weather share away from the storms, rising smoothly from out in a
 * storm's halo ({@link #HALO}) to nearly all of it within the storm's lobed outline ({@link Storm#lobes}). So as a
 * storm comes the clumps already in the sky swell and run together rather than new ones appearing, and a bank builds
 * up ahead of the storm and thins behind it. Lone cells and pinholes are cleaned away, so nowhere is the sky speckled.
 */
public final class CloudCover {
    /** The side of one cloud cell, in blocks: vanilla's. */
    public static final double CELL = 12.0;
    /**
     * The clump pattern's largest bumps along the wind's x and across it, in blocks: vanilla's clumps are about twice as
     * long as they are wide, and these make them about twice vanilla's size.
     */
    private static final double SPAN_ALONG = 192.0;
    private static final double SPAN_ACROSS = 96.0;
    /** The weights of the pattern's three octaves, each half the size of the one before. */
    private static final double BASE_WEIGHT = 0.4;
    private static final double MIDDLE_WEIGHT = 0.39;
    private static final double FINE_WEIGHT = 0.21;
    /** How far a slower noise pushes the pattern about, in blocks, and that noise's size: a little unevenness. */
    private static final double WARP = 12.0;
    private static final double WARP_SCALE = 192.0;
    /** The share of the sky under cloud in fair weather: vanilla's own cloud map covers 28 %. */
    static final double FAIR_COVER = 0.28;
    /** The share within a storm's outline: the whole sky, so its deck has no gaps; the breaks come in its halo. */
    static final double STORM_COVER = 1.0;
    /** Within this part of the way to the storm's lobed outline the sky is a storm's; past it the cover thins. */
    static final double FULL = 1.0;
    /** Out to this part of a storm's size the cover thins back to fair weather's: twice its size, so gently. */
    static final double HALO = 2.0;
    /** A cell with cloud keeps it with at least this many of its eight neighbours cloudy; an empty one fills with this many. */
    private static final int KEEP_NEIGHBOURS = 3;
    private static final int FILL_NEIGHBOURS = 5;
    /** How many points the pattern's spread of values is measured from, and how many steps its table keeps. */
    private static final int MEASURED_POINTS = 40_000;
    private static final int TABLE_STEPS = 256;
    /** The pattern's values at evenly spaced shares of the sky: {@code SHARES[k]} is under {@code k / 255} of it. */
    private static final double[] SHARES = measure();
    /** The pattern's value above which a cell has cloud in fair weather. */
    private static final double FAIR_THRESHOLD = valueAtShare(1.0 - FAIR_COVER);

    private final Shape[] storms;
    private final double weatherTick;
    private final double driftX;
    private final double driftZ;
    private final long seed;

    /** One storm, with what each cell's question needs worked out once, its lobed outline among it. */
    private record Shape(double centreX, double centreZ, double cos, double sin, double major, double minor,
                         double size, double darkness, double halo, double[] along, double[] across, double[] radius) {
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
            // Heavier storms are darker, and a thunderstorm darker still.
            double darkness = Math.min(1.0, 0.3 + 0.4 * storm.strength() + (storm.thunder() ? 0.2 : 0.0));
            return new Shape(storm.centreX(weatherTick), storm.centreZ(weatherTick), Math.cos(storm.angle()),
                    Math.sin(storm.angle()), storm.majorAxis(), storm.minorAxis(), size, darkness,
                    storm.majorAxis() * size * furthest, along, across, radius);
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

    /**
     * A block of cells: whether each has cloud after the clean-up, its kind and its shade, row by row, cell (i, j)
     * centred at {@code (cornerX + (i + 0.5) * CELL, cornerZ + (j + 0.5) * CELL)}.
     */
    private record Patch(boolean[] cloud, byte[] kinds, float[] shades) {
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
     * The cloud cell centred at {@code (x, z)}: its kind in the low byte, its shade (0 to 255) above. Cloud over a
     * storm is a deck, where the cover thickens towards one an edge, and fair-weather cloud elsewhere; the shade is how
     * dark the cloud is (or, with none, would be): darker the heavier the storm, the nearer its heart and over a
     * thunderstorm, fading out across the halo to fair-weather white.
     */
    int cellAt(double x, double z) {
        Patch cell = patch(x - CELL / 2, z - CELL / 2, 1);
        return cell.kinds()[0] | (int) Math.round(cell.shades()[0] * 255) << 8;
    }

    /**
     * Almanac's clouds within {@code radius} cells of a block position, on a grid whose cell 0 starts at the wind's
     * drift: what {@code AlmanacApi.cloudCells} answers, cell for cell what {@link #fill} gives the renderer.
     */
    public CloudCells around(double x, double z, int radius) {
        int centreX = (int) Math.floor((x - driftX) / CELL);
        int centreZ = (int) Math.floor((z - driftZ) / CELL);
        int side = 2 * radius + 1;
        Patch patch = patch(driftX + (centreX - radius) * CELL, driftZ + (centreZ - radius) * CELL, side);
        return new CloudCells(CELL, driftX, driftZ, centreX - radius, centreZ - radius, side, side, patch.kinds(),
                patch.shades(), weatherTick);
    }

    /**
     * Fills a square of cells around a centre cell for vanilla's cloud renderer: {@code cells[(i mod side) + (j mod
     * side) * side]} for frame cells {@code i, j} within {@code radius} of the centre, where frame cell {@code i}
     * lies at {@code originX + i * CELL} in the world. Each filled cell says which of its neighbours are empty, as
     * vanilla's own cloud cells do; every other cell is left empty. Returns how many cells have cloud.
     */
    public int fill(long[] cells, int side, int centreCellX, int centreCellZ, int radius, double originX, double originZ) {
        Arrays.fill(cells, 0L);
        int span = 2 * radius + 3;
        boolean[] cloud = patch(originX + (centreCellX - radius - 1) * CELL, originZ + (centreCellZ - radius - 1) * CELL,
                span).cloud();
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

    /**
     * The sky over a block of {@code width} by {@code width} cells whose first cell's corner is at
     * {@code (cornerX, cornerZ)}. Each cell's cloud comes from the pattern cut at the share the weather over it asks
     * for; then two clean-ups, each reading its eight neighbours: first a cell with fewer than {@link #KEEP_NEIGHBOURS}
     * cloudy ones loses its cloud and an empty one with {@link #FILL_NEIGHBOURS} or more fills, then a cell left alone
     * goes and a hole left alone fills. Every cell's answer depends only on the cells two round it, so any block of
     * cells holding a cell agrees on it.
     */
    private Patch patch(double cornerX, double cornerZ, int width) {
        Pattern pattern = new Pattern(seed);
        int padded = width + 4;
        boolean[] cut = new boolean[padded * padded];
        byte[] kinds = new byte[width * width];
        float[] shades = new float[width * width];
        for (int j = 0; j < padded; j++) {
            for (int i = 0; i < padded; i++) {
                double x = cornerX + (i - 1.5) * CELL;
                double z = cornerZ + (j - 1.5) * CELL;
                Shape storm = null;
                double reach = Double.MAX_VALUE;
                for (Shape candidate : storms) {
                    if (candidate.near(x, z)) {
                        double candidateReach = candidate.reach(x, z);
                        if (candidateReach < reach) {
                            reach = candidateReach;
                            storm = candidate;
                        }
                    }
                }
                double storminess = storm == null ? 0.0 : storminess(reach);
                double threshold = storminess > 0.0
                        ? valueAtShare(1.0 - (FAIR_COVER + (STORM_COVER - FAIR_COVER) * storminess)) : FAIR_THRESHOLD;
                cut[i + j * padded] = pattern.at(x - driftX, z - driftZ) > threshold;
                boolean inner = i >= 2 && j >= 2 && i < width + 2 && j < width + 2;
                if (inner && storm != null && storminess > 0.0) {
                    int at = (i - 2) + (j - 2) * width;
                    double heart = Math.max(0.0, 1.0 - reach);
                    shades[at] = (float) (storminess * storm.darkness() * (0.6 + 0.4 * heart));
                    kinds[at] = storminess >= 1.0 ? CloudCells.DECK : CloudCells.EDGE;
                }
            }
        }
        boolean[] cleaned = new boolean[padded * padded];
        for (int j = 1; j < padded - 1; j++) {
            for (int i = 1; i < padded - 1; i++) {
                int at = i + j * padded;
                int neighbours = neighbours(cut, at, padded);
                cleaned[at] = cut[at] ? neighbours >= KEEP_NEIGHBOURS : neighbours >= FILL_NEIGHBOURS;
            }
        }
        boolean[] cloud = new boolean[width * width];
        for (int j = 0; j < width; j++) {
            for (int i = 0; i < width; i++) {
                int at = (i + 2) + (j + 2) * padded;
                int neighbours = neighbours(cleaned, at, padded);
                boolean has = cleaned[at] ? neighbours > 0 : neighbours == 8;
                int index = i + j * width;
                cloud[index] = has;
                if (!has) {
                    kinds[index] = CloudCells.NONE;
                } else if (kinds[index] == CloudCells.NONE) {
                    kinds[index] = CloudCells.FAIR;
                }
            }
        }
        return new Patch(cloud, kinds, shades);
    }

    private static int neighbours(boolean[] cells, int at, int padded) {
        int count = 0;
        for (int dj = -1; dj <= 1; dj++) {
            for (int di = -1; di <= 1; di++) {
                count += (di != 0 || dj != 0) && cells[at + di + dj * padded] ? 1 : 0;
            }
        }
        return count;
    }

    /** How stormy the sky is at a reach into a storm's outline: 1 within it, easing to 0 at the halo's edge. */
    static double storminess(double reach) {
        if (reach <= FULL) {
            return 1.0;
        }
        double out = Math.min(1.0, (reach - FULL) / (HALO - FULL));
        return 1.0 - out * out * (3.0 - 2.0 * out);
    }

    /**
     * The clump pattern, 0 to 1: vanilla-like clumps stretched along the wind. Neighbouring cells mostly share their
     * noise's lattice squares, so each octave keeps its last square's corners rather than hashing them again: the same
     * values, a fraction of the work.
     */
    private static final class Pattern {
        private final Lattice warpAlong;
        private final Lattice warpAcross;
        private final Lattice base;
        private final Lattice middle;
        private final Lattice fine;

        Pattern(long seed) {
            warpAlong = new Lattice(seed ^ 0x57A2L);
            warpAcross = new Lattice(seed ^ 0x6B1DL);
            base = new Lattice(seed);
            middle = new Lattice(seed + 1);
            fine = new Lattice(seed + 2);
        }

        /** The pattern at a place in the wind's frame. */
        double at(double x, double z) {
            double along = x + (warpAlong.value(x / WARP_SCALE, z / WARP_SCALE) - 0.5) * 2.0 * WARP;
            double across = z + (warpAcross.value(x / WARP_SCALE, z / WARP_SCALE) - 0.5) * 2.0 * WARP;
            return BASE_WEIGHT * base.value(along / SPAN_ALONG, across / SPAN_ACROSS)
                    + MIDDLE_WEIGHT * middle.value(along * 2.0 / SPAN_ALONG, across * 2.0 / SPAN_ACROSS)
                    + FINE_WEIGHT * fine.value(along * 4.0 / SPAN_ALONG, across * 4.0 / SPAN_ACROSS);
        }
    }

    /** Smooth value noise between 0 and 1, lattice points one unit apart, keeping the last square's corners. */
    private static final class Lattice {
        private final long seed;
        private long squareI = Long.MIN_VALUE;
        private long squareJ = Long.MIN_VALUE;
        private double a;
        private double b;
        private double c;
        private double d;

        Lattice(long seed) {
            this.seed = seed;
        }

        double value(double gx, double gz) {
            long i = (long) Math.floor(gx);
            long j = (long) Math.floor(gz);
            if (i != squareI || j != squareJ) {
                squareI = i;
                squareJ = j;
                a = corner(i, j, seed);
                b = corner(i + 1, j, seed);
                c = corner(i, j + 1, seed);
                d = corner(i + 1, j + 1, seed);
            }
            return CloudCover.value(gx - i, gz - j, a, b, c, d);
        }
    }

    /**
     * The pattern's value under which a share of the sky lies, 0 to 1, between the measured steps: cutting the pattern
     * above it covers the rest of the sky.
     */
    static double valueAtShare(double share) {
        double step = Math.clamp(share, 0.0, 1.0) * (TABLE_STEPS - 1);
        int below = Math.min((int) step, TABLE_STEPS - 2);
        return SHARES[below] + (SHARES[below + 1] - SHARES[below]) * (step - below);
    }

    /** The pattern's values at evenly spaced shares, from a fixed spread of points (the same table every time). */
    private static double[] measure() {
        double[] samples = new double[MEASURED_POINTS];
        long measureSeed = 0x5EA5L;
        Pattern pattern = new Pattern(measureSeed);
        for (int point = 0; point < MEASURED_POINTS; point++) {
            double x = corner(point, 1, measureSeed) * 40_000.0;
            double z = corner(point, 2, measureSeed) * 40_000.0;
            samples[point] = pattern.at(x, z);
        }
        Arrays.sort(samples);
        double[] table = new double[TABLE_STEPS];
        for (int step = 0; step < TABLE_STEPS; step++) {
            table[step] = samples[(int) ((long) step * (MEASURED_POINTS - 1) / (TABLE_STEPS - 1))];
        }
        for (int step = 1; step < TABLE_STEPS; step++) {
            if (table[step] <= table[step - 1]) {
                table[step] = Math.nextUp(table[step - 1]);
            }
        }
        return table;
    }

    /** Smooth value noise between 0 and 1 at a scale, from a hash of the lattice corners. */
    static double noise(double x, double z, double scale, long seed) {
        return value(x / scale, z / scale, seed);
    }

    /** Smooth value noise between 0 and 1, lattice points one unit apart. */
    private static double value(double gx, double gz, long seed) {
        long i = (long) Math.floor(gx);
        long j = (long) Math.floor(gz);
        return value(gx - i, gz - j, corner(i, j, seed), corner(i + 1, j, seed), corner(i, j + 1, seed),
                corner(i + 1, j + 1, seed));
    }

    /** Between a lattice square's corners {@code a} (low x, low z) to {@code d} (high x, high z), at a place within it. */
    private static double value(double withinX, double withinZ, double a, double b, double c, double d) {
        double fx = smooth(withinX);
        double fz = smooth(withinZ);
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
