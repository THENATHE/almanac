package com.thenathe.almanac.weather;

import com.thenathe.almanac.api.Storm;
import com.thenathe.almanac.api.SubSeason;
import com.thenathe.almanac.api.Wind;
import java.util.EnumMap;
import java.util.Map;

/**
 * Version 3 of the storm maths, Almanac 1.2.0's. Released, so frozen: every number and every draw stays as it is,
 * in this order, or worlds that ran on it would get a different past.
 *
 * <p>The lattice, the draws and their order, the share of time under rain the era records and the wind are version
 * 2's ({@link StormMathsV2}). What changed is the storms themselves, so that a place is rained on less often than in
 * 1.0.0 at the same 25 %, and storms arrive already formed and travel rather than swell in place (user, 2026-12-02,
 * approving the planner's choices): radii 1.7 times version 1's (about 2.9 times the area), lives 1.6 times as long,
 * so far fewer are born; and each storm grows over a share of its life of its own ({@link Storm#growth}), 0.36 in
 * spring, summer and fall and 0.42 in winter, against 0.29 before, which lets most storms keep both edges moving their
 * way while they grow and shrink. As many storms are thunderstorms as when thunder came only full grown (each season's
 * share solved for its share of thunder in the rain as before), but each thunders from when it is half grown
 * ({@link #THUNDER_FROM}), so there is more thunder.
 */
final class StormMathsV3 implements StormMaths {
    static final int VERSION = 3;
    static final StormMathsV3 INSTANCE = new StormMathsV3();

    static final int DEFAULT_RAIN_SHARE = StormMathsV2.DEFAULT_RAIN_SHARE;
    /**
     * A thunderstorm thunders from when it is half grown, and on its way out until it has shrunk back to half, in the
     * inner half of its size at the moment (user, 2026-12-02: "lets just move it to starting thunder possibility when
     * it is 1/2 grown so that there is more duration with thunder"). The share of storms that are thunderstorms stays
     * as solved for full-grown thunder, so each thunderstorm simply thunders for longer.
     */
    static final double THUNDER_FROM = 0.5;

    static final int CELL = StormMathsV1.CELL;
    static final int DAY = StormMathsV1.DAY;
    /** A storm's own turn away from the wind, at most, in radians. */
    private static final double DRIFT_TURN = Math.toRadians(30.0);
    /** How far a storm's long axis may lie from straight across its path, in radians. */
    private static final double AXIS_TURN = Math.toRadians(35.0);
    private static final double WIND_SPEED = 0.07;
    private static final double WIND_GUST = 0.25;
    private static final int[] CLOUD_TOP = {200, 40};
    private static final int[] THUNDER_CLOUD_TOP = {250, 70};

    private final Map<SubSeason.Season, StormCharacter> characters = new EnumMap<>(SubSeason.Season.class);
    private final double reach;
    private final int longestLife;

    private StormMathsV3() {
        // Version 1's seasons with every radius 1.7 times as large and every life 1.6 times as long; stretch, speed
        // and thunder's share of the rain as they were. Each season grows over the share of life that lets most of
        // its storms keep both edges moving their way (winter's slow, wide storms need the most).
        characters.put(SubSeason.Season.SPRING,
                new StormCharacter("spring", 680, 2550, 3.0, 22_400, 64_000, 0.05, 0.10, 0.10, 0.36, THUNDER_FROM));
        characters.put(SubSeason.Season.SUMMER,
                new StormCharacter("summer", 510, 1870, 2.0, 12_800, 44_800, 0.06, 0.12, 0.18, 0.36, THUNDER_FROM));
        characters.put(SubSeason.Season.FALL,
                new StormCharacter("fall", 680, 2550, 3.0, 22_400, 64_000, 0.05, 0.10, 0.07, 0.36, THUNDER_FROM));
        characters.put(SubSeason.Season.WINTER,
                new StormCharacter("winter", 1020, 3060, 2.2, 38_400, 83_200, 0.04, 0.08, 0.02, 0.42, THUNDER_FROM));
        double furthest = 0.0;
        int longest = 0;
        for (StormCharacter character : characters.values()) {
            double travel = character.maxSpeed() * (1.0 + WIND_GUST) * character.maxLife();
            furthest = Math.max(furthest, travel + character.maxRadius() * Math.sqrt(character.maxStretch()));
            longest = Math.max(longest, character.maxLife());
        }
        reach = furthest;
        longestLife = longest;
    }

    @Override
    public int version() {
        return VERSION;
    }

    @Override
    public int cellSize() {
        return CELL;
    }

    @Override
    public int dayTicks() {
        return DAY;
    }

    @Override
    public double reach() {
        return reach;
    }

    @Override
    public double reach(SubSeason.Season season, double age) {
        return Math.min(reach, characters.get(season).reach(WIND_GUST, age));
    }

    @Override
    public int longestLife() {
        return longestLife;
    }

    @Override
    public StormCharacter character(SubSeason.Season season) {
        return characters.get(season);
    }

    @Override
    public boolean followsRainShare() {
        return true;
    }

    /** An era's share of time under rain as a part of 1; a share it doesn't record is the default. */
    static double rainShare(int percent) {
        return (percent > 0 ? percent : DEFAULT_RAIN_SHARE) / 100.0;
    }

    double density(SubSeason.Season season, int rainShare) {
        return characters.get(season).density(CELL, DAY, rainShare(rainShare));
    }

    double thunderChance(SubSeason.Season season, int rainShare) {
        return characters.get(season).thunderChance(rainShare(rainShare));
    }

    @Override
    public Storm[] cell(long seed, int i, int j, long day, SubSeason.Season season, int rainShare) {
        StormCharacter character = characters.get(season);
        double thunderChance = thunderChance(season, rainShare);
        Hashes.Draws cellDraws = new Hashes.Draws(Hashes.of(seed, VERSION, season.ordinal(), i, j, day));
        // A larger share draws more storms from the same draw, and storm n is the same storm whatever the count.
        int count = StormMathsV1.poisson(cellDraws.next(), density(season, rainShare));
        Storm[] storms = new Storm[count];
        for (int n = 0; n < count; n++) {
            long id = Hashes.of(seed, VERSION, i, j, day, n);
            storms[n] = storm(seed, id, i, j, day, character, thunderChance);
        }
        return storms;
    }

    private Storm storm(long seed, long id, int i, int j, long day, StormCharacter character, double thunderChance) {
        Hashes.Draws draws = new Hashes.Draws(id);
        double birthX = (i + draws.next()) * CELL;
        double birthZ = (j + draws.next()) * CELL;
        long birthTick = day * DAY + (long) Math.floor(draws.next() * DAY);
        double radius = character.minRadius() * StrictMath.pow(character.maxRadius() / character.minRadius(), draws.next());
        // Most storms are round or nearly so; a few are long fronts.
        double stretchDraw = draws.next();
        double stretch = 1.0 + (character.maxStretch() - 1.0) * stretchDraw * stretchDraw;
        int life = (int) Math.round(draws.between(character.minLife(), character.maxLife()));
        Wind wind = wind(seed, birthTick);
        double heading = wind.direction() + draws.between(-DRIFT_TURN, DRIFT_TURN);
        double speed = draws.between(character.minSpeed(), character.maxSpeed()) * (wind.speed() / WIND_SPEED);
        double angle = heading + Math.PI / 2.0 + draws.between(-AXIS_TURN, AXIS_TURN);
        float strength = (float) draws.between(0.35, 1.0);
        boolean thunder = draws.next() < thunderChance;
        int[] top = thunder ? THUNDER_CLOUD_TOP : CLOUD_TOP;
        int cloudTop = top[0] + (int) Math.floor(draws.next() * top[1]);
        float reachDraw = (float) draws.next();
        return new Storm(id, birthX, birthZ, birthTick, life, StrictMath.cos(heading) * speed, StrictMath.sin(heading) * speed,
                radius, stretch, angle, strength, thunder, cloudTop, reachDraw, character.growth(), character.thunderFrom());
    }

    @Override
    public Wind wind(long seed, double weatherTick) {
        return StormMathsV1.INSTANCE.wind(seed, weatherTick);
    }
}
