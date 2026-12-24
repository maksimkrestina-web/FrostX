package dev.nitrogenium.mixin.render.draw;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nitrogenium.render.draw.Sprites;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands the pictures of the player's bars to {@link Sprites}. */
@Mixin(GuiGraphics.class)
public abstract class GuiSpritesMixin {
	@Shadow
	@Final
	private PoseStack pose;

	@Inject(method = "innerBlit(Lnet/minecraft/resources/ResourceLocation;IIIIIFFFF)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$together(ResourceLocation texture, int x0, int x1, int y0, int y1, int z, float u0, float u1, float v0, float v1, CallbackInfo ci) {
		if (Sprites.add(texture, pose.last().pose(), x0, x1, y0, y1, z, u0, u1, v0, v1)) ci.cancel();
	}
}
