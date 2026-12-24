package dev.nitrogenium.mixin.render.pass;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A frame begins with a clearing, and so does the world in it. Where there is a world, one of them is enough. */
@Mixin(GameRenderer.class)
public abstract class FirstClearMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@WrapWithCondition(method = "render", at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearColorAndDepthTextures(Lcom/mojang/blaze3d/textures/GpuTexture;Lorg/joml/Vector4fc;Lcom/mojang/blaze3d/textures/GpuTexture;D)V"))
	private boolean nitrogenium$once(CommandEncoder encoder, GpuTexture color, Vector4fc value, GpuTexture depth, double far, DeltaTracker time, boolean world) {
		return !world || minecraft.level == null || !minecraft.isGameLoadFinished();
	}
}
