package dev.nitrogenium.mixin.render.shader;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's sky and clouds step aside for the ones of the built-in shaders. */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererCloudsMixin {
	@Inject(method = "addCloudsPass", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$ownClouds(FrameGraphBuilder builder, CloudStatus mode, Vec3 cameraPos, long ticks,
			float tickProgress, int color, float cloudHeight, int cloudRange, CallbackInfo ci) {
		if (Lighting.ownClouds()) ci.cancel();
	}

	@Inject(method = "addSkyPass", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$ownSky(FrameGraphBuilder builder, CameraRenderState camera, GpuBufferSlice fog, CallbackInfo ci) {
		if (Lighting.drawing()) ci.cancel();
	}
}
