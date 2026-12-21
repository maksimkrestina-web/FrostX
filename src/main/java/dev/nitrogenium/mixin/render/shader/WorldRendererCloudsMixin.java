package dev.nitrogenium.mixin.render.shader;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import dev.nitrogenium.render.post.PostProcessor;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla clouds step aside while Nitrogenium's volumetric clouds are on. */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererCloudsMixin {
	@Inject(method = "addCloudsPass", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$volumetricClouds(FrameGraphBuilder builder, CloudStatus mode, Vec3 cameraPos, long ticks,
			float tickProgress, int color, float cloudHeight, int cloudRange, CallbackInfo ci) {
		if (PostProcessor.cloudsActive()) ci.cancel();
	}
}
