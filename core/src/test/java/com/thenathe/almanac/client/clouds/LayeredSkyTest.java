package com.thenathe.almanac.client.clouds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thenathe.almanac.api.Storm;
import com.thenathe.layeredclouds.LayeredWeather;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Almanac's storms as Layered Clouds' storm areas: where the storm is now, less the wind's drift; its size now; its
 * lobed outline; and thunder only once it has grown to where it thunders.
 */
class LayeredSkyTest {
    /** A thunderstorm moving east, 20,000 ticks long, growing over a fifth of its life, thundering from half grown. */
    private static final Storm THUNDERSTORM = new Storm(41L, 1_000.0, -500.0, 0L, 20_000, 0.05, 0.0, 1_200.0, 1.6,
            0.7, 0.9F, true, 230, 0.5F, 0.2, 0.5);

    @Test
    void aStormIsPlacedWhereItIsNowInCloudSpace() {
        double tick = 6_000.0;
        LayeredWeather.StormArea area = LayeredSky.areas(List.of(THUNDERSTORM), tick, 120.0, -40.0).getFirst();
        assertEquals(THUNDERSTORM.id(), area.id());
        assertEquals(THUNDERSTORM.centreX(tick) - 120.0, area.centreX(), 1e-9);
        assertEquals(THUNDERSTORM.centreZ(tick) + 40.0, area.centreZ(), 1e-9);
        assertEquals(THUNDERSTORM.angle(), area.angle(), 1e-12);
        assertEquals(THUNDERSTORM.majorAxis(), area.longAxis(), 1e-9, "full grown");
        assertEquals(THUNDERSTORM.minorAxis(), area.shortAxis(), 1e-9);
        assertEquals(Storm.RAIN_CORE, area.inner(), 1e-12, "the deck is whole over the rain core");
        assertEquals(THUNDERSTORM.lobes().size(), area.lobes().size());
        for (int i = 0; i < area.lobes().size(); i++) {
            Storm.Lobe lobe = THUNDERSTORM.lobes().get(i);
            LayeredWeather.Lobe copied = area.lobes().get(i);
            assertEquals(lobe.along(), copied.along(), 0.0);
            assertEquals(lobe.across(), copied.across(), 0.0);
            assertEquals(lobe.radius(), copied.radius(), 0.0);
        }
    }

    @Test
    void aGrowingStormIsItsSizeNowAndThundersOnlyFromHalfGrown() {
        // A tenth of the way through its life it is half grown; a little before, it is not yet.
        double halfGrown = 2_000.0;
        LayeredWeather.StormArea young = LayeredSky.areas(List.of(THUNDERSTORM), halfGrown - 100.0, 0.0, 0.0).getFirst();
        LayeredWeather.StormArea grown = LayeredSky.areas(List.of(THUNDERSTORM), halfGrown + 100.0, 0.0, 0.0).getFirst();
        assertEquals(THUNDERSTORM.majorAxis() * THUNDERSTORM.size(halfGrown - 100.0), young.longAxis(), 1e-9);
        assertFalse(young.thunder(), "not yet thundering while under half grown");
        assertTrue(grown.thunder(), "thundering from half grown");
    }

    @Test
    void aStormNotAliveGivesNoArea() {
        assertTrue(LayeredSky.areas(List.of(THUNDERSTORM), 25_000.0, 0.0, 0.0).isEmpty());
        assertTrue(LayeredSky.areas(List.of(THUNDERSTORM), -10.0, 0.0, 0.0).isEmpty());
    }

    @Test
    void theDeckCoversTheStormAndNotTheSkyFarFromIt() {
        double tick = 8_000.0;
        LayeredWeather weather = LayeredWeather.of(0.0f, 0.0f, LayeredSky.areas(List.of(THUNDERSTORM), tick, 300.0, 300.0));
        LayeredWeather.Sample sample = new LayeredWeather.Sample();
        weather.sample(THUNDERSTORM.centreX(tick) - 300.0, THUNDERSTORM.centreZ(tick) - 300.0, sample);
        assertTrue(sample.deck > 0.9f, "a whole deck over the storm's middle: " + sample.deck);
        assertTrue(sample.thunder > 0.0f, "tall dark bodies over a thunderstorm");
        weather.sample(THUNDERSTORM.centreX(tick) + 8_000.0, THUNDERSTORM.centreZ(tick), sample);
        assertEquals(0.0f, sample.deck, "clear sky far from it");
    }

    @Test
    void theFogClosesInAsTheVeilGrowsAndNeverJumps() {
        float far = 512.0f;
        float inCloud = 48.0f;
        assertEquals(far, LayeredSky.closeIn(far, inCloud, 0.0f), 1e-3f, "no veil, no change");
        assertEquals(inCloud, LayeredSky.closeIn(far, inCloud, 1.0f), 1e-3f, "the whole veil, the sight inside a cloud");
        // A quarter of the veil (at a cloud's face) already brings the fog within a few cloud widths, not near the far end.
        assertTrue(LayeredSky.closeIn(far, inCloud, 0.25f) < 160.0f, "closed in at the face");
        float before = far;
        for (int step = 1; step <= 1_000; step++) {
            float now = LayeredSky.closeIn(far, inCloud, step / 1_000.0f);
            assertTrue(now <= before, "only closer as the veil grows");
            assertTrue(before - now < 0.02f * far, "no jump between neighbouring veils: " + (before - now));
            before = now;
        }
        assertEquals(20.0f, LayeredSky.closeIn(20.0f, inCloud, 0.6f), 0.0f, "a fog already nearer stays where it is");
    }
}
