package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.backend.api.SpvModule;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.render.terrain.TerrainShader;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Terrain shader patching. Minecraft 26.3 compiles every shader with shaderc ({@link GlslCompiler#compileToSpv});
 * the sun slots of the old globals block are gone (see TerrainShader), the rest of the patch is unchanged.
 */
@Mixin(GlslCompiler.class)
public abstract class ShaderLoaderMixin {
	@Unique
	private static final Identifier NITROGENIUM$TERRAIN = Identifier.withDefaultNamespace("core/terrain");

	@WrapMethod(method = "compileToSpv")
	private SpvModule nitrogenium$patchTerrain(String name, String source, ShaderType type, ShaderDefines defines, ShaderSource shaders,
			Operation<SpvModule> original) {
		if (source != null && source.contains("terrainglobals.glsl") && source.contains("void main()")) {
			boolean vertex = type == ShaderType.VERTEX;
			String other;
			try {
				other = shaders.getShader(NITROGENIUM$TERRAIN, vertex ? ShaderType.FRAGMENT : ShaderType.VERTEX);
			} catch (RuntimeException e) {
				other = null; // unreadable other stage: leave both untouched
			}
			source = TerrainShader.patch(source, vertex, other);
		}
		return original.call(name, source, type, defines, shaders);
	}
}
