package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.opengl.GlDevice;
import dev.nitrogenium.terrain.Terrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game throws its compiled shaders away: those of the engine are made from the same sources. */
@Mixin(GlDevice.class)
public abstract class ShadersMixin {
	@Inject(method = "clearPipelineCache", at = @At("RETURN"))
	private void nitrogenium$again(CallbackInfo ci) {
		Terrain.shadersChanged();
	}
}
