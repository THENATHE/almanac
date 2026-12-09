package com.thenathe.almanac.api;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.OptionalDouble;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

/**
 * The growth calls Vanilla+ Features' catch-up asks for (since 1.3.0). It finds them by name and exact type through
 * the public lookup rather than linking against Almanac, so the names and types are checked here the way it looks
 * them up: a rename would quietly turn its use of them off.
 */
class GrowthApiTest {
    private static final String API = "com.thenathe.almanac.api.AlmanacApi";

    @Test
    void theCallsAreFoundTheWayVanillaPlusLooksThemUp() throws Throwable {
        Class<?> api = Class.forName(API);
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        MethodHandle catchesUp = lookup.findStatic(api, "catchesUpGrowth", MethodType.methodType(boolean.class));
        MethodHandle rateOver = lookup.findStatic(api, "growthRateOver",
            MethodType.methodType(OptionalDouble.class, Level.class, BlockPos.class, long.class));
        assertFalse((boolean) catchesUp.invokeExact(), "Almanac leaves plant catch-up to the caller");
        OptionalDouble rate = (OptionalDouble) rateOver.invokeExact((Level) null, (BlockPos) null, 24_000L);
        assertTrue(rate.isEmpty(), "Almanac changes no growth rate, so vanilla's applies");
    }

    @Test
    void theRateNeverThrows() {
        BlockPos pos = new BlockPos(10, 64, -30);
        for (long ticks : new long[] {Long.MIN_VALUE, -1L, 0L, 1L, 24_000L, Long.MAX_VALUE}) {
            OptionalDouble rate = AlmanacApi.growthRateOver(null, pos, ticks);
            assertTrue(rate.isEmpty() || rate.getAsDouble() >= 0.0, ticks + " ticks");
        }
    }
}
