package com.thenathe.almanac.client.clouds;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.thenathe.almanac.Almanac;
import com.thenathe.layeredclouds.LayeredBuild;
import com.thenathe.layeredclouds.LayeredFaces;
import com.thenathe.layeredclouds.LayeredLevels;
import java.nio.ByteBuffer;
import java.util.Optional;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * The Layered clouds on the GPU when Almanac draws them: the faces of the shown build and the next one in two texel
 * buffers (the next going up a slice a frame), the uniform, and the draw, in vanilla's cloud pass. While a build made
 * afresh fades in over the one it replaced, the second buffer holds the old one, drawn fading out on the other pixels
 * (Layered Clouds' LayeredFade), and nothing new goes up until it has gone.
 *
 * <p>The clouds are drawn in two passes over the same faces with the same shader. The first writes only depth, so
 * each pixel keeps the nearest face of any cloud; the second blends the colour of exactly that face over the picture.
 * That is how vanilla's Fancy clouds look (one translucent surface, the far side of a cloud never showing through its
 * near side) without sorting every face. Back faces are culled unless the camera is among the clouds' heights.
 * Render thread only.
 */
final class LayeredDraw implements AutoCloseable {
    /** How much of a build goes up in one frame. */
    private static final int SLICE_BYTES = 1024 * 1024;
    /** Each level's opacity, from the low one up: the high thin levels are fainter. */
    private static final float[] OPACITY = {0.88f, 0.82f, 0.74f, 0.62f};

    private static final BindGroupLayout LAYOUT = BindGroupLayout.builder()
        .withUniform("AlmanacLayeredInfo", UniformType.UNIFORM_BUFFER)
        .withUniform("AlmanacLayeredFaces", UniformType.TEXEL_BUFFER, GpuFormat.RG32_UINT)
        .build();
    private static final RenderPipeline DEPTH = pipeline("depth", true, true);
    private static final RenderPipeline DEPTH_BOTH_SIDES = pipeline("depth_both_sides", true, false);
    private static final RenderPipeline COLOUR = pipeline("colour", false, true);
    private static final RenderPipeline COLOUR_BOTH_SIDES = pipeline("colour_both_sides", false, false);
    private static final int INFO_SIZE = new Std140SizeCalculator().putVec4().putVec4().putVec4().putVec4().putVec4().putVec4().putVec4()
        .get();

    private final MappableRingBuffer info = new MappableRingBuffer(() -> "Almanac layered clouds info",
        GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, INFO_SIZE);
    private final MappableRingBuffer leavingInfo = new MappableRingBuffer(() -> "Almanac layered clouds info, leaving",
        GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, INFO_SIZE);
    private @Nullable GpuBuffer front;
    private @Nullable GpuBuffer back;
    private int frontFaces;
    /** How many faces the back buffer holds of the build being faded out, or 0 when it holds none. */
    private int leavingFaces;
    /** Whether this frame draws the leaving build too, as {@link #prepare} found. */
    private boolean drawLeaving;
    private @Nullable ByteBuffer staging;
    private @Nullable LayeredBuild pending;
    private int uploadedFaces;

    private static RenderPipeline pipeline(String name, boolean depthPass, boolean cull) {
        ColorTargetState target = depthPass
            ? new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_NONE)
            : new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR);
        // The colour pass draws only the face the depth pass kept: reversed depth, so nearer is greater.
        DepthStencilState depth = depthPass ? DepthStencilState.DEFAULT : new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false);
        return RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath(Almanac.MOD_ID, "pipeline/layered_clouds_" + name))
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.FOG)
            .withBindGroupLayout(LAYOUT)
            .withVertexShader(Identifier.fromNamespaceAndPath(Almanac.MOD_ID, "clouds/layered"))
            .withFragmentShader(Identifier.fromNamespaceAndPath(Almanac.MOD_ID, "clouds/layered"))
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .withCull(cull)
            .withColorTargetState(target)
            .withDepthStencilState(depth)
            .build();
    }

    /** Starts uploading a build's faces into the back buffer; a build still fading out there is let go. */
    void begin(LayeredBuild build) {
        leavingFaces = 0;
        pending = build;
        uploadedFaces = 0;
        long needed = Math.max(LayeredFaces.BYTES, (long) build.faceCount() * LayeredFaces.BYTES);
        if (back == null || back.size() < needed) {
            if (back != null) {
                back.close();
            }
            // Room to grow, so a sky filling in doesn't reallocate every build.
            long size = Math.max(needed + needed / 2, 64L * 1024L);
            back = RenderSystem.getDevice().createBuffer(() -> "Almanac layered cloud faces",
                GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, size);
        }
    }

    boolean uploading() {
        return pending != null;
    }

    /**
     * Uploads the next slice of the pending build; true once all of it is in the back buffer.
     *
     * @param all the rest at once (the first build, or after a jump, when nothing else is drawn)
     */
    boolean uploadSome(boolean all) {
        LayeredBuild build = pending;
        GpuBuffer target = back;
        if (build == null || target == null) {
            return true;
        }
        if (staging == null) {
            staging = MemoryUtil.memAlloc(SLICE_BYTES);
        }
        int facesPerSlice = SLICE_BYTES / LayeredFaces.BYTES;
        int[] faces = build.faces();
        while (uploadedFaces < build.faceCount()) {
            int count = Math.min(facesPerSlice, build.faceCount() - uploadedFaces);
            staging.clear();
            staging.asIntBuffer().put(faces, uploadedFaces * LayeredFaces.WORDS, count * LayeredFaces.WORDS);
            staging.limit(count * LayeredFaces.BYTES);
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(
                target.slice((long) uploadedFaces * LayeredFaces.BYTES, (long) count * LayeredFaces.BYTES), staging);
            uploadedFaces += count;
            if (!all) {
                break;
            }
        }
        return uploadedFaces >= build.faceCount();
    }

    /**
     * Draws the uploaded build from now on; the old buffer takes the next build, or, when {@code keepLeaving}, keeps the
     * old build to be drawn fading out until {@link #endLeaving}.
     */
    void swap(boolean keepLeaving) {
        LayeredBuild build = pending;
        if (build == null) {
            return;
        }
        GpuBuffer old = front;
        leavingFaces = keepLeaving && old != null ? frontFaces : 0;
        front = back;
        back = old;
        frontFaces = build.faceCount();
        pending = null;
        uploadedFaces = 0;
    }

    /** Lets go of an upload that won't be shown (a jump made it stale). */
    void dropPending() {
        pending = null;
        uploadedFaces = 0;
    }

    /** The build fading out has gone: the back buffer is free for the next. */
    void endLeaving() {
        leavingFaces = 0;
    }

    int drawnFaces() {
        return frontFaces + leavingFaces;
    }

    /**
     * What the shader needs this frame.
     *
     * @param originX  the shown build's origin, camera-relative (the wind's drift included)
     * @param floorY   the floor, camera-relative
     * @param colour   vanilla's cloud colour now (ARGB), which follows the time of day and the weather
     * @param progress the shown change's progress, 0..1
     * @param fadeFrom where the reach's fade starts, in blocks from the camera across the ground
     * @param shownUnder the build shows on pixels whose dither is under this (1: all of them)
     * @param shownFrom  and at or over this (0: all of them)
     */
    record Frame(double originX, double floorY, double originZ, int colour, float progress, float fadeFrom, float fadeTo,
                 boolean bothSides, float shownUnder, float shownFrom) {
    }

    /**
     * Before vanilla's cloud pass opens: writes the frame's uniforms (the shown build's, and the leaving one's while it
     * fades out) and makes room for their indices (neither can be done while a render pass is open). Returns whether
     * there is anything to draw.
     */
    boolean prepare(Frame frame, @Nullable Frame leaving) {
        if (front == null || frontFaces == 0) {
            return false;
        }
        writeInfo(info, frame);
        drawLeaving = leaving != null && leavingFaces > 0 && back != null;
        if (drawLeaving) {
            writeInfo(leavingInfo, leaving);
        }
        RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(6 * Math.max(frontFaces, drawLeaving ? leavingFaces : 0));
        return true;
    }

    private void writeInfo(MappableRingBuffer ring, Frame frame) {
        ring.rotate();
        try (GpuBufferSlice.MappedView view = ring.currentBuffer().map(false, true)) {
            Std140Builder builder = Std140Builder.intoBuffer(view.data())
                .putVec4((float) frame.originX(), (float) frame.floorY(), (float) frame.originZ(), LayeredLevels.STEP);
            builder.putVec4(cell(0), cell(1), cell(2), cell(3));
            builder.putVec4(bottom(0), bottom(1), bottom(2), bottom(3));
            builder.putVec4(OPACITY[0], OPACITY[1], OPACITY[2], OPACITY[3]);
            int colour = frame.colour();
            builder.putVec4(((colour >> 16) & 255) / 255.0f, ((colour >> 8) & 255) / 255.0f, (colour & 255) / 255.0f,
                ((colour >>> 24) & 255) / 255.0f);
            builder.putVec4(frame.progress(), frame.fadeFrom(), frame.fadeTo(), 0.0f);
            builder.putVec4(frame.shownUnder(), frame.shownFrom(), 0.0f, 0.0f);
        }
    }

    /** Draws the clouds into vanilla's cloud pass, as {@link #prepare} set them up this frame. */
    void draw(RenderPass pass, boolean bothSides) {
        GpuBuffer faces = front;
        if (faces == null || frontFaces == 0) {
            return;
        }
        RenderSystem.AutoStorageIndexBuffer indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        RenderSystem.bindDefaultUniforms(pass);
        GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy());
        // The two builds show on complementary pixels, so neither covers the other and the order doesn't matter.
        if (drawLeaving && back != null && leavingFaces > 0) {
            drawFaces(pass, transforms, indices, bothSides, leavingInfo, back, leavingFaces);
        }
        drawFaces(pass, transforms, indices, bothSides, info, faces, frontFaces);
    }

    private static void drawFaces(RenderPass pass, GpuBufferSlice transforms, RenderSystem.AutoStorageIndexBuffer indices, boolean bothSides,
                                  MappableRingBuffer ring, GpuBuffer faces, int count) {
        for (RenderPipeline pipeline : bothSides ? new RenderPipeline[] {DEPTH_BOTH_SIDES, COLOUR_BOTH_SIDES}
                : new RenderPipeline[] {DEPTH, COLOUR}) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            pass.setUniform("DynamicTransforms", transforms);
            pass.setIndexBuffer(indices.getBuffer(), indices.type());
            pass.setVertexBuffer(0, null);
            pass.setUniform("AlmanacLayeredInfo", ring.currentBuffer());
            pass.setUniform("AlmanacLayeredFaces", faces);
            pass.drawIndexed(6 * count, 1, 0, 0, 0);
        }
    }

    private static float cell(int grid) {
        return LayeredLevels.grid(grid).cell();
    }

    private static float bottom(int grid) {
        return LayeredLevels.grid(grid).bottom();
    }

    @Override
    public void close() {
        info.close();
        leavingInfo.close();
        if (front != null) {
            front.close();
            front = null;
        }
        if (back != null) {
            back.close();
            back = null;
        }
        frontFaces = 0;
        leavingFaces = 0;
        if (staging != null) {
            MemoryUtil.memFree(staging);
            staging = null;
        }
    }
}
