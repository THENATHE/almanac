package com.thenathe.almanac.api;

/**
 * Almanac's clouds over a square of sky (since 1.2.0), from {@link AlmanacApi#cloudCells}: which cells of a
 * vanilla-sized cloud grid have cloud, and of what kind, the way Almanac's own clouds draw them. A mod that draws clouds
 * itself can draw them from these, so the clouds are the same, in the same places, whichever mod draws them.
 *
 * <p>The grid is carried by the prevailing wind: cell {@code (i, j)} covers blocks {@code originX + i * cellSize} to
 * {@code originX + (i + 1) * cellSize} along x (and the same along z), where the origin is how far the wind has carried
 * the clouds ({@link #driftX}, {@link #driftZ}). Ask again every second or so: the cells change as the storms move and
 * the wind carries the grid; between asks, move the drawn cells by the wind ({@link AlmanacApi#prevailingWind}) to keep
 * them smooth.
 *
 * @param cellSize    the side of a cell, in blocks: 12, vanilla's
 * @param originX     where cell column 0 starts, in blocks (the wind's drift along x)
 * @param originZ     where cell row 0 starts, in blocks (the wind's drift along z)
 * @param firstCellX  the first cell column in {@link #kinds}
 * @param firstCellZ  the first cell row
 * @param width       how many columns
 * @param depth       how many rows
 * @param kinds       each cell's {@link #NONE}, {@link #FAIR}, {@link #EDGE} or {@link #DECK}, row by row:
 *                    {@code kinds[(i - firstCellX) + (j - firstCellZ) * width]}
 * @param shades      how dark each cell's cloud is, 0 (fair-weather white) to 1 (the heart of a heavy thunderstorm),
 *                    laid out as {@code kinds}; since 1.2.3 a cell without cloud has the shade its cloud would have, so
 *                    the stormy sky round a storm reads smoothly across the gaps
 * @param weatherTick the weather tick the cells are worked out at ({@link AlmanacApi#weatherTick})
 * @since 1.2.0
 */
public record CloudCells(double cellSize, double originX, double originZ, int firstCellX, int firstCellZ, int width,
                         int depth, byte[] kinds, float[] shades, double weatherTick) {
    /** No cloud. */
    public static final byte NONE = 0;
    /** A clump of fair-weather cloud, away from the storms. */
    public static final byte FAIR = 1;
    /** Cloud round a storm, where the cover thickens towards it (before 1.2.3, the frayed edge of a storm's deck). */
    public static final byte EDGE = 2;
    /** A storm's deck: solid cloud over the storm. */
    public static final byte DECK = 3;

    /** How far the wind has carried the clouds along x, in blocks: the same as {@link #originX}. */
    public double driftX() {
        return originX;
    }

    public double driftZ() {
        return originZ;
    }

    /** The column of the cell over a block position along x. */
    public int cellX(double x) {
        return (int) Math.floor((x - originX) / cellSize);
    }

    public int cellZ(double z) {
        return (int) Math.floor((z - originZ) / cellSize);
    }

    /** A cell's kind, {@link #NONE} outside the square asked for. */
    public byte kind(int cellX, int cellZ) {
        int i = cellX - firstCellX;
        int j = cellZ - firstCellZ;
        return i < 0 || j < 0 || i >= width || j >= depth ? NONE : kinds[i + j * width];
    }

    /** A cell's shade, 0 outside the square asked for. */
    public float shade(int cellX, int cellZ) {
        int i = cellX - firstCellX;
        int j = cellZ - firstCellZ;
        return i < 0 || j < 0 || i >= width || j >= depth ? 0.0F : shades[i + j * width];
    }

    /** The kind of cloud over a block position. */
    public byte kindAt(double x, double z) {
        return kind(cellX(x), cellZ(z));
    }

    /** Where a cell column starts, in blocks. */
    public double cellStartX(int cellX) {
        return originX + cellX * cellSize;
    }

    public double cellStartZ(int cellZ) {
        return originZ + cellZ * cellSize;
    }
}
