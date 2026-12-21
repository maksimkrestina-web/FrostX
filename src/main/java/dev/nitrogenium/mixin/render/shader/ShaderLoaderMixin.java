package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.opengl.GlDevice;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import dev.nitrogenium.render.terrain.TerrainShader;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hands the GPU a patched core/terrain source (built-in terrain effects). Hooked where the backend
 * reads any shader source, so every loading path (startup precompile, resource reload, lazy compile
 * after the pipeline cache is cleared) goes through it.
 */
@Mixin(GlDevice.class)
public abstract class ShaderLoaderMixin {
	@WrapOperation(method = "compileShader(Lcom/mojang/blaze3d/opengl/GlDevice$ShaderCompilationKey;Lcom/mojang/blaze3d/shaders/ShaderSource;)Lcom/mojang/blaze3d/opengl/GlShaderModule;",
			at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/shaders/ShaderSource;get(Lnet/minecraft/resources/ResourceLocation;Lcom/mojang/blaze3d/shaders/ShaderType;)Ljava/lang/String;"))
	private String nitrogenium$patchTerrain(ShaderSource getter, ResourceLocation id, ShaderType type, Operation<String> original) {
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
