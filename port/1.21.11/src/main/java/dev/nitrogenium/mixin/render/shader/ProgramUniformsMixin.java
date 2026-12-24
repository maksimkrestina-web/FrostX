package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.opengl.GlProgram;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.nitrogenium.render.light.Lighting;
import java.util.List;
import org.slf4j.Logger;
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

	@Inject(method = "setupUniforms", at = @At("RETURN"))
	private void nitrogenium$connect(List<RenderPipeline.UniformDescription> uniforms, List<String> samplers, CallbackInfo ci) {
		Lighting.linked(programId);
	}

	/** The game does not know our block and would say so for every shader. */
	@WrapWithCondition(method = "setupUniforms", at = @At(value = "INVOKE",
			target = "Lorg/slf4j/Logger;warn(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"))
	private boolean nitrogenium$known(Logger logger, String message, Object a, Object b) {
		return !"NitroFrame".equals(a) && !"NitroFrame".equals(b);
	}
}
