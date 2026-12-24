package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.backend.api.SpvModule;
import dev.nitrogenium.compat.GamePrograms;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;

/** Hands the shader compiler the game's shaders with the built-in lighting in them. */
@Mixin(GlslCompiler.class)
public abstract class ShaderLoaderMixin {
	@WrapMethod(method = "compileToSpv")
	private SpvModule nitrogenium$light(String name, String source, ShaderType type, ShaderDefines defines, ShaderSource shaders,
			Operation<SpvModule> original) {
		// order-independent transparency draws into targets of its own; it is off while the lighting runs
		if (GamePrograms.compiling && Lighting.running() && source != null && !defines.flags().contains("OIT") && !defines.values().containsKey("OIT")) {
			Identifier id = Identifier.tryParse(name);
			boolean vertex = type == ShaderType.VERTEX;
			if (id != null && (vertex || type == ShaderType.FRAGMENT)) {
				// the other stage decides too: both are changed or neither
				String other;
				try {
					other = shaders.getShader(id, vertex ? ShaderType.FRAGMENT : ShaderType.VERTEX);
				} catch (RuntimeException e) {
					other = null; // unreadable: leave both untouched
				}
				source = Lighting.patch(id.getNamespace(), id.getPath(), vertex, source, other);
			}
		}
		return original.call(name, source, type, defines, shaders);
	}
}
