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
     * (banks over the storms, thin scattered cloud elsewhere, carried by the wind), or the Layered clouds. Only while
     * Almanac draws the clouds: with LiteLights installed, LiteLights draws every kind and its own settings decide,
     * and this choice is kept as it is for when LiteLights is removed.
     */
    public CloudStyle clouds = CloudStyle.GROUPED;
    /** How many levels of sky the Layered clouds show, 1 to 4 (from 1.2.0). */
    public int cloudLevels = 4;
    /**
     * The Layered clouds' ordinary, fair-weather clouds (after 1.2.0), in whole percent, as Layered Clouds'
     * {@link FairClouds} has them: how much of the sky they cover, whether that is shared out over the levels shown,
     * how large the largest grow, how much sizes vary and how much of the low level is tall clouds.
     */
    public int cloudDensity = FairClouds.DEFAULTS.density();
    public boolean shareCloudDensity = FairClouds.DEFAULTS.shareDensity();
    public int largestClouds = FairClouds.DEFAULTS.largest();
    public int cloudSizeVariation = FairClouds.DEFAULTS.variation();
    public int tallClouds = FairClouds.DEFAULTS.tall();

    public static ClientConfig get() {
        if (current == null) {
            current = load();
        }
        return current;
    }

    /** The Layered clouds' fair-weather settings as this file has them. */
    public FairClouds fairClouds() {
        return new FairClouds(cloudDensity, shareCloudDensity, largestClouds, cloudSizeVariation, tallClouds);
    }

    public void setFairClouds(FairClouds fair) {
        cloudDensity = fair.density();
        shareCloudDensity = fair.shareDensity();
        largestClouds = fair.largest();
        cloudSizeVariation = fair.variation();
        tallClouds = fair.tall();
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
        // Through FairClouds, which puts each in its range.
        setFairClouds(fairClouds());
        version = defaults.version;
        _credits = ServerConfig.CREDITS;
        return this;
    }
}
