package com.thenathe.almanac.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.thenathe.almanac.client.clouds.CloudStyle;
import com.thenathe.almanac.client.settings.Accent;
import com.thenathe.almanac.client.settings.SettingsStyle;
import com.thenathe.almanac.config.ServerConfig;
import com.thenathe.almanac.config.SettingsFile;
import com.thenathe.layeredclouds.FairClouds;
import com.thenathe.layeredclouds.LayeredChunks;
import com.thenathe.layeredclouds.LayeredLevels;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/**
 * This client's own choices, in {@code config/almanac-client.json}. Field names are part of the file, so they never
 * change; a file from an older version fills its missing fields from the defaults. A file that doesn't read is set
 * aside before anything saves over it ({@link SettingsFile}).
 */
public final class ClientConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String FILE_NAME = "almanac-client.json";
    private static final SettingsFile<ClientConfig> FILE = new SettingsFile<>(
            () -> FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME), ClientConfig::fromJson, ClientConfig::toJson);

    public static final int MIN_REDRAW_SECTIONS = 1;
    public static final int MAX_REDRAW_SECTIONS = 512;

    private static ClientConfig current;

    public int version = 1;
    public String _credits = ServerConfig.CREDITS;

    // How the settings screen looks. House is the default; the Minecraft look stays one click away.
    public SettingsStyle style = SettingsStyle.HOUSE;
    public boolean lightMode = false;
    public Accent accent = Accent.GREEN;

    /** Colours change a little every day; off, they change in twelve steps, one per sub-season. */
    public boolean colourBlending = true;
    /** Sections with grass or leaves redrawn per tick after a colour change. */
    public int redrawSectionsPerTick = 24;

    /**
     * How Almanac draws the clouds (from 1.2.0): vanilla's one even layer, vanilla's layer grouped where the weather is
     * (vanilla-like clumps twice vanilla's size, closing into a deck over the storms, carried by the wind), or the
     * Layered clouds. Only while Almanac draws the clouds: with LiteLights installed, LiteLights draws every kind and its
     * own settings decide, and this choice is kept as it is for when LiteLights is removed.
     */
    public CloudStyle clouds = CloudStyle.GROUPED;
    /** How many levels of sky the Layered clouds show, 1 to 4 (from 1.2.0). */
    public int cloudLevels = 4;
    /**
     * The Layered clouds' ordinary, fair-weather clouds (after 1.2.0), in whole percent, as Layered Clouds'
     * {@link FairClouds} has them: how much of the sky they cover, whether that is shared out over the levels shown,
     * how large the largest grow, how much sizes vary, how much of the low level is tall clouds and (after 1.2.1) how
     * often the sky opens into clear patches. Read with Layered Clouds 1.4.0's meaning (1.3.0's sizes, drawn with
     * rounded shapes), so a file saved at 1.2.1's defaults gets the larger largest clouds and the rounded shapes as it
     * stands, and Layered Clouds 1.0.0's sizes still give its sky exactly; a file without Clear patches takes its default.
     */
    public int cloudDensity = FairClouds.ONE_FOUR_DEFAULTS.density();
    public boolean shareCloudDensity = FairClouds.ONE_FOUR_DEFAULTS.shareDensity();
    public int largestClouds = FairClouds.ONE_FOUR_DEFAULTS.largest();
    public int cloudSizeVariation = FairClouds.ONE_FOUR_DEFAULTS.variation();
    public int tallClouds = FairClouds.ONE_FOUR_DEFAULTS.tall();
    public int clearPatches = FairClouds.ONE_FOUR_DEFAULTS.clearPatches();
    /**
     * How far out the Layered clouds keep their full-size boxes, in percent (after 1.2.2; Layered Clouds 1.4.0's
     * detail): a file without it draws as every earlier version did.
     */
    public int cloudDetail = LayeredChunks.DEFAULT_DETAIL;

    public static ClientConfig get() {
        if (current == null) {
            current = load();
        }
        return current;
    }

    /** The Layered clouds' fair-weather settings as this file has them. */
    public FairClouds fairClouds() {
        return new FairClouds(cloudDensity, shareCloudDensity, largestClouds, cloudSizeVariation, tallClouds, clearPatches)
            .withShapes(FairClouds.Shapes.ONE_FOUR);
    }

    /** Takes fair-weather settings; Clear patches only from settings that keep one. */
    public void setFairClouds(FairClouds fair) {
        cloudDensity = fair.density();
        shareCloudDensity = fair.shareDensity();
        largestClouds = fair.largest();
        cloudSizeVariation = fair.variation();
        tallClouds = fair.tall();
        if (fair.keepsClearPatches()) {
            clearPatches = fair.clearPatches();
        }
    }

    public static Path file() {
        return FILE.path();
    }

    private static ClientConfig load() {
        return FILE.readOr(ClientConfig::new);
    }

    public static void save() {
        FILE.save(get());
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    /** Reads settings from the file's text and puts every value in range; returns null for text that isn't JSON. */
    public static ClientConfig fromJson(String json) {
        try {
            ClientConfig read = GSON.fromJson(json, ClientConfig.class);
            return read == null ? null : read.validated();
        } catch (JsonParseException invalid) {
            return null;
        }
    }

    /** Gson leaves fields an older file lacks, and names it doesn't know, as null. */
    ClientConfig validated() {
        ClientConfig defaults = new ClientConfig();
        if (style == null) {
            style = defaults.style;
        }
        if (accent == null) {
            accent = defaults.accent;
        }
        if (clouds == null) {
            clouds = defaults.clouds;
        }
        redrawSectionsPerTick = Math.clamp(redrawSectionsPerTick, MIN_REDRAW_SECTIONS, MAX_REDRAW_SECTIONS);
        cloudLevels = Math.clamp(cloudLevels, 1, LayeredLevels.MOST_LEVELS);
        cloudDetail = Math.clamp(cloudDetail, LayeredChunks.LEAST_DETAIL, LayeredChunks.MOST_DETAIL);
        // Through FairClouds, which puts each in its range.
        setFairClouds(fairClouds());
        version = defaults.version;
        _credits = ServerConfig.CREDITS;
        return this;
    }
}
