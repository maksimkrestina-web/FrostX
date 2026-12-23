package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.post.PostProcessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Built-in shaders: saves the depth of the solid world right before anything translucent is drawn (to
 * find water and glass for reflections). Minecraft 26.4 draws translucents in one of two ways, classic
 * or order-independent; the end of the solid part is common to both.
 */
@Mixin(LevelRenderer.class)
public abstract class SectionRenderStateMixin {
	@Inject(method = "executeSolid", at = @At("RETURN"))
	private void nitrogenium$afterSolid(CallbackInfo ci) {
		PostProcessor.beforeTranslucent(Minecraft.getInstance());
	}
}
