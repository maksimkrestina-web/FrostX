package dev.nitrogenium.mixin.render.pass;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.profiling.ProfilerFiller;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The outlines of glowing mobs are drawn into a picture of their own, which is laid over the screen in the end. The game
 * clears it and lays it over in every frame, also when nothing glows: work for every pixel of the screen, twice.
 */
@Mixin(LevelRenderer.class)
public abstract class OutlineMixin {
	@Unique
	private boolean nitrogenium$glows;

	@Inject(method = "addMainPass", at = @At("HEAD"))
	private void nitrogenium$look(FrameGraphBuilder frame, Frustum frustum, Camera camera, Matrix4f modelView, GpuBufferSlice fog, boolean blockOutline, boolean glowing,
			DeltaTracker time, ProfilerFiller profiler, CallbackInfo ci) {
		nitrogenium$glows = glowing;
	}

	/** The only clearing in the pass of the blocks and mobs is that of the outlines. */
	@WrapWithCondition(method = "method_62214", at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearColorAndDepthTextures(Lcom/mojang/blaze3d/textures/GpuTexture;ILcom/mojang/blaze3d/textures/GpuTexture;D)V"))
	private boolean nitrogenium$needed(CommandEncoder encoder, GpuTexture color, int value, GpuTexture depth, double far) {
		return nitrogenium$glows;
	}

	@Inject(method = "doEntityOutline", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$nothing(CallbackInfo ci) {
		if (!nitrogenium$glows) ci.cancel();
	}
}
