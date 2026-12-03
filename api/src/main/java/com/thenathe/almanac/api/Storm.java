package com.thenathe.almanac.api;

/**
 * One storm of Almanac's regional weather (since 0.4.0): a cloud shaped like an ellipse that is born somewhere,
 * grows, drifts in a straight line at a steady speed, holds, shrinks and is gone. Everything about it is fixed when it
 * is born, so where it is at any moment follows from these numbers alone: {@link #centreX} and {@link #centreZ} place
 * it at any tick, partial ticks included, with no further data.
 *
 * <p>Times are weather ticks ({@link AlmanacApi#weatherTick}): the game time, less any time the weather stood still
 * because the {@code advance_weather} game rule was off. Positions are in blocks.
 *
 * <p>The shape at full size is an ellipse with semi-axes {@link #majorAxis} (along {@link #angle}) and
 * {@link #minorAxis}; its area is that of a circle of {@link #radius}. It grows from nothing over the first
 * {@link #growth} of its life and shrinks back over the last, so its size at a moment is {@link #size} times that.
 * Rain or snow falls in the inner {@link #RAIN_CORE} of it (the rest is a shield of cloud), and a thunderstorm
 * thunders in the inner {@link #THUNDER_CORE} of its size at the moment, once it has grown to {@link #thunderFrom}
 * (full grown, before 1.2.0). Nothing falls and no thunder is heard above its
 * {@link #cloudTop}.
 *
 * @param id        the same storm has the same id on the server and every client, for as long as it lives
 * @param birthX    where its centre is at {@code birthTick}
 * @param birthZ    where its centre is at {@code birthTick}
 * @param birthTick the weather tick it is born at, with no size
 * @param lifeTicks how long it lives, in ticks
 * @param velocityX how far its centre moves a tick, in blocks
 * @param velocityZ how far its centre moves a tick, in blocks
 * @param radius    the radius of a circle of its full-grown area, in blocks
 * @param stretch   how much longer the ellipse is than it is wide, 1 or more: a front is long and thin
 * @param angle     the direction of its long axis, in radians from east (+X) towards south (+Z)
 * @param strength  how heavy its rain or snow is, 0 to 1
 * @param thunder   whether it is a thunderstorm
 * @param cloudTop  the block height of the top of its cloud
 * @param reach     its draw against the rain shares, 0 to 1: it brings rain or snow to a climate whose share this
 *                  sub-season is more than {@code reach * 100} percent, and passes over the others dry
 * @param growth    the part of its life it takes to grow, and again to shrink at the end, above 0 and at most 0.5
 *                  (since 1.2.0; {@link #GROWTH} for every storm before it, and for those born on version 1 or 2 of
 *                  the storm maths)
 * @param thunderFrom how far grown, as a part of full grown, a thunderstorm must be to thunder: from it as it grows
 *                  until it has shrunk back below it (since 1.2.0; 1, full grown only, for every storm before it, for
 *                  those born on version 1 or 2 of the storm maths and for those placed by {@code /weather})
 * @since 0.4.0
 */
public record Storm(long id, double birthX, double birthZ, long birthTick, int lifeTicks, double velocityX,
                    double velocityZ, double radius, double stretch, double angle, float strength, boolean thunder,
                    int cloudTop, float reach, double growth, double thunderFrom) {
    /** How far out, as a part of the cloud's size, rain or snow falls. */
    public static final double RAIN_CORE = 0.8;
    /** How far out a thunderstorm thunders while it is full grown. */
    public static final double THUNDER_CORE = 0.5;
    /**
     * The part of its life a storm takes to grow, and again to shrink at the end, for the storms of Almanac 0.4.0 to
     * 1.1.x (and those placed by {@code /weather}); from 1.2.0 each storm has its own, {@link #growth}. Chosen so the
     * typical storm of its time grew no faster than it moved: while it grows its back edge then never creeps against
     * the wind, and while it shrinks its front edge never falls back, so a storm reads as one that arrives and passes
     * rather than one that swells in place. Measured on a year of storms in Almanac's calibration test.
     */
    public static final double GROWTH = 0.29;

    /** A storm that grows over {@link #GROWTH} of its life, as every storm did before 1.2.0. */
    public Storm(long id, double birthX, double birthZ, long birthTick, int lifeTicks, double velocityX,
                 double velocityZ, double radius, double stretch, double angle, float strength, boolean thunder,
                 int cloudTop, float reach) {
        this(id, birthX, birthZ, birthTick, lifeTicks, velocityX, velocityZ, radius, stretch, angle, strength, thunder,
                cloudTop, reach, GROWTH, 1.0);
    }

    /** The weather tick it is gone at. */
    public long endTick() {
        return birthTick + lifeTicks;
    }

    public boolean aliveAt(double tick) {
        return tick >= birthTick && tick < endTick();
    }

    /** How far through its life it is at {@code tick}: 0 at birth, 1 at its end. */
    public double phase(double tick) {
        return Math.clamp((tick - birthTick) / lifeTicks, 0.0, 1.0);
    }

    /** Its size at {@code tick} as a part of full grown: growing from 0, holding at 1, shrinking back to 0. */
    public double size(double tick) {
        double phase = phase(tick);
        if (!aliveAt(tick)) {
            return 0.0;
        }
        if (phase < growth) {
            return phase / growth;
        }
        if (phase > 1.0 - growth) {
            return (1.0 - phase) / growth;
        }
        return 1.0;
    }

    /** Whether it is full grown at {@code tick}, the only time a thunderstorm thunders. */
    public boolean fullGrown(double tick) {
        double phase = phase(tick);
        return aliveAt(tick) && phase >= growth && phase <= 1.0 - growth;
    }

    public double centreX(double tick) {
        return birthX + velocityX * (tick - birthTick);
    }

    public double centreZ(double tick) {
        return birthZ + velocityZ * (tick - birthTick);
    }

    /** The long semi-axis at full size, in blocks. */
    public double majorAxis() {
        return radius * Math.sqrt(stretch);
    }

    /** The short semi-axis at full size, in blocks. */
    public double minorAxis() {
        return radius / Math.sqrt(stretch);
    }

    /**
     * How far a column is from the storm's centre at {@code tick}, measured in its full-grown ellipse: 0 at the
     * centre and 1 on the edge of the full-grown cloud. The cloud covers the column while this is at most
     * {@link #size}, and rain falls there while it is at most {@code RAIN_CORE * size}.
     */
    public double distance(double x, double z, double tick) {
        double dx = x - centreX(tick);
        double dz = z - centreZ(tick);
        double cos = StrictMath.cos(angle);
        double sin = StrictMath.sin(angle);
        double along = (dx * cos + dz * sin) / majorAxis();
        double across = (-dx * sin + dz * cos) / minorAxis();
        return Math.sqrt(along * along + across * across);
    }

    /** Whether the cloud covers a column at {@code tick}. */
    public boolean covers(double x, double z, double tick) {
        double size = size(tick);
        return size > 0.0 && distance(x, z, tick) <= size;
    }

    /** Whether rain or snow from it falls on a column at {@code tick} (below its cloud top). */
    public boolean rainsOn(double x, double z, double tick) {
        double size = size(tick);
        return size > 0.0 && distance(x, z, tick) <= RAIN_CORE * size;
    }

    /** Whether it thunders over a column at {@code tick}. */
    public boolean thundersOn(double x, double z, double tick) {
        double size = size(tick);
        return thunder && size > 0.0 && size >= thunderFrom && distance(x, z, tick) <= THUNDER_CORE * size;
    }

    /**
     * One lobe of the storm's cloud outline (since 1.2.0), in the storm's own frame, where its full-grown ellipse is the
     * unit circle: {@code along} its long axis (in {@link #majorAxis}), {@code across} it (in {@link #minorAxis}), and a
     * {@code radius} in the same units. At a tick the lobe is an ellipse shaped like the storm's: its centre is
     * {@code size(tick) * along * majorAxis} along the long axis and {@code size(tick) * across * minorAxis} across it
     * from the storm's centre, and its semi-axes are {@code size(tick) * radius} times the storm's.
     */
    public record Lobe(double along, double across, double radius) {
    }

    /** At most this many lobes. */
    public static final int MOST_LOBES = 4;
    /** The outline never reaches further than this from the centre, as a part of the full-grown ellipse. */
    public static final double LOBE_REACH = 1.6;

    /**
     * The storm's cloud outline as a few overlapping lobes (since 1.2.0), so a storm seen from above isn't a plain
     * ellipse: a heart that covers the rain core and somewhat more, and two or three lobes bulging out from it, with bays
     * between. Worked out from the storm's {@link #id} alone, so the same storm has the same outline on the server and
     * every client, for its whole life, and nothing about it is saved. The union of the lobes always covers the rain
     * core ({@link #RAIN_CORE} of the ellipse) and never reaches past {@link #LOBE_REACH} of it. Only the cloud's shape:
     * rain, snow and thunder stay on the ellipse ({@link #rainsOn}, {@link #thundersOn}).
     */
    public java.util.List<Lobe> lobes() {
        long state = id ^ 0x4C4F_4245_534CL;
        java.util.List<Lobe> lobes = new java.util.ArrayList<>(MOST_LOBES);
        // The heart: a little off centre, and large enough that its inner 0.8 still covers the rain core.
        double heartTurn = 2.0 * Math.PI * unit(state = mix(state));
        double heartOff = 0.04 * unit(state = mix(state));
        double heartRadius = 1.06 + 0.08 * unit(state = mix(state));
        lobes.add(new Lobe(heartOff * StrictMath.cos(heartTurn), heartOff * StrictMath.sin(heartTurn), heartRadius));
        int outer = 2 + (unit(state = mix(state)) < 0.5 ? 1 : 0);
        double turn = 2.0 * Math.PI * unit(state = mix(state));
        for (int lobe = 0; lobe < outer; lobe++) {
            // Spread round the heart, each turned a little at random, so the bays between them differ.
            double at = turn + 2.0 * Math.PI * (lobe + 0.35 * unit(state = mix(state))) / outer;
            double out = 0.8 + 0.25 * unit(state = mix(state));
            double radius = Math.min(LOBE_REACH - out, 0.45 + 0.1 * unit(state = mix(state)));
            lobes.add(new Lobe(out * StrictMath.cos(at), out * StrictMath.sin(at), radius));
        }
        return lobes;
    }

    /**
     * How far a column is inside the storm's lobed outline at {@code tick} (since 1.2.0): the least, over the lobes, of
     * its distance from the lobe's centre over the lobe's radius, so at most 1 inside the outline and 0 at a lobe's
     * centre; {@link Double#POSITIVE_INFINITY} while the storm isn't alive.
     */
    public double lobeDistance(double x, double z, double tick) {
        double size = size(tick);
        if (size <= 0.0) {
            return Double.POSITIVE_INFINITY;
        }
        double dx = x - centreX(tick);
        double dz = z - centreZ(tick);
        double cos = StrictMath.cos(angle);
        double sin = StrictMath.sin(angle);
        double along = (dx * cos + dz * sin) / (majorAxis() * size);
        double across = (-dx * sin + dz * cos) / (minorAxis() * size);
        double nearest = Double.POSITIVE_INFINITY;
        for (Lobe lobe : lobes()) {
            double a = along - lobe.along();
            double b = across - lobe.across();
            nearest = Math.min(nearest, Math.sqrt(a * a + b * b) / lobe.radius());
        }
        return nearest;
    }

    /** Whether the storm's lobed cloud outline covers a column at {@code tick} (since 1.2.0). */
    public boolean inOutline(double x, double z, double tick) {
        return lobeDistance(x, z, tick) <= 1.0;
    }

    private static long mix(long state) {
        state += 0x9E37_79B9_7F4A_7C15L;
        long z = state;
        z = (z ^ (z >>> 30)) * 0xBF58_476D_1CE4_E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D0_49BB_1331_11EBL;
        return z ^ (z >>> 31);
    }

    private static double unit(long hash) {
        return (hash >>> 11) * 0x1.0p-53;
    }
}
