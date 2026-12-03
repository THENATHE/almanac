package com.thenathe.almanac.client.clouds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thenathe.almanac.api.Storm;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Almanac's own clouds: thin scattered cloud in fair weather, a nearly solid deck over a storm that frays at its edge,
 * an outline that travels with the storm, and cells laid out the way vanilla's renderer reads them.
 */
class CloudCoverTest {
    private static final long SEED = 12345L;
    /** A still storm at the origin, full grown from tick 1,000 to 9,000, 1,500 blocks across its radius. */
    private static final Storm STILL = new Storm(7L, 0.0, 0.0, 0L, 10_000, 0.0, 0.0, 1_500.0, 1.0, 0.0, 0.8F, false,
            220, 0.5F, 0.1, 1.0);

    /** The share of cells with cloud in a square of the given half-side around a place. */
    private static double share(CloudCover cover, double x, double z, int cells) {
        int cloud = 0;
        int all = 0;
        for (int i = -cells; i <= cells; i++) {
            for (int j = -cells; j <= cells; j++) {
                all++;
                cloud += cover.cloudAt(x + (i + 0.5) * CloudCover.CELL, z + (j + 0.5) * CloudCover.CELL) ? 1 : 0;
            }
        }
        return cloud / (double) all;
    }

    @Test
    void fairWeatherIsThinScatteredCloud() {
        CloudCover cover = new CloudCover(List.of(), 5_000.0, 0.0, 0.0, SEED);
        double share = share(cover, 40_000.0, -20_000.0, 120);
        System.out.printf("fair weather: %.1f %% of the sky%n", share * 100);
        assertTrue(share > 0.05 && share < 0.2, "a tenth of the sky or so: " + share);
    }

    @Test
    void underAStormTheDeckIsNearlySolidAndFraysAtTheEdge() {
        CloudCover cover = new CloudCover(List.of(STILL), 5_000.0, 0.0, 0.0, SEED);
        double core = share(cover, 0.0, 0.0, 40);
        double edge = share(cover, 1_500.0 * CloudCover.FRAY / 2 + 750.0, 0.0, 8);
        double beyond = share(cover, 4_000.0, 0.0, 40);
        System.out.printf("under the storm %.1f %%, at its edge %.1f %%, beyond its halo %.1f %%%n", core * 100,
                edge * 100, beyond * 100);
        assertTrue(core > 0.95, "a deck over the storm: " + core);
        assertTrue(edge > beyond && edge < core, "the edge frays");
        assertTrue(beyond < 0.2, "fair weather again past the halo: " + beyond);
    }

    @Test
    void aStormsCloudTravelsWithIt() {
        Storm moving = new Storm(9L, 0.0, 0.0, 0L, 40_000, 0.1, 0.0, 800.0, 2.0, 0.4, 0.6F, false, 220, 0.5F, 0.1, 1.0);
        CloudCover early = new CloudCover(List.of(moving), 10_000.0, 0.0, 0.0, SEED);
        CloudCover later = new CloudCover(List.of(moving), 20_000.0, 0.0, 0.0, SEED);
        // 10,000 ticks at 0.1 blocks a tick: a thousand blocks east, the same frayed outline.
        int same = 0;
        int all = 0;
        for (int i = -90; i <= 90; i++) {
            for (int j = -90; j <= 90; j++) {
                double x = (i + 0.5) * CloudCover.CELL;
                double z = (j + 0.5) * CloudCover.CELL;
                if (early.cloudAt(x, z) && moving.distance(x, z, 10_000.0) <= CloudCover.FRAY) {
                    all++;
                    same += later.cloudAt(x + 1_000.0, z) ? 1 : 0;
                }
            }
        }
        // Where the frayed edge meets fair-weather cloud, the fair-weather part stays with the wind, not the storm.
        assertTrue(same > 0.9 * all, same + " of " + all);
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
        int x = Math.floorMod(100, side);
        int z = Math.floorMod(100, side);
        long middle = cells[x + z * side];
        assertTrue(middle != 0L);
        assertEquals(0xFFFFFFFFL, middle >>> 4, "a cloud cell's colour is vanilla's white");
    }

    @Test
    void theCellsOtherModsAreGivenAreTheRenderersCells() {
        // The renderer's grid is the API's grid moved by whole cells: the same cells, the same answers.
        CloudCover cover = new CloudCover(List.of(STILL), 5_000.0, 37.5, -20.25, SEED);
        com.thenathe.almanac.api.CloudCells cells = cover.around(1_400.0, 30.0, 40);
        assertEquals(37.5, cells.originX());
        int deck = 0;
        int fair = 0;
        for (int j = cells.firstCellZ(); j < cells.firstCellZ() + cells.depth(); j++) {
            for (int i = cells.firstCellX(); i < cells.firstCellX() + cells.width(); i++) {
                double x = cells.cellStartX(i) + CloudCover.CELL / 2;
                double z = cells.cellStartZ(j) + CloudCover.CELL / 2;
                assertEquals(cover.cloudAt(x, z), cells.kind(i, j) != com.thenathe.almanac.api.CloudCells.NONE);
                deck += cells.kind(i, j) == com.thenathe.almanac.api.CloudCells.DECK ? 1 : 0;
                fair += cells.kind(i, j) == com.thenathe.almanac.api.CloudCells.FAIR ? 1 : 0;
                if (cells.kind(i, j) == com.thenathe.almanac.api.CloudCells.DECK) {
                    assertTrue(cells.shade(i, j) > 0.3F);
                }
                if (cells.kind(i, j) == com.thenathe.almanac.api.CloudCells.FAIR) {
                    assertEquals(0.0F, cells.shade(i, j));
                }
            }
        }
        assertTrue(deck > 0 && fair > 0, "the square crosses the storm's edge: " + deck + " deck, " + fair + " fair");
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
            assertEquals(com.thenathe.almanac.api.CloudCells.DECK, CloudCover.kind(cover.cellAt(x, z)), "in the lobe's deck");
        }
        assertTrue(lobesPastTheEllipse >= 2, "lobes past the ellipse: " + lobesPastTheEllipse);
    }
}
