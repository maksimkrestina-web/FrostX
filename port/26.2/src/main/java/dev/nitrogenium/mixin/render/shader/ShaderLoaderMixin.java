package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.opengl.GlDevice;
import com.mojang.blaze3d.opengl.GlProgram;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import dev.nitrogenium.render.light.Lighting;
import java.util.Map;
import net.minecraft.resources.Identifier;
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

	@WrapOperation(method = "compileShader(Lcom/mojang/blaze3d/opengl/GlDevice$ShaderCompilationKey;Lcom/mojang/blaze3d/shaders/ShaderSource;)Lcom/mojang/blaze3d/opengl/GlShaderModule;",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/shaders/ShaderSource;get(Lnet/minecraft/resources/Identifier;Lcom/mojang/blaze3d/shaders/ShaderType;)Ljava/lang/String;"))
	private String nitrogenium$light(ShaderSource getter, Identifier id, ShaderType type, Operation<String> original) {
		String source = original.call(getter, id, type);
		if (source == null || !Lighting.running()) return source;
		boolean vertex = type == ShaderType.VERTEX;
		// the other stage decides too: both are changed or neither
		String other;
		try {
			other = original.call(getter, id, vertex ? ShaderType.FRAGMENT : ShaderType.VERTEX);
		} catch (RuntimeException e) {
			other = null; // unreadable: leave both untouched
		}
		return Lighting.patch(id.getNamespace(), id.getPath(), vertex, source, other);
	}

	/** A driver that refuses a shader with our light in it gets the game's own; the lighting then switches itself off. */
	@WrapMethod(method = "compileProgram")
	private GlProgram nitrogenium$refused(RenderPipeline pipeline, ShaderSource source, Operation<GlProgram> original) {
		GlProgram program = original.call(pipeline, source);
		if (program == GlProgram.INVALID_PROGRAM && Lighting.refused(pipeline.getLocation().toString())) {
			shaderCache.clear();
			program = original.call(pipeline, source);
		}
		return program;
	}
}
