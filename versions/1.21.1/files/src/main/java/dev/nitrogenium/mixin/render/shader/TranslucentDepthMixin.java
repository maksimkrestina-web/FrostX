package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.post.PostProcessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Built-in shaders: the depth of the solid world is saved right before translucent terrain is drawn (to
 * find water and glass for reflections). One of the two calls runs per frame (Fabulous graphics or not).
 */
@Mixin(LevelRenderer.class)
public abstract class TranslucentDepthMixin {
	@Inject(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/RenderType;translucent()Lnet/minecraft/client/renderer/RenderType;"), require = 0)
	private void nitrogenium$solidDepth(CallbackInfo ci) {
		PostProcessor.beforeTranslucent(Minecraft.getInstance());
	}
}
