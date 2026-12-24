package dev.nitrogenium.mixin.render.shader;

import com.mojang.blaze3d.opengl.GlCommandEncoder;
import com.mojang.blaze3d.opengl.GlProgram;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets the built-in shaders tell Blaze3D that they changed the bound GL program. */
@Mixin(GlCommandEncoder.class)
public interface GlCommandEncoderAccessor {
	@Accessor("lastProgram")
	void nitrogenium$setCurrentProgram(GlProgram program);

	/** Depth test, blending, culling and masks of a pipeline, through the game's own bookkeeping. */
	@Invoker("applyPipelineState")
	void nitrogenium$applyState(RenderPipeline pipeline);
}
