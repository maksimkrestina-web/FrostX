package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's sky and clouds step aside for the ones of the built-in shaders. */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererCloudsMixin {
	@Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$ownClouds(PoseStack matrices, Matrix4f view, Matrix4f projection, float tickProgress,
			double x, double y, double z, CallbackInfo ci) {
		if (Lighting.ownClouds()) ci.cancel();
	}

	@Inject(method = "renderSky", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$ownSky(Matrix4f view, Matrix4f projection, float partialTick, Camera camera, boolean thickFog, Runnable fog, CallbackInfo ci) {
		if (Lighting.drawing()) ci.cancel();
	}

	/** With light the world starts from nothing: the sky comes when the solid blocks are drawn. */
	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;clear(IZ)V", ordinal = 0))
	private void nitrogenium$fromNothing(int mask, boolean osx, Operation<Void> original) {
		if (Lighting.drawing()) RenderSystem.clearColor(0f, 0f, 0f, 0f);
		original.call(mask, osx);
	}
}
