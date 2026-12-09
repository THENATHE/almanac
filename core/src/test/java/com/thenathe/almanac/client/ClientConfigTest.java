package com.thenathe.almanac.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.thenathe.almanac.client.clouds.CloudStyle;
import com.thenathe.almanac.client.settings.Accent;
import com.thenathe.almanac.client.settings.SettingsStyle;
import com.thenathe.layeredclouds.FairClouds;
import com.thenathe.layeredclouds.LayeredChunks;
import org.junit.jupiter.api.Test;

class ClientConfigTest {
    @Test
    void defaultsBlendColoursAndUseTheHouseLook() {
        ClientConfig defaults = ClientConfig.fromJson("{}");
        assertTrue(defaults.colourBlending);
        assertEquals(24, defaults.redrawSectionsPerTick);
        assertEquals(SettingsStyle.HOUSE, defaults.style);
        assertTrue(defaults._credits.contains("Idea by Fabric Seasons"));
    }

    @Test
    void valuesAreKeptInRange() {
        assertEquals(ClientConfig.MIN_REDRAW_SECTIONS, ClientConfig.fromJson("{\"redrawSectionsPerTick\": 0}").redrawSectionsPerTick);
        assertEquals(ClientConfig.MAX_REDRAW_SECTIONS, ClientConfig.fromJson("{\"redrawSectionsPerTick\": 99999}").redrawSectionsPerTick);
        assertEquals(1, ClientConfig.fromJson("{\"cloudLevels\": 0}").cloudLevels);
        assertEquals(4, ClientConfig.fromJson("{\"cloudLevels\": 9}").cloudLevels);
        assertEquals(LayeredChunks.LEAST_DETAIL, ClientConfig.fromJson("{\"cloudDetail\": 1}").cloudDetail);
        assertEquals(LayeredChunks.MOST_DETAIL, ClientConfig.fromJson("{\"cloudDetail\": 5000}").cloudDetail);
    }

    @Test
    void aFileFromBeforeLayeredKeepsItsCloudsAndGetsFourLevels() {
        // Almanac 1.1.x wrote clouds as VANILLA or GROUPED and had no levels.
        ClientConfig grouped = ClientConfig.fromJson("{\"clouds\": \"GROUPED\", \"colourBlending\": false}");
        assertEquals(CloudStyle.GROUPED, grouped.clouds);
        assertEquals(4, grouped.cloudLevels);
        assertFalse(grouped.colourBlending);
        assertEquals(CloudStyle.VANILLA, ClientConfig.fromJson("{\"clouds\": \"VANILLA\"}").clouds);
        assertEquals(CloudStyle.LAYERED, ClientConfig.fromJson("{\"clouds\": \"LAYERED\", \"cloudLevels\": 2}").clouds);
    }

    @Test
    void aFileFrom120KeepsItsCloudsAndTakesTheDefaultDensityAndSizes() {
        // Almanac 1.2.0 wrote the clouds and their levels, and nothing of their density or sizes.
        ClientConfig read = ClientConfig.fromJson("{\"clouds\": \"LAYERED\", \"cloudLevels\": 2, \"colourBlending\": false}");
        assertEquals(CloudStyle.LAYERED, read.clouds);
        assertEquals(2, read.cloudLevels);
        assertFalse(read.colourBlending);
        assertEquals(FairClouds.ONE_FOUR_DEFAULTS, read.fairClouds());
    }

    @Test
    void aFileFrom121KeepsItsRowsAsSavedAndTakesTheDefaultClearPatches() {
        // Almanac 1.2.1 wrote all five rows, here at their defaults; they stay what was saved and read with 1.4.0's meaning.
        ClientConfig read = ClientConfig.fromJson("{\"clouds\": \"LAYERED\", \"cloudDensity\": 100, \"shareCloudDensity\": true, "
            + "\"largestClouds\": 200, \"cloudSizeVariation\": 60, \"tallClouds\": 50}");
        assertEquals(200, read.largestClouds);
        assertEquals(50, read.tallClouds);
        assertEquals(FairClouds.ONE_FOUR_DEFAULTS.clearPatches(), read.clearPatches);
        assertEquals(FairClouds.ONE_FOUR_DEFAULTS, read.fairClouds());
        assertTrue(read.fairClouds().rounded());
        // Settings from a LiteLights built before Layered Clouds 1.3.0 have no Clear patches: Almanac's own is kept.
        read.clearPatches = 70;
        read.setFairClouds(new FairClouds(80, true, 150, 40, 30));
        assertEquals(80, read.cloudDensity);
        assertEquals(70, read.clearPatches);
    }

    @Test
    void theDensityAndSizesAreKeptInRangeAndSavedByName() {
        ClientConfig wild = ClientConfig.fromJson("{\"cloudDensity\": 5000, \"largestClouds\": 1, \"cloudSizeVariation\": -4, \"tallClouds\": 99, "
            + "\"clearPatches\": 400}");
        assertEquals(new FairClouds(FairClouds.MOST_DENSITY, true, FairClouds.LEAST_LARGEST, 0, FairClouds.MOST_TALL, FairClouds.MOST_CLEAR_PATCHES)
            .withShapes(FairClouds.Shapes.ONE_FOUR), wild.fairClouds());
        ClientConfig config = ClientConfig.fromJson("{}");
        FairClouds chosen = new FairClouds(40, false, 250, 15, 65, 10);
        config.setFairClouds(chosen);
        String saved = config.toJson();
        assertTrue(saved.contains("\"cloudDensity\": 40") && saved.contains("\"shareCloudDensity\": false"), saved);
        assertEquals(chosen.withShapes(FairClouds.Shapes.ONE_FOUR), ClientConfig.fromJson(saved).fairClouds());
    }

    @Test
    void aFileFrom122TakesTheDefaultDetailAndTheRoundedShapes() {
        // Almanac 1.2.2 wrote every fair-weather row and no detail.
        ClientConfig read = ClientConfig.fromJson("{\"clouds\": \"LAYERED\", \"cloudLevels\": 3, \"cloudDensity\": 100, "
            + "\"shareCloudDensity\": true, \"largestClouds\": 200, \"cloudSizeVariation\": 60, \"tallClouds\": 50, \"clearPatches\": 30}");
        assertEquals(3, read.cloudLevels);
        assertEquals(LayeredChunks.DEFAULT_DETAIL, read.cloudDetail);
        assertEquals(FairClouds.ONE_FOUR_DEFAULTS, read.fairClouds());
        // Layered Clouds 1.0.0's sizes, with no clear patches, keep its sky.
        read.setFairClouds(new FairClouds(50, false, 100, 0, 20, 0));
        assertFalse(read.fairClouds().rounded());
        read.cloudDetail = 175;
        assertEquals(175, ClientConfig.fromJson(read.toJson()).cloudDetail);
    }

    @Test
    void aFileFromAnotherVersionKeepsWhatItCan() {
        ClientConfig read = ClientConfig.fromJson("""
                {"colourBlending": false, "style": "SPARKLY", "accent": "ORANGE", "somethingNew": 3}""");
        assertFalse(read.colourBlending, "known settings survive");
        assertEquals(Accent.ORANGE, read.accent);
        assertEquals(SettingsStyle.HOUSE, read.style, "an unknown look falls back to the default");
    }

    @Test
    void savedTextReadsBackTheSame() {
        ClientConfig config = ClientConfig.fromJson("{}");
        config.colourBlending = false;
        config.redrawSectionsPerTick = 64;
        config.lightMode = true;
        assertEquals(config.toJson(), ClientConfig.fromJson(config.toJson()).toJson());
        assertNull(ClientConfig.fromJson("not json {"));
    }
}
