package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.backend.api.SpvModule;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.render.terrain.TerrainShader;
import java.io.BufferedReader;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Terrain shader patching. Minecraft 26.3 compiles every shader with shaderc ({@link GlslCompiler#compileToSpv});
 * includes are resolved by shaderc through {@link ShaderSource#getInclude}, so the sun slots in the globals block
 * are patched in that include instead of in the terrain source.
 */
@Mixin(GlslCompiler.class)
public abstract class ShaderLoaderMixin {
	@Unique
	private static final Identifier NITROGENIUM$TERRAIN = Identifier.withDefaultNamespace("core/terrain");
	@Unique
	private static final Identifier NITROGENIUM$GLOBALS_INCLUDE = Identifier.withDefaultNamespace("globals.glsl");
	@Unique
	private static String nitrogenium$globalsText;
	@Unique
	private static ShaderSource.CachedIncludeSource nitrogenium$globals;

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

	@WrapOperation(method = "processInclude", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/pipeline/ShaderSource;getInclude(Lnet/minecraft/resources/Identifier;)Lcom/mojang/renderpearl/api/pipeline/ShaderSource$CachedIncludeSource;"))
	private ShaderSource.CachedIncludeSource nitrogenium$patchGlobals(ShaderSource shaders, Identifier id,
			Operation<ShaderSource.CachedIncludeSource> original) {
		if (!NITROGENIUM$GLOBALS_INCLUDE.equals(id)) return original.call(shaders, id);
		try {
			String text = nitrogenium$readGlobals();
			String patched = TerrainShader.patchGlobalsInclude(text);
			if (patched == null) return original.call(shaders, id);
			synchronized (ShaderLoaderMixin.class) {
				// kept for the session like vanilla's cached includes; rebuilt only if a resource pack changes the text
				if (nitrogenium$globals == null || !patched.equals(nitrogenium$globalsText)) {
					nitrogenium$globals = ShaderSource.CachedIncludeSource.create(id, patched);
					nitrogenium$globalsText = patched;
				}
				return nitrogenium$globals;
			}
		} catch (Throwable t) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] Could not patch the globals shader include", t);
			return original.call(shaders, id);
		}
	}

	@Unique
	private static String nitrogenium$readGlobals() throws java.io.IOException {
		var resource = Minecraft.getInstance().getResourceManager()
				.getResource(Identifier.withDefaultNamespace("shaders/include/globals.glsl"));
		if (resource.isEmpty()) return null;
		try (BufferedReader reader = resource.get().openAsReader()) {
			return reader.lines().collect(Collectors.joining("\n"));
		}
	}
}
