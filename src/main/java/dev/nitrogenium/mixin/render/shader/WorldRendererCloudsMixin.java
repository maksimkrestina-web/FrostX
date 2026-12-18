package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.post.PostProcessor;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.render.FrameGraphBuilder;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla clouds step aside while Nitrogenium's volumetric clouds are on. */
@Mixin(WorldRenderer.class)
public abstract class WorldRendererCloudsMixin {
	@Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$volumetricClouds(FrameGraphBuilder builder, CloudRenderMode mode, Vec3d cameraPos, long ticks,
			float tickProgress, int color, float cloudHeight, CallbackInfo ci) {
		if (PostProcessor.cloudsActive()) ci.cancel();
	}
}
