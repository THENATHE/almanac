package com.thenathe.almanac.internal;

import com.thenathe.almanac.api.CloudCells;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/** The client's side of Almanac's own clouds, for {@code AlmanacApi.cloudCells}: installed by core's client half. */
public interface Clouds {
    /** The cells within {@code radius} cells of a block position, or null where Almanac's clouds have none. */
    @Nullable CloudCells around(Level level, double x, double z, int radius);
}
