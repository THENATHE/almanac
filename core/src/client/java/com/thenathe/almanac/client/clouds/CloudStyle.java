package com.thenathe.almanac.client.clouds;

/**
 * How this computer draws clouds ({@code ClientConfig.clouds}) while Almanac draws them: with LiteLights installed,
 * LiteLights draws every kind and its own settings decide ({@code AlmanacCloudSettings}). Saved by name, so a choice
 * added later doesn't move the others, and a name this Almanac doesn't know reads as the default.
 */
public enum CloudStyle {
    /** Vanilla's one even layer, as without Almanac. */
    VANILLA,
    /**
     * Vanilla's cloud layer gathered where the weather is: Minecraft's clumps, larger, running together towards a storm
     * into a whole deck over it.
     */
    GROUPED,
    /**
     * Levels of Fancy-style boxes with tall clouds that reach up through them as one shape and storm decks where the
     * storms are (Layered Clouds, shared with LiteLights; from 1.2.0).
     */
    LAYERED
}
