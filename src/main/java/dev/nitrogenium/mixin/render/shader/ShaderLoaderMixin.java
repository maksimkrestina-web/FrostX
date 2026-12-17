package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.shaders.ShaderType;
import dev.nitrogenium.render.terrain.TerrainShader;
import net.minecraft.client.gl.ShaderLoader;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Hands the GPU device a patched core/terrain source (built-in terrain effects). */
@Mixin(ShaderLoader.class)
public abstract class ShaderLoaderMixin {
	@ModifyReturnValue(method = "getSource", at = @At("RETURN"))
	private String nitrogenium$patchTerrain(String source, Identifier id, ShaderType type) {
		if (source == null || !"minecraft".equals(id.getNamespace()) || !"core/terrain".equals(id.getPath())) return source;
		return TerrainShader.patch(source, type == ShaderType.VERTEX);
	}
}
