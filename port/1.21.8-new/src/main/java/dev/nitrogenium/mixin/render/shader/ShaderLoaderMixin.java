package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.opengl.GlDevice;
import com.mojang.blaze3d.opengl.GlProgram;
import com.mojang.blaze3d.opengl.GlRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderType;
import dev.nitrogenium.render.light.Lighting;
import java.util.Map;
import java.util.function.BiFunction;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hands the GPU the game's shaders with the built-in lighting in them. Hooked where the backend reads any shader
 * source, so every loading path (startup, resource reload, later compiles) goes through it.
 */
@Mixin(GlDevice.class)
public abstract class ShaderLoaderMixin {
	@Shadow
	@Final
	private Map<?, ?> shaderCache;

	@WrapOperation(method = "compileShader(Lcom/mojang/blaze3d/opengl/GlDevice$ShaderCompilationKey;Ljava/util/function/BiFunction;)Lcom/mojang/blaze3d/opengl/GlShaderModule;",
			at = @At(value = "INVOKE", target = "Ljava/util/function/BiFunction;apply(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	private Object nitrogenium$light(BiFunction<ResourceLocation, ShaderType, String> getter, Object idObj, Object typeObj,
			Operation<Object> original) {
		Object raw = original.call(getter, idObj, typeObj);
		if (!(raw instanceof String source) || !(idObj instanceof ResourceLocation id) || !(typeObj instanceof ShaderType type) || !Lighting.running()) return raw;
		boolean vertex = type == ShaderType.VERTEX;
		// the other stage decides too: both are changed or neither
		String other;
		try {
			other = (String) original.call(getter, id, vertex ? ShaderType.FRAGMENT : ShaderType.VERTEX);
		} catch (RuntimeException e) {
			other = null; // unreadable: leave both untouched
		}
		return Lighting.patch(id.getNamespace(), id.getPath(), vertex, source, other);
	}

	/** A driver that refuses a shader with our light in it gets the game's own; the lighting then switches itself off. */
	@WrapMethod(method = "compilePipeline")
	private GlRenderPipeline nitrogenium$refused(RenderPipeline pipeline, BiFunction<ResourceLocation, ShaderType, String> source,
			Operation<GlRenderPipeline> original) {
		GlRenderPipeline compiled = original.call(pipeline, source);
		if (compiled.program() == GlProgram.INVALID_PROGRAM && Lighting.refused(pipeline.getLocation().toString())) {
			shaderCache.clear();
			compiled = original.call(pipeline, source);
		}
		return compiled;
	}
}
