package com.thenathe.almanac.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.thenathe.almanac.client.clouds.LayeredSky;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Inside one of Almanac's Layered clouds, vanilla's fog closes in by how deep the camera is ({@link LayeredSky}). */
@Mixin(FogRenderer.class)
abstract class FogRendererMixin {
    @ModifyReturnValue(method = "setupFog", at = @At("RETURN"))
    private FogData almanac$insideACloud(FogData fog) {
        LayeredSky.adjustFog(fog);
        return fog;
    }
}
