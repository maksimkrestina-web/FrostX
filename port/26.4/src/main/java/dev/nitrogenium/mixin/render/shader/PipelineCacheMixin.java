package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import dev.nitrogenium.compat.GamePrograms;
import dev.nitrogenium.render.light.Lighting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The place where a pipeline is compiled because something is about to be drawn with it: only here the built-in
 * lighting goes into its shaders. The pipelines prepared while resources load stay the game's own, so a driver that
 * refuses a shader with our light in it can never keep the game from starting: it gets the game's shader, and the
 * lighting switches itself off.
 */
@Mixin(PipelineCache.class)
public abstract class PipelineCacheMixin {
	@WrapOperation(method = "get(Lcom/mojang/blaze3d/pipeline/PipelineCache$Key;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/pipeline/PipelineBuilder;compilePipeline(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lcom/mojang/renderpearl/api/pipeline/RenderPassLayout$Subpass;Lcom/mojang/blaze3d/pipeline/ShaderSource;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline$Pending;"))
	private CompiledRenderPipeline.Pending nitrogenium$light(PipelineBuilder builder, RenderPipeline pipeline, RenderPassLayout.Subpass subpass,
			ShaderSource source, Operation<CompiledRenderPipeline.Pending> original) {
		if (!Lighting.running()) return original.call(builder, pipeline, subpass, source);
		CompiledRenderPipeline.Pending pending;
		GamePrograms.compiling = true;
		try {
			pending = original.call(builder, pipeline, subpass, source);
		} finally {
			GamePrograms.compiling = false;
		}
		return () -> {
			CompiledRenderPipeline done = pending.finishCompile();
			if (done == null && Lighting.refused(pipeline.getLocation().toString())) {
				done = original.call(builder, pipeline, subpass, source).finishCompile();
			}
			return done;
		};
	}
}
