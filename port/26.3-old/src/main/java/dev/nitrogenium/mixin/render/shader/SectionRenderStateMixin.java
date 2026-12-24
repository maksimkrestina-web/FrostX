package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Built-in shaders: the world is finished before anything see-through is drawn. */
@Mixin(LevelRenderer.class)
public abstract class SectionRenderStateMixin {
	@Inject(method = "executeSolid", at = @At("RETURN"))
	private void nitrogenium$afterSolid(CallbackInfo ci) {
		Lighting.solidDone();
	}
}
