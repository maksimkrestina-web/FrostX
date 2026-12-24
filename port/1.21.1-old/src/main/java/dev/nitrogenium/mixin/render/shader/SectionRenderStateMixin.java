package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.light.EntityCapture;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The two moments of the world the built-in shaders need: after the solid blocks come the creatures (their
 * geometry is kept for the shadows), and right before the see-through blocks the solid world is finished.
 */
@Mixin(LevelRenderer.class)
public abstract class SectionRenderStateMixin {
	@Inject(method = "renderSectionLayer", at = @At("HEAD"))
	private void nitrogenium$before(RenderType layer, double x, double y, double z, Matrix4f view, Matrix4f projection, CallbackInfo ci) {
		if (layer == RenderType.translucent()) {
			EntityCapture.end();
			Lighting.solidDone();
		}
	}

	@Inject(method = "renderSectionLayer", at = @At("RETURN"))
	private void nitrogenium$after(RenderType layer, double x, double y, double z, Matrix4f view, Matrix4f projection, CallbackInfo ci) {
		if (layer == RenderType.cutout()) EntityCapture.begin();
	}
}
