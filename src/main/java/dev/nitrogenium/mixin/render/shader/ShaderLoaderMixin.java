package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import dev.nitrogenium.render.terrain.TerrainShader;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hands the GPU a patched core/terrain source (built-in terrain effects). Hooked where the backend
 * reads any shader source, so every loading path (startup precompile, resource reload, lazy compile
 * after the pipeline cache is cleared) goes through it.
 */
@Mixin(GlDevice.class)
public abstract class ShaderLoaderMixin {
	@WrapOperation(method = "compileShader(Lcom/mojang/renderpearl/backend/opengl/GlDevice$ShaderCompilationKey;Lcom/mojang/renderpearl/api/pipeline/ShaderSource;)Lcom/mojang/renderpearl/backend/opengl/GlShaderModule;",
			at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/pipeline/ShaderSource;get(Lnet/minecraft/resources/Identifier;Lcom/mojang/renderpearl/api/pipeline/ShaderType;)Ljava/lang/String;"))
	private String nitrogenium$patchTerrain(ShaderSource getter, Identifier id, ShaderType type, Operation<String> original) {
		String source = original.call(getter, id, type);
		if (source == null || !"minecraft".equals(id.getNamespace()) || !"core/terrain".equals(id.getPath())) return source;
		boolean vertex = type == ShaderType.VERTEX;
		// the other stage decides too: both are patched or neither (see TerrainShader.patchPair)
		String other;
		try {
			other = original.call(getter, id, vertex ? ShaderType.FRAGMENT : ShaderType.VERTEX);
		} catch (RuntimeException e) {
			other = null; // unreadable other stage: leave both untouched
		}
		return TerrainShader.patch(source, vertex, other);
	}
}
