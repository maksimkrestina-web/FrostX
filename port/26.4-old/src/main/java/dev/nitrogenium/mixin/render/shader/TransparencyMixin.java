package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.Options;
import net.minecraft.client.renderer.state.OptionsRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * "Improved transparency" draws see-through things into targets of its own, "improved fog" keeps a second picture of
 * the sky. The built-in shaders need everything in one target and draw air and sky themselves.
 */
@Mixin(Options.class)
public abstract class TransparencyMixin {
	@Inject(method = "extractRenderState", at = @At("RETURN"))
	private void nitrogenium$oneTarget(OptionsRenderState state, CallbackInfo ci) {
		if (!Lighting.running()) return;
		state.improvedTransparency = false;
		state.improvedFog = false;
	}
}
