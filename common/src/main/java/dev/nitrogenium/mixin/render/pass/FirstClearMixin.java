package dev.nitrogenium.mixin.render.pass;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A frame begins with a clearing, and so does the world in it. Where there is a world, one of them is enough. */
@Mixin(Minecraft.class)
public abstract class FirstClearMixin {
	@Shadow
	@Nullable
	public ClientLevel level;
	@Shadow
	public boolean noRender;

	@Shadow
	public abstract boolean isGameLoadFinished();

	@WrapWithCondition(method = "runTick(Z)V", at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearColorAndDepthTextures(Lcom/mojang/blaze3d/textures/GpuTexture;ILcom/mojang/blaze3d/textures/GpuTexture;D)V"))
	private boolean nitrogenium$once(CommandEncoder encoder, GpuTexture color, int value, GpuTexture depth, double far, boolean world) {
		return !world || level == null || noRender || !isGameLoadFinished();
	}
}
