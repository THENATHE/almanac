package com.thenathe.almanac.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thenathe.almanac.api.Storm;
import com.thenathe.almanac.api.SubSeason;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A storm's lobed cloud outline: always over the rain core, never past 1.6 of the ellipse, not an ellipse itself, the
 * same for the same storm, and growing and shrinking with the storm.
 */
class LobesTest {
    private static List<Storm> aYearOfStorms() {
        List<Storm> storms = new ArrayList<>();
        for (SubSeason.Season season : SubSeason.Season.values()) {
            for (int i = -10; i < 10; i++) {
                for (int day = 0; day < 20; day++) {
                    for (Storm storm : StormMathsV3.INSTANCE.cell(Worlds.SEED, i, 4, day, season, 25)) {
                        storms.add(storm);
                    }
                }
            }
        }
        return storms;
    }

    /** A point at a distance (a part of the full-grown ellipse) and a direction in the storm's own frame, in the world. */
    private static double[] at(Storm storm, double tick, double reach, double turn) {
        double along = reach * Math.cos(turn) * storm.majorAxis() * storm.size(tick);
        double across = reach * Math.sin(turn) * storm.minorAxis() * storm.size(tick);
        double cos = Math.cos(storm.angle());
        double sin = Math.sin(storm.angle());
        return new double[] {storm.centreX(tick) + along * cos - across * sin, storm.centreZ(tick) + along * sin + across * cos};
    }

    private static double fullGrown(Storm storm) {
        return storm.birthTick() + storm.lifeTicks() / 2.0;
    }

    @Test
    void theOutlineCoversTheRainCoreAndStaysWithinReach() {
        List<Storm> storms = aYearOfStorms();
        assertTrue(storms.size() > 200, "storms: " + storms.size());
        double widest = 0.0;
        double narrowest = Double.MAX_VALUE;
        int lobed = 0;
        for (Storm storm : storms) {
            double stormWidest = 0.0;
            double stormNarrowest = Double.MAX_VALUE;
            List<Storm.Lobe> lobes = storm.lobes();
            assertTrue(lobes.size() >= 3 && lobes.size() <= Storm.MOST_LOBES);
            assertEquals(lobes, storm.lobes(), "the same storm, the same outline");
            double tick = fullGrown(storm);
            for (int step = 0; step < 72; step++) {
                double turn = step * Math.PI / 36;
                for (double reach = 0.0; reach <= Storm.RAIN_CORE; reach += 0.1) {
                    double[] place = at(storm, tick, reach, turn);
                    // Inside 0.8 of the way to the outline, so Almanac's deck, not only its frayed edge, is over the rain.
                    assertTrue(storm.lobeDistance(place[0], place[1], tick) <= 0.8, "rain core at " + reach);
                }
                double[] beyond = at(storm, tick, Storm.LOBE_REACH + 0.01, turn);
                assertTrue(!storm.inOutline(beyond[0], beyond[1], tick), "nothing past the reach");
                double edge = 0.0;
                while (edge < 2.0) {
                    double[] place = at(storm, tick, edge + 0.01, turn);
                    if (!storm.inOutline(place[0], place[1], tick)) {
                        break;
                    }
                    edge += 0.01;
                }
                stormWidest = Math.max(stormWidest, edge);
                stormNarrowest = Math.min(stormNarrowest, edge);
            }
            widest = Math.max(widest, stormWidest);
            narrowest = Math.min(narrowest, stormNarrowest);
            lobed += stormWidest - stormNarrowest > 0.15 ? 1 : 0;
        }
        System.out.printf("the outline reaches %.2f to %.2f of the full-grown ellipse; %d of %d storms vary by more than "
                + "0.15 round their outline%n", narrowest, widest, lobed, storms.size());
        assertTrue(lobed > 0.9 * storms.size(), "lobes and bays, not an ellipse");
    }

    @Test
    void theOutlineGrowsAndShrinksWithTheStorm() {
        for (Storm storm : aYearOfStorms().subList(0, 50)) {
            double grown = fullGrown(storm);
            double growing = storm.birthTick() + storm.lifeTicks() * storm.growth() / 2.0;
            double[] near = at(storm, grown, 1.1, 0.7);
            double[] halfway = at(storm, growing, 1.1, 0.7);
            assertEquals(storm.lobeDistance(near[0], near[1], grown), storm.lobeDistance(halfway[0], halfway[1], growing),
                    1e-9);
        }
    }
}
