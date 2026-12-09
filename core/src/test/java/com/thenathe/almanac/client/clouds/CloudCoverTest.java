package com.thenathe.almanac.client.clouds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thenathe.almanac.api.CloudCells;
import com.thenathe.almanac.api.Storm;
import java.util.ArrayDeque;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Almanac's own clouds: vanilla-like clumps larger than vanilla's in fair weather with no lone specks or pinholes, the
 * cover rising smoothly towards a storm to practically the whole sky over it and darkening, an outline that travels with
 * the storm, and cells laid out the way vanilla's renderer reads them.
 */
class CloudCoverTest {
    private static final long SEED = 12345L;
    private static final double VANILLA_MEAN_CLUMP = 30.0;
    /** A still storm at the origin, full grown from tick 1,000 to 9,000, 1,500 blocks across its radius. */
    static final Storm STILL = new Storm(7L, 0.0, 0.0, 0L, 10_000, 0.0, 0.0, 1_500.0, 1.0, 0.0, 0.8F, false,
            220, 0.5F, 0.1, 1.0);

    /** The share of cells with cloud in a square of the given half-side around a place. */
    private static double share(CloudCover cover, double x, double z, int cells) {
        CloudCells square = cover.around(x, z, cells);
        int cloud = 0;
        for (byte kind : square.kinds()) {
            cloud += kind != CloudCells.NONE ? 1 : 0;
        }
        return cloud / (double) square.kinds().length;
    }

    @Test
    void fairWeatherCoversWhatVanillasCloudMapDoes() {
        CloudCover cover = new CloudCover(List.of(), 5_000.0, 0.0, 0.0, SEED);
        double share = share(cover, 40_000.0, -20_000.0, 200);
        System.out.printf("fair weather: %.1f %% of the sky%n", share * 100);
        assertEquals(CloudCover.FAIR_COVER, share, 0.05);
    }

    @Test
    void fairWeatherCloudComesInClumpsLargerThanVanillasWithNoSpecks() {
        CloudCover cover = new CloudCover(List.of(), 5_000.0, 0.0, 0.0, SEED);
        int[] sizes = clumpSizes(cover.around(-9_000.0, 3_000.0, 150));
        int cells = 0;
        int inSmall = 0;
        for (int size : sizes) {
            cells += size;
            inSmall += size < 4 ? size : 0;
        }
        double mean = cells / (double) sizes.length;
        System.out.printf("fair weather: %d clumps, %.1f cells on average, %.2f %% of cloud in clumps under 4 cells%n",
                sizes.length, mean, 100.0 * inSmall / cells);
        // Vanilla's own map has clumps of 30 cells on average, 1.2 % of its cloud in clumps under 4 cells (measured from
        // its texture); twice the size is four times the cells.
        assertTrue(mean > VANILLA_MEAN_CLUMP * 2.5, "clumps of " + mean + " cells");
        assertTrue(inSmall < cells * 0.01, "specks: " + inSmall + " of " + cells + " cells");
    }

    @Test
    void noLoneCellsOrPinholesAnywhere() {
        CloudCover cover = new CloudCover(List.of(STILL), 5_000.0, 0.0, 0.0, SEED);
        // From the storm's heart out past its halo.
        CloudCells square = cover.around(1_400.0, 0.0, 150);
        int lone = 0;
        int pinholes = 0;
        for (int j = 1; j < square.depth() - 1; j++) {
            for (int i = 1; i < square.width() - 1; i++) {
                int around = 0;
                for (int dj = -1; dj <= 1; dj++) {
                    for (int di = -1; di <= 1; di++) {
                        around += (di != 0 || dj != 0) && cloudy(square, i + di, j + dj) ? 1 : 0;
                    }
                }
                lone += cloudy(square, i, j) && around == 0 ? 1 : 0;
                pinholes += !cloudy(square, i, j) && around == 8 ? 1 : 0;
            }
        }
        assertEquals(0, lone, "lone cells");
        assertEquals(0, pinholes, "pinholes");
    }

    @Test
    void theCoverRisesSmoothlyTowardsAStormToPracticallyTheWholeSky() {
        CloudCover cover = new CloudCover(List.of(STILL), 5_000.0, 0.0, 0.0, SEED);
        double[] shares = sharesByReach(cover, STILL, 5_000.0);
        StringBuilder readings = new StringBuilder();
        for (int band = 0; band < shares.length; band++) {
            readings.append(String.format(" %.1f: %.3f", band * REACH_BAND, shares[band]));
        }
        System.out.println("cover by reach:" + readings);
        for (int band = 1; band < shares.length; band++) {
            assertTrue(shares[band] <= shares[band - 1] + 0.03, "the cover only thins outward:" + readings);
            assertTrue(shares[band - 1] - shares[band] < 0.2, "no sudden edge, a hard one would drop 0.7:" + readings);
        }
        for (int band = 0; band < (int) Math.round(CloudCover.FULL / REACH_BAND); band++) {
            assertEquals(1.0, shares[band], "the whole sky over the storm:" + readings);
        }
        assertEquals(CloudCover.FAIR_COVER, shares[shares.length - 1], 0.06, "fair weather past the halo:" + readings);
    }

    @Test
    void stormCloudDarkensTowardsTheHeartAndAThunderstormsMost() {
        CloudCover cover = new CloudCover(List.of(STILL), 5_000.0, 0.0, 0.0, SEED);
        float heart = CloudCover.shade(cover.cellAt(6.0, 6.0));
        float edge = CloudCover.shade(cover.cellAt(1_500.0, 6.0));
        float halo = CloudCover.shade(cover.cellAt(1_500.0 * 1.5, 6.0));
        float fair = CloudCover.shade(cover.cellAt(1_500.0 * 3.2, 6.0));
        assertTrue(heart > edge && edge > halo && halo > 0.0F && fair == 0.0F, heart + " " + edge + " " + halo + " " + fair);
        Storm thunder = new Storm(7L, 0.0, 0.0, 0L, 10_000, 0.0, 0.0, 1_500.0, 1.0, 0.0, 0.8F, true, 220, 0.5F, 0.1, 1.0);
        float thunderHeart = CloudCover.shade(new CloudCover(List.of(thunder), 5_000.0, 0.0, 0.0, SEED).cellAt(6.0, 6.0));
        assertTrue(thunderHeart > heart, "a thunderstorm is darker: " + thunderHeart + " against " + heart);
    }

    @Test
    void aStormsDeckTravelsWithIt() {
        Storm moving = new Storm(9L, 0.0, 0.0, 0L, 40_000, 0.1, 0.0, 800.0, 2.0, 0.4, 0.6F, false, 220, 0.5F, 0.1, 1.0);
        CloudCover early = new CloudCover(List.of(moving), 10_000.0, 0.0, 0.0, SEED);
        CloudCover later = new CloudCover(List.of(moving), 20_000.0, 0.0, 0.0, SEED);
        // 10,000 ticks at 0.1 blocks a tick: a thousand blocks east, the deck still over the storm.
        int same = 0;
        int all = 0;
        for (int i = -90; i <= 90; i += 3) {
            for (int j = -90; j <= 90; j += 3) {
                double x = (i + 0.5) * CloudCover.CELL;
                double z = (j + 0.5) * CloudCover.CELL;
                if (moving.distance(x, z, 10_000.0) <= 0.7) {
                    all++;
                    same += later.cloudAt(x + 1_000.0, z) ? 1 : 0;
                }
            }
        }
        assertTrue(all > 100 && same > 0.95 * all, same + " of " + all);
        assertTrue(early.cloudAt(6.0, 6.0) || early.cloudAt(18.0, 6.0));
    }

    @Test
    void fairWeatherCloudGoesWithTheWind() {
        CloudCover before = new CloudCover(List.of(), 0.0, 0.0, 0.0, SEED);
        CloudCover after = new CloudCover(List.of(), 0.0, 240.0, -96.0, SEED);
        for (int i = 0; i < 500; i++) {
            double x = i * 37.0;
            double z = i * -11.0;
            assertEquals(before.cloudAt(x, z), after.cloudAt(x + 240.0, z - 96.0));
        }
    }

    @Test
    void cellsAreLaidOutAsVanillasRendererReadsThem() {
        CloudCover cover = new CloudCover(List.of(STILL), 5_000.0, 0.0, 0.0, SEED);
        int side = 40;
        long[] cells = new long[side * side];
        int radius = 16;
        // Centre cell 100, 100 of a layer whose cell 0 starts at -1,206 blocks: around the camera at about (0, 0).
        int count = cover.fill(cells, side, 100, 100, radius, -1_206.0, -1_206.0);
        int filled = 0;
        for (long cell : cells) {
            filled += cell != 0L ? 1 : 0;
        }
        assertEquals(count, filled);
        assertTrue(filled > (2 * radius + 1) * (2 * radius + 1) * 0.9, "the camera is under the storm's deck");
        // A filled cell says which neighbours are empty: vanilla draws a side only there.
        for (int dz = -radius; dz <= radius; dz++) {
            for (int dx = -radius; dx <= radius; dx++) {
                long cell = cells[Math.floorMod(100 + dx, side) + Math.floorMod(100 + dz, side) * side];
                double x = -1_206.0 + (100 + dx + 0.5) * CloudCover.CELL;
                double z = -1_206.0 + (100 + dz + 0.5) * CloudCover.CELL;
                assertEquals(cover.cloudAt(x, z), cell != 0L);
                if (cell != 0L) {
                    assertEquals(0xFFFFFFFFL, cell >>> 4, "a cloud cell's colour is vanilla's white");
                    assertEquals(!cover.cloudAt(x, z - CloudCover.CELL), (cell & 8L) != 0L, "north side");
                    assertEquals(!cover.cloudAt(x + CloudCover.CELL, z), (cell & 4L) != 0L, "east side");
                }
            }
        }
    }

    @Test
    void theCellsOtherModsAreGivenAreTheRenderersCells() {
        // The renderer's grid is the API's grid moved by whole cells: the same cells, the same answers.
        CloudCover cover = new CloudCover(List.of(STILL), 5_000.0, 37.5, -20.25, SEED);
        CloudCells cells = cover.around(1_400.0, 30.0, 40);
        assertEquals(37.5, cells.originX());
        int deck = 0;
        int fair = 0;
        for (int j = cells.firstCellZ(); j < cells.firstCellZ() + cells.depth(); j++) {
            for (int i = cells.firstCellX(); i < cells.firstCellX() + cells.width(); i++) {
                double x = cells.cellStartX(i) + CloudCover.CELL / 2;
                double z = cells.cellStartZ(j) + CloudCover.CELL / 2;
                assertEquals(cover.cloudAt(x, z), cells.kind(i, j) != CloudCells.NONE);
                assertEquals(CloudCover.shade(cover.cellAt(x, z)), cells.shade(i, j), 0.5F / 255.0F);
                deck += cells.kind(i, j) == CloudCells.DECK ? 1 : 0;
                fair += cells.kind(i, j) == CloudCells.FAIR ? 1 : 0;
                if (cells.kind(i, j) == CloudCells.DECK) {
                    assertTrue(cells.shade(i, j) > 0.3F);
                }
                if (cells.kind(i, j) == CloudCells.FAIR) {
                    assertEquals(0.0F, cells.shade(i, j));
                }
            }
        }
        assertTrue(deck > 0, "the square reaches into the storm's deck: " + deck + " deck, " + fair + " fair");
        assertEquals(cells.kind(cells.cellX(1_400.0), cells.cellZ(30.0)), cells.kindAt(1_400.0, 30.0));
    }

    @Test
    void theDeckTakesTheStormsLobedOutline() {
        // The deck reaches out into each of the storm's lobes, past its ellipse, so from above it isn't a disc.
        CloudCover cover = new CloudCover(List.of(STILL), 5_000.0, 0.0, 0.0, SEED);
        int lobesPastTheEllipse = 0;
        for (Storm.Lobe lobe : STILL.lobes()) {
            double reach = Math.hypot(lobe.along(), lobe.across()) + 0.6 * lobe.radius();
            if (reach <= 1.05) {
                continue;
            }
            lobesPastTheEllipse++;
            double scale = reach / Math.hypot(lobe.along(), lobe.across());
            double x = lobe.along() * scale * STILL.majorAxis();
            double z = lobe.across() * scale * STILL.minorAxis();
            assertTrue(STILL.distance(x, z, 5_000.0) > 1.0, "past the ellipse");
            assertEquals(1.0, CloudCover.storminess(STILL.lobeDistance(x, z, 5_000.0)), "in the lobe's full cover");
            assertTrue(share(cover, x, z, 3) > 0.9, "in the lobe's deck");
        }
        assertTrue(lobesPastTheEllipse >= 2, "lobes past the ellipse: " + lobesPastTheEllipse);
    }

    private static final double REACH_BAND = 0.1;

    /** The share of cloud by reach into a storm's lobed outline, in bands of {@link #REACH_BAND}, out to past its halo. */
    private static double[] sharesByReach(CloudCover cover, Storm storm, double tick) {
        int bands = (int) Math.round((CloudCover.HALO + 0.4) / REACH_BAND);
        int[] cloud = new int[bands];
        int[] all = new int[bands];
        CloudCells cells = cover.around(0.0, 0.0, 450);
        for (int j = 0; j < cells.depth(); j++) {
            for (int i = 0; i < cells.width(); i++) {
                double x = cells.cellStartX(cells.firstCellX() + i) + CloudCover.CELL / 2;
                double z = cells.cellStartZ(cells.firstCellZ() + j) + CloudCover.CELL / 2;
                int band = (int) (storm.lobeDistance(x, z, tick) / REACH_BAND);
                if (band < bands) {
                    all[band]++;
                    cloud[band] += cells.kinds()[i + j * cells.width()] != CloudCells.NONE ? 1 : 0;
                }
            }
        }
        double[] shares = new double[bands];
        for (int band = 0; band < bands; band++) {
            shares[band] = cloud[band] / (double) Math.max(1, all[band]);
        }
        return shares;
    }

    private static boolean cloudy(CloudCells cells, int i, int j) {
        return cells.kinds()[i + j * cells.width()] != CloudCells.NONE;
    }

    /** The sizes of the square's clumps of cloud, joined through their sides. */
    static int[] clumpSizes(CloudCells cells) {
        int width = cells.width();
        boolean[] seen = new boolean[cells.kinds().length];
        java.util.List<Integer> sizes = new java.util.ArrayList<>();
        ArrayDeque<Integer> open = new ArrayDeque<>();
        for (int start = 0; start < seen.length; start++) {
            if (seen[start] || cells.kinds()[start] == CloudCells.NONE) {
                continue;
            }
            int size = 0;
            seen[start] = true;
            open.add(start);
            while (!open.isEmpty()) {
                int at = open.poll();
                size++;
                int x = at % width;
                int z = at / width;
                int[] beside = {x > 0 ? at - 1 : -1, x < width - 1 ? at + 1 : -1, z > 0 ? at - width : -1,
                        z < cells.depth() - 1 ? at + width : -1};
                for (int next : beside) {
                    if (next >= 0 && !seen[next] && cells.kinds()[next] != CloudCells.NONE) {
                        seen[next] = true;
                        open.add(next);
                    }
                }
            }
            sizes.add(size);
        }
        return sizes.stream().mapToInt(Integer::intValue).toArray();
    }
}
