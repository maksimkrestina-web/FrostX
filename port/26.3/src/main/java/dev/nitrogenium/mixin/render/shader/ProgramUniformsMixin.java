package dev.nitrogenium.mixin.render.shader;

import com.mojang.renderpearl.backend.opengl.GlProgram;
import dev.nitrogenium.render.light.Lighting;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells a program of the game that has our light in it where the frame's data and the shared textures are. */
@Mixin(GlProgram.class)
public abstract class ProgramUniformsMixin {
	@Shadow
	@Final
	private int programId;

	@Inject(method = "setupBindGroupLayouts", at = @At("RETURN"))
	private void nitrogenium$connect(CallbackInfo ci) {
		Lighting.linked(programId);
	}
}
