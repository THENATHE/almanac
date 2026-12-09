package com.thenathe.almanac.client.clouds;

import com.thenathe.almanac.client.ClientConfig;
import com.thenathe.layeredclouds.FairClouds;
import com.thenathe.layeredclouds.LayeredChunks;
import com.thenathe.layeredclouds.LayeredLevels;
import com.thenathe.layeredclouds.SharedCloudSettings;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Almanac's own cloud settings in the registry both mods share (Layered Clouds' {@link SharedCloudSettings}), at the
 * lowest priority: with LiteLights installed (and new enough to register), LiteLights draws the clouds and its
 * settings decide; Almanac's screen then shows and changes LiteLights' through the registry, and Almanac's own saved
 * choice in {@code almanac-client.json} stays as it is for when LiteLights is removed.
 */
public final class AlmanacCloudSettings implements SharedCloudSettings.Holder {
    static final String OWNER = "almanac";
    private static final AlmanacCloudSettings INSTANCE = new AlmanacCloudSettings();

    private AlmanacCloudSettings() {
    }

    /** Registers Almanac's settings as the client starts. */
    public static void register() {
        SharedCloudSettings.register(INSTANCE, 0);
    }

    /** Whether Almanac draws the clouds: no other mod that draws them has registered. */
    public static boolean almanacDraws() {
        SharedCloudSettings.Holder owner = SharedCloudSettings.owner();
        return owner == null || owner.owner().equals(OWNER);
    }

    @Override
    public String owner() {
        return OWNER;
    }

    @Override
    public List<String> kinds() {
        return Arrays.stream(CloudStyle.values()).map(style -> style.name().toLowerCase(Locale.ROOT)).toList();
    }

    @Override
    public String kind() {
        return ClientConfig.get().clouds.name().toLowerCase(Locale.ROOT);
    }

    @Override
    public void setKind(String kind) {
        for (CloudStyle style : CloudStyle.values()) {
            if (style.name().equalsIgnoreCase(kind)) {
                ClientConfig.get().clouds = style;
                ClientConfig.save();
                SharedCloudSettings.changed();
                return;
            }
        }
    }

    @Override
    public int levels() {
        return ClientConfig.get().cloudLevels;
    }

    @Override
    public void setLevels(int levels) {
        ClientConfig.get().cloudLevels = Math.clamp(levels, 1, LayeredLevels.MOST_LEVELS);
        ClientConfig.save();
        SharedCloudSettings.changed();
    }

    @Override
    public FairClouds fairClouds() {
        return ClientConfig.get().fairClouds();
    }

    @Override
    public void setFairClouds(FairClouds fairClouds) {
        ClientConfig.get().setFairClouds(fairClouds);
        ClientConfig.save();
        SharedCloudSettings.changed();
    }

    @Override
    public boolean keepsDetail() {
        return true;
    }

    @Override
    public int detail() {
        return ClientConfig.get().cloudDetail;
    }

    @Override
    public void setDetail(int detail) {
        ClientConfig.get().cloudDetail = Math.clamp(detail, LayeredChunks.LEAST_DETAIL, LayeredChunks.MOST_DETAIL);
        ClientConfig.save();
        SharedCloudSettings.changed();
    }
}
