package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.terrain.Terrain;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game compiles its shaders again: those of the engine are made from the same sources. */
@Mixin(GameRenderer.class)
public abstract class ShadersMixin {
	@Inject(method = "reloadShaders", at = @At("RETURN"))
	private void nitrogenium$again(CallbackInfo ci) {
		Terrain.shadersChanged();
	}
}
