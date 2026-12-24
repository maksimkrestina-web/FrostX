package dev.nitrogenium.mixin.render.pass;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game clears the window at the start of a frame, draws the frame elsewhere and lays it over the window in the end.
 * The graphics card of a phone, which draws in a small memory of its own, has to write the empty window out and read it
 * back in for that. Cleared right before the picture is laid over it, it never leaves that memory.
 */
@Mixin(Minecraft.class)
public abstract class FirstClearMixin {
	@WrapWithCondition(method = "runTick(Z)V", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/RenderSystem;clear(IZ)V", ordinal = 0))
	private boolean nitrogenium$later(int what, boolean mac) {
		return false;
	}

	@WrapOperation(method = "runTick(Z)V", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;blitToScreen(II)V"))
	private void nitrogenium$now(RenderTarget picture, int width, int height, Operation<Void> original) {
		RenderSystem.disableScissor();
		RenderSystem.clear(GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
		original.call(picture, width, height);
	}
}
