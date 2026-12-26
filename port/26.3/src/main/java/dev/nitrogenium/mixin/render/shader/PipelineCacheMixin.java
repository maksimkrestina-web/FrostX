package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import dev.nitrogenium.compat.GamePrograms;
import dev.nitrogenium.render.light.Lighting;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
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
	@WrapOperation(method = "get", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/device/GpuDevice;compilePipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lcom/mojang/renderpearl/api/pipeline/ShaderSource;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<CompiledRenderPipeline.Pending> nitrogenium$light(GpuDevice device, RenderPipeline pipeline, ShaderSource source,
			Executor executor, Operation<CompletableFuture<CompiledRenderPipeline.Pending>> original) {
		if (!Lighting.running()) return original.call(device, pipeline, source, executor);
		CompiledRenderPipeline.Pending pending;
		GamePrograms.compiling = true;
		try {
			// the game waits for it anyway
			pending = original.call(device, pipeline, source, executor).join();
		} finally {
			GamePrograms.compiling = false;
		}
		return CompletableFuture.completedFuture(() -> {
			CompiledRenderPipeline done = pending.finishCompile();
			if (done == null && Lighting.refused(pipeline.getLocation().toString())) {
				done = original.call(device, pipeline, source, executor).join().finishCompile();
			}
			return done;
		});
	}
}
