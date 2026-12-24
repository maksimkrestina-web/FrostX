package dev.nitrogenium.mixin.render.entity;

import dev.nitrogenium.render.entity.Groups;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderBuffers;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells {@link Groups} that the next creature begins. */
@Mixin(LevelRenderer.class)
public abstract class CreaturesMixin {
	@Shadow
	@Final
	private RenderBuffers renderBuffers;

	@Inject(method = "renderEntity", at = @At("HEAD"))
	private void nitrogenium$next(CallbackInfo ci) {
		Groups.creature(renderBuffers.bufferSource());
	}
}
