package com.thenathe.almanac.mixin.client;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.thenathe.almanac.client.clouds.ClientClouds;
import com.thenathe.almanac.client.clouds.LayeredSky;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Almanac's own clouds ({@link ClientClouds}): vanilla's renderer, with vanilla's cloud cells swapped for Almanac's
 * while they are on, and the layer carried by the wind instead of vanilla's steady drift. Everything else (fast or
 * fancy, the cloud height and range, the colour, which darkens under a storm) is vanilla's.
 */
@Mixin(CloudRenderer.class)
abstract class CloudRendererMixin {
    @Shadow
    private CloudRenderer.@Nullable TextureData texture;
    @Shadow
    private boolean needsRebuild;

    /** Vanilla's own cells (from its cloud texture), kept while Almanac's are in their place. */
    @Unique
    private CloudRenderer.@Nullable TextureData almanac$vanilla;
    /** Almanac's cells as last put in vanilla's place, or null while vanilla's own are in use. */
    @Unique
    private CloudRenderer.@Nullable TextureData almanac$installed;

    /** When this frame's prepare began, for the cost reading ({@code ClientClouds.describe}). */
    @Unique
    private long almanac$started;

    @Inject(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("HEAD"))
    private void almanac$start(CallbackInfo info) {
        almanac$started = System.nanoTime();
    }

    @Inject(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("RETURN"))
    private void almanac$took(CallbackInfo info) {
        ClientClouds.prepared(System.nanoTime() - almanac$started, almanac$installed != null);
    }

    /** Whether the Layered clouds draw this frame, in vanilla's place. */
    @Unique
    private boolean almanac$layeredThisFrame;

    @Inject(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("HEAD"),
            cancellable = true)
    private void almanac$cells(int color, CloudStatus status, float bottomY, int range, Vec3 camera, long gameTime,
                               float partialTicks, CallbackInfo info) {
        almanac$layeredThisFrame = LayeredSky.prepare(color, bottomY, range, camera);
        almanac$swapCells(range, camera, partialTicks);
        if (almanac$layeredThisFrame) {
            // Vanilla's layer isn't drawn this frame, so its mesh isn't prepared either.
            info.cancel();
        }
    }

    @Unique
    private void almanac$swapCells(int range, Vec3 camera, float partialTicks) {
        if (almanac$installed == null || texture != almanac$installed) {
            // Vanilla's (also after a resource reload put a new one in place).
            almanac$vanilla = texture;
        }
        CloudRenderer.TextureData cells = almanac$vanilla == null ? null : ClientClouds.prepare(range, camera, partialTicks);
        if (cells == null) {
            if (almanac$installed != null) {
                texture = almanac$vanilla;
                almanac$installed = null;
                needsRebuild = true;
            }
            return;
        }
        if (texture != cells) {
            texture = cells;
            needsRebuild = true;
        }
        almanac$installed = cells;
        if (ClientClouds.takeChanged()) {
            needsRebuild = true;
        }
    }

    @ModifyVariable(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At(value = "STORE", ordinal = 0), ordinal = 0)
    private double almanac$layerX(double cloudX, int color, CloudStatus status, float bottomY, int range, Vec3 camera) {
        return almanac$installed != null ? ClientClouds.frameX(camera.x) : cloudX;
    }

    @ModifyVariable(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V",
            at = @At(value = "STORE", ordinal = 0), ordinal = 1)
    private double almanac$layerZ(double cloudZ, int color, CloudStatus status, float bottomY, int range, Vec3 camera) {
        return almanac$installed != null ? ClientClouds.frameZ(camera.z) : cloudZ;
    }

    @Inject(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"))
    private void almanac$drawn(CallbackInfo info) {
        ClientClouds.drawn();
    }

    /** With the Layered clouds chosen, they draw in vanilla's cloud pass in place of vanilla's layer. */
    @Inject(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"), cancellable = true)
    private void almanac$layered(CloudStatus status, RenderPass pass, CallbackInfo info) {
        if (almanac$layeredThisFrame) {
            LayeredSky.draw(pass);
            info.cancel();
        }
    }

    /**
     * With Improved Transparency on, vanilla draws the clouds into layers of their own, where the Layered clouds
     * aren't drawn: the grouped clouds are drawn there instead, from the next frame on.
     */
    @Inject(method = "renderOit", at = @At("HEAD"), cancellable = true)
    private void almanac$drawnOit(CallbackInfo info) {
        ClientClouds.drawnWithImprovedTransparency();
        if (almanac$layeredThisFrame) {
            // Vanilla's layer wasn't prepared this frame.
            info.cancel();
        }
    }
}
