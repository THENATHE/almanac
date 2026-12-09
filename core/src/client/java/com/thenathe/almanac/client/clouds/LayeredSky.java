package com.thenathe.almanac.client.clouds;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.thenathe.almanac.api.AlmanacApi;
import com.thenathe.almanac.api.Storm;
import com.thenathe.almanac.client.ClientConfig;
import com.thenathe.almanac.internal.Services;
import com.thenathe.almanac.internal.WeatherView;
import com.thenathe.layeredclouds.FairClouds;
import com.thenathe.layeredclouds.LayeredBuild;
import com.thenathe.layeredclouds.LayeredBuilder;
import com.thenathe.layeredclouds.LayeredFade;
import com.thenathe.layeredclouds.LayeredField;
import com.thenathe.layeredclouds.LayeredInside;
import com.thenathe.layeredclouds.LayeredLevels;
import com.thenathe.layeredclouds.LayeredWeather;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Almanac's Layered clouds, when Almanac draws the clouds (LiteLights isn't installed, or is too old to draw them) and
 * the player chose them: levels of Fancy-style boxes with tall clouds that reach up through them as one shape, and
 * storm decks where Almanac's storms are, from Layered Clouds, the library LiteLights draws them from too.
 *
 * <ul>
 *   <li><b>Builds</b> every few seconds on two low-priority worker threads ({@code LayeredBuilder}), meshing only
 *   chunks whose cloud may have changed; boxes that appeared or went fade in or out with a dither, eased in and out,
 *   over three seconds for the weather and the camera and one for a settings row, and the first clouds fade in from
 *   an empty sky. A build made afresh (a jump, the world's weather seed arriving) fades in on the pixels the one it
 *   replaces fades out on ({@code LayeredFade}). The wind is an offset ({@link ClientClouds}'s drift), so drifting
 *   needs no build.</li>
 *   <li><b>The weather</b> is Almanac's: each storm near the camera as its deck, in its lobed outline at its size now,
 *   whole over its rain core and fraying past its edge, with tall dark bodies over a thunderstorm; with regional
 *   weather off, vanilla's rain closes a deck over the whole sky.</li>
 *   <li><b>Where it draws:</b> in vanilla's cloud pass, in vanilla's cloud colour and with vanilla's cloud fog
 *   ({@link LayeredDraw}). With Improved Transparency on, that pass draws into the clouds' own picture, which
 *   vanilla lays into the scene, so the Layered clouds draw there too (since 1.3.0, on Minecraft 26.4).</li>
 *   <li><b>Inside a cloud</b> vanilla's fog closes in as the camera crosses the cloud's face and takes the cloud's
 *   colour: clear a step outside, full a step in, as hard-faced boxes should be ({@code LayeredInside}), and crossing
 *   between builds with their fade.</li>
 * </ul>
 *
 * <p>No cloud shadows on the land: LiteLights draws those. Render thread only, but for the builds.
 */
public final class LayeredSky {
    /** A build at most this often, in game ticks. */
    private static final long BUILD_EVERY = 20L;
    /** A settings change waiting behind a slower fade has that fade end within this many seconds. */
    private static final double HURRY_SECONDS = 0.25;
    /** A camera this far from where the shown build was made gets a new build even while the world stands still. */
    private static final double MOVED_BLOCKS = 96.0;
    /** A camera this far from where the shown build was made is a jump: a new build at once, shown at once. */
    private static final double JUMP_BLOCKS = 600.0;
    /** The clouds fade out over this share of the reach, to its end. */
    private static final float FADE_SHARE = 0.15f;
    /** How far one sees deep inside a cloud, in blocks. */
    private static final float INSIDE_SIGHT = 48.0f;
    /** Within this many blocks of the clouds' heights the camera may be in one: both sides of each face are drawn. */
    private static final float AMONG_THE_CLOUDS = 12.0f;
    /** A storm's deck fades out by this part of the way to its outline; whole over its rain core. */
    private static final double DECK_OUTER = 1.12;
    /** Storms this far past the reach are asked for, so a large one whose middle is outside still reaches in. */
    private static final double STORMS_BEYOND_REACH = 2_600.0;
    /** The sky's pattern when the client doesn't know the world's weather seed. */
    private static final long FALLBACK_SEED = 0x4C41_5945_5245_44L;

    private static @Nullable ForkJoinPool workers;
    private static @Nullable LayeredBuilder builder;
    private static @Nullable LayeredDraw draw;
    private static @Nullable CompletableFuture<LayeredBuild> building;
    private static boolean buildingJump;
    private static double buildingSeconds = LayeredFade.CHANGE_SECONDS;
    private static @Nullable LayeredBuild ready;
    private static boolean readyJump;
    private static double readySeconds = LayeredFade.CHANGE_SECONDS;
    private static @Nullable LayeredBuild shown;
    /** On the clock, so a frozen or paused world still finishes its fades and a server running behind can't set them back. */
    private static final LayeredFade FADE = new LayeredFade();
    /** The build a build made afresh took over from, drawn fading out until the fade ends. */
    private static @Nullable LayeredBuild leaving;
    /** The build the shown one took over from as a change, for the veil inside a cloud while the change fades in. */
    private static @Nullable LayeredBuild changedFrom;
    private static long lastBuildTick = Long.MIN_VALUE;
    private static long builds;
    private static @Nullable Level builtLevel;
    private static long builtSeed;
    private static int builtLevels;
    private static int builtDetail;
    /** The fair-weather settings the last build was asked for: a change starts the next build at once, fading in. */
    private static @Nullable FairClouds builtFair;
    /** The sky changed in the same level while clouds were shown: the next build is made afresh and shown whole. */
    private static boolean newSky;
    private static boolean drawThisFrame;
    private static LayeredDraw.@Nullable Frame frame;
    private static float inside;
    private static int insideColour;
    // For the QA driver: what the builds have cost.
    private static volatile double lastBuildMillis;
    private static long prepareFrames;
    private static long prepareNanos;
    private static float lastFloorY;

    private LayeredSky() {
    }

    /** Whether Almanac draws the Layered clouds now: Almanac draws the clouds, and the player chose Layered. */
    public static boolean chosen() {
        return AlmanacCloudSettings.almanacDraws() && ClientConfig.get().clouds == CloudStyle.LAYERED;
    }

    /**
     * Before vanilla prepares its clouds each frame: takes up finished builds, starts the next when due, uploads a
     * slice, and works out what the shader needs. Returns whether the Layered clouds draw this frame, in vanilla's
     * place.
     */
    public static boolean prepare(int colour, float floorY, int range, Vec3 camera) {
        long started = System.nanoTime();
        drawThisFrame = false;
        lastFloorY = floorY;
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (!chosen() || level == null || level.dimension() != Level.OVERWORLD || ClientClouds.anotherModDraws()) {
            release();
            return false;
        }
        ensureResources();
        long seed = seed(level);
        int levels = ClientConfig.get().cloudLevels;
        int detail = ClientConfig.get().cloudDetail;
        if (level != builtLevel || seed != builtSeed) {
            if (level == builtLevel && shown != null) {
                // Another sky in the same level (the world's weather seed arriving after the first build): the clouds
                // shown stay until the new sky's first build is in, and fade out as it fades in.
                dropBuilds();
                newSky = true;
            } else {
                forget();
            }
            builtLevel = level;
            builtSeed = seed;
        }
        double driftX = ClientClouds.driftX();
        double driftZ = ClientClouds.driftZ();
        double cloudX = camera.x - driftX;
        double cloudZ = camera.z - driftZ;
        float reach = Math.max(256.0f, range * 16.0f);
        takeFinishedBuild();
        double seconds = System.nanoTime() / 1.0e9;
        LayeredDraw gpu = draw;
        if (leaving != null && !FADE.leaving(seconds)) {
            endLeaving();
        }
        if (ready != null && gpu != null) {
            takeOver(gpu, seconds);
        }
        long gameTick = level.getGameTime();
        LayeredBuild current = shown;
        double movedFromShown = current == null ? Double.MAX_VALUE : Math.hypot(cloudX - current.cameraX(), cloudZ - current.cameraZ());
        boolean jump = movedFromShown > JUMP_BLOCKS;
        FairClouds fair = ClientConfig.get().fairClouds();
        boolean settingsChanged = current != null
            && (builtFair != null && !builtFair.sameSky(fair, levels) || levels != builtLevels || detail != builtDetail);
        if (settingsChanged) {
            // The screen should answer: a slow weather fade still running ends soon, so the change can show.
            FADE.hurry(seconds, HURRY_SECONDS);
        }
        // The game time can step back (a server running behind sends an earlier one every second): that only makes a
        // build due, nothing shown is dropped.
        boolean due = gameTick - lastBuildTick >= BUILD_EVERY || gameTick < lastBuildTick || movedFromShown > MOVED_BLOCKS || settingsChanged;
        if (building == null && ready == null && (due || jump || newSky)) {
            builtFair = fair;
            builtLevels = levels;
            builtDetail = detail;
            buildingSeconds = settingsChanged ? LayeredFade.SETTINGS_SECONDS : LayeredFade.CHANGE_SECONDS;
            startBuild(level, seed, levels, fair, detail, cloudX, cloudZ, camera, floorY, reach, driftX, driftZ,
                jump || current == null || newSky);
            lastBuildTick = gameTick;
            newSky = false;
        }
        current = shown;
        if (current == null || gpu == null) {
            prepareNanos += System.nanoTime() - started;
            prepareFrames++;
            return true;
        }
        double floor = floorY - camera.y;
        boolean among = camera.y > floorY - AMONG_THE_CLOUDS
            && camera.y < floorY + LayeredLevels.stormTopSteps(levels) * LayeredLevels.STEP + AMONG_THE_CLOUDS;
        frame = new LayeredDraw.Frame(current.originX() + driftX - camera.x, floor, current.originZ() + driftZ - camera.z, colour,
            FADE.change(seconds), reach * (1.0f - FADE_SHARE), reach, among, FADE.whole(seconds), 0.0f);
        LayeredBuild old = leaving;
        LayeredDraw.Frame leavingFrame = old == null ? null
            : new LayeredDraw.Frame(old.originX() + driftX - camera.x, floor, old.originZ() + driftZ - camera.z, colour, 1.0f,
                reach * (1.0f - FADE_SHARE), reach, among, 1.0f, FADE.leavingFrom(seconds));
        boolean drawable = gpu.prepare(frame, leavingFrame);
        // The veil inside a cloud, crossing from the build taken over from (or an empty sky) as the shown one fades in.
        float shownShare = FADE.change(seconds) * FADE.whole(seconds);
        if (shownShare >= 1.0f) {
            changedFrom = null;
        }
        inside = LayeredInside.amount(old != null ? old : changedFrom, current, shownShare, cloudX, camera.y - floorY, cloudZ);
        insideColour = colour;
        drawThisFrame = drawable;
        prepareNanos += System.nanoTime() - started;
        prepareFrames++;
        return true;
    }

    /**
     * Uploads a slice of the waiting build and, once all of it is in and the shown build's own fade has ended (at once
     * with nothing shown or after a jump), shows it: fading in from an empty sky if nothing was shown, over the old build
     * if it was made afresh, or as a change from it. The shown build stays until then.
     */
    private static void takeOver(LayeredDraw gpu, double seconds) {
        boolean atOnce = shown == null || readyJump;
        if (!gpu.uploading()) {
            if (leaving != null) {
                if (!atOnce) {
                    // The back buffer still holds the build fading out; this one goes up once it has gone.
                    return;
                }
                endLeaving();
            }
            gpu.begin(ready);
        }
        if (!FADE.mayTakeOver(gpu.uploadSome(atOnce), atOnce, seconds)) {
            return;
        }
        LayeredFade.Takeover how = shown == null ? LayeredFade.Takeover.FIRST
            : readyJump ? LayeredFade.Takeover.WHOLE : LayeredFade.Takeover.CHANGE;
        double fadeSeconds = switch (how) {
            case FIRST -> LayeredFade.FIRST_SECONDS;
            case WHOLE -> LayeredFade.WHOLE_SECONDS;
            case CHANGE -> readySeconds;
        };
        boolean keepLeaving = how == LayeredFade.Takeover.WHOLE;
        gpu.swap(keepLeaving);
        leaving = keepLeaving ? shown : null;
        changedFrom = how == LayeredFade.Takeover.CHANGE ? shown : null;
        shown = ready;
        ready = null;
        FADE.tookOver(how, seconds, fadeSeconds);
    }

    private static void endLeaving() {
        leaving = null;
        if (draw != null) {
            draw.endLeaving();
        }
    }

    /** In vanilla's cloud pass: draws the Layered clouds; vanilla's own are then not drawn. */
    public static void draw(RenderPass pass) {
        LayeredDraw gpu = draw;
        LayeredDraw.Frame now = frame;
        if (drawThisFrame && gpu != null && now != null) {
            gpu.draw(pass, now.bothSides());
        }
    }

    /**
     * Vanilla's fog: inside a cloud it closes in toward the cloud's colour. Each distance moves from its own value by the
     * veil, so none jumps where the veil begins outside a face.
     */
    public static void adjustFog(FogData fog) {
        if (!drawThisFrame || inside <= 0.001f) {
            return;
        }
        fog.environmentalStart = closeIn(fog.environmentalStart, INSIDE_SIGHT * 0.25f, inside);
        fog.environmentalEnd = closeIn(fog.environmentalEnd, INSIDE_SIGHT, inside);
        fog.renderDistanceStart = closeIn(fog.renderDistanceStart, INSIDE_SIGHT * 0.5f, inside);
        fog.renderDistanceEnd = closeIn(fog.renderDistanceEnd, INSIDE_SIGHT, inside);
        fog.skyEnd = closeIn(fog.skyEnd, INSIDE_SIGHT, inside);
        fog.cloudEnd = closeIn(fog.cloudEnd, INSIDE_SIGHT, inside);
        float red = ((insideColour >> 16) & 255) / 255.0f * 0.85f;
        float green = ((insideColour >> 8) & 255) / 255.0f * 0.85f;
        float blue = (insideColour & 255) / 255.0f * 0.85f;
        float weight = inside * 0.8f;
        fog.color.set(Mth.lerp(weight, fog.color.x, red), Mth.lerp(weight, fog.color.y, green), Mth.lerp(weight, fog.color.z, blue),
            fog.color.w);
    }

    /**
     * A fog distance moved toward its value deep inside a cloud by the veil, never further than it was. The veil blends
     * the fog's thickness (one over the distance), not the distance: blending a few hundred blocks of sight toward 48
     * leaves the view clear until the veil is nearly whole, so the fog would land all at once a few blocks past the face.
     */
    static float closeIn(float distance, float inCloud, float veil) {
        if (distance <= inCloud || inCloud <= 0.0f) {
            return Math.min(distance, Mth.lerp(veil, distance, inCloud));
        }
        return 1.0f / Mth.lerp(veil, 1.0f / distance, 1.0f / inCloud);
    }

    /** The weather of the build's tick, in cloud space: Almanac's storms, or vanilla's rain as an overcast. */
    static LayeredWeather weather(Level level, Vec3 camera, float reach, double driftX, double driftZ) {
        if (!AlmanacApi.regionalWeather(level)) {
            float rain = level.getRainLevel(1.0f);
            float thunder = level.getThunderLevel(1.0f);
            return LayeredWeather.of(rain, 0.6f + 0.3f * thunder, List.of());
        }
        OptionalDouble tick = AlmanacApi.weatherTick(level, 0.0f);
        if (tick.isEmpty()) {
            return LayeredWeather.CLEAR;
        }
        List<Storm> storms = AlmanacApi.stormsNear(level, camera.x, camera.z, reach + STORMS_BEYOND_REACH);
        LayeredWeather weather = LayeredWeather.of(0.0f, 0.0f, areas(storms, tick.getAsDouble(), driftX, driftZ));
        // A mature storm's towers lean, and its anvil spreads, the way the prevailing wind carries the clouds.
        return AlmanacApi.prevailingWind(level, tick.getAsDouble())
            .map(wind -> weather.withWind(wind.velocityX(), wind.velocityZ()))
            .orElse(weather);
    }

    /** Almanac's storms as the library's storm areas at a weather tick, in cloud space. */
    static List<LayeredWeather.StormArea> areas(List<Storm> storms, double weatherTick, double driftX, double driftZ) {
        List<LayeredWeather.StormArea> areas = new ArrayList<>(storms.size());
        for (Storm storm : storms) {
            double size = storm.size(weatherTick);
            if (size <= 0.0) {
                continue;
            }
            List<LayeredWeather.Lobe> lobes = storm.lobes().stream()
                .map(lobe -> new LayeredWeather.Lobe(lobe.along(), lobe.across(), lobe.radius())).toList();
            boolean thundering = storm.thunder() && size >= storm.thunderFrom();
            areas.add(new LayeredWeather.StormArea(storm.id(), storm.centreX(weatherTick) - driftX, storm.centreZ(weatherTick) - driftZ,
                storm.angle(), storm.majorAxis() * size, storm.minorAxis() * size, Storm.RAIN_CORE, DECK_OUTER, 1.0f,
                0.35f + 0.65f * storm.strength(), thundering, lobes));
        }
        return areas;
    }

    private static void startBuild(ClientLevel level, long seed, int levels, FairClouds fair, int detail, double cloudX, double cloudZ,
                                   Vec3 camera, float floorY, float reach, double driftX, double driftZ, boolean afresh) {
        LayeredBuilder current = builder;
        ForkJoinPool pool = workers;
        if (current == null || pool == null) {
            return;
        }
        long number = ++builds;
        Vec3 at = camera;
        buildingJump = afresh;
        building = CompletableFuture.supplyAsync(() -> {
            long started = System.nanoTime();
            LayeredWeather weather = weather(level, at, reach, driftX, driftZ);
            LayeredBuild build = current.build(new LayeredBuilder.Request(LayeredField.skySeed(seed), levels, weather, cloudX, cloudZ, reach,
                number, afresh, false, fair, detail, at.y - floorY));
            lastBuildMillis = (System.nanoTime() - started) / 1.0e6;
            return build;
        }, pool);
    }

    private static void takeFinishedBuild() {
        CompletableFuture<LayeredBuild> running = building;
        if (running == null || !running.isDone()) {
            return;
        }
        building = null;
        LayeredBuild build;
        try {
            build = running.join();
        } catch (RuntimeException failed) {
            return;
        }
        if (build.changed() || shown == null || buildingJump) {
            ready = build;
            readyJump = buildingJump;
            readySeconds = buildingSeconds;
        }
    }

    /** The weather seed the client was sent, so everyone in a world sees the same clouds. */
    private static long seed(Level level) {
        WeatherView view = Services.hasWeather() ? Services.weather().view(level) : null;
        return view == null ? FALLBACK_SEED : view.record().seed();
    }

    private static void ensureResources() {
        if (workers == null) {
            workers = new ForkJoinPool(2, pool -> {
                ForkJoinWorkerThread thread = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
                thread.setName("Almanac layered clouds");
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            }, null, false);
        }
        if (builder == null) {
            builder = new LayeredBuilder(workers);
        }
        if (draw == null) {
            draw = new LayeredDraw();
        }
    }

    /** Drops every build, the shown one too (a new level); the next prepare builds afresh. */
    private static void forget() {
        dropBuilds();
        endLeaving();
        FADE.reset();
        shown = null;
        changedFrom = null;
        newSky = false;
    }

    /** Drops the builds under way and waiting (their sky changed); the shown one stays until the next is in. */
    private static void dropBuilds() {
        if (building != null) {
            building.cancel(false);
            building = null;
        }
        if (draw != null) {
            draw.dropPending();
        }
        ready = null;
        lastBuildTick = Long.MIN_VALUE;
        // A build still running would hand back chunks of the old sky as a change.
        builder = workers == null ? null : new LayeredBuilder(workers);
    }

    private static void release() {
        inside = 0.0f;
        frame = null;
        if (workers == null && draw == null) {
            return;
        }
        forget();
        builder = null;
        if (draw != null) {
            draw.close();
            draw = null;
        }
        if (workers != null) {
            workers.shutdownNow();
            workers = null;
        }
        builtLevel = null;
    }

    /** What the Layered clouds are doing and have cost, for the QA driver. */
    public static String describe() {
        LayeredBuild current = shown;
        LayeredDraw gpu = draw;
        String state;
        if (!chosen()) {
            state = "off";
        } else if (ClientClouds.anotherModDraws()) {
            state = "aside";
        } else {
            state = current == null ? "waiting" : "drawn";
        }
        String text = String.format(Locale.ROOT, "layered %s, %d builds, last %.1f ms, %d faces drawn, inside %.2f, floor %.1f, "
                + "prepare %.4f ms a frame over %d frames", state, builds, lastBuildMillis, gpu == null ? 0 : gpu.drawnFaces(), inside,
            lastFloorY, prepareFrames == 0 ? 0.0 : prepareNanos / 1.0e6 / prepareFrames, prepareFrames);
        prepareFrames = 0;
        prepareNanos = 0;
        return text;
    }
}
