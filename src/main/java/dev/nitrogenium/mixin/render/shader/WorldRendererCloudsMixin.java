package dev.nitrogenium.mixin.render.shader;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nitrogenium.render.post.PostProcessor;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanilla clouds step aside while Nitrogenium's volumetric clouds are on. */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererCloudsMixin {
	@Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$volumetricClouds(PoseStack matrices, Matrix4f view, Matrix4f projection, float tickProgress,
			double x, double y, double z, CallbackInfo ci) {
		if (PostProcessor.cloudsActive()) ci.cancel();
	}
}
