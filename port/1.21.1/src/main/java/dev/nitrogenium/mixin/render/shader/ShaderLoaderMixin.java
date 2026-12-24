package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import com.mojang.blaze3d.shaders.Program;
import dev.nitrogenium.compat.LitSource;
import dev.nitrogenium.render.light.Lighting;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.server.packs.resources.ResourceProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hands the GPU the game's shaders with the built-in lighting in them. Hooked where the game compiles a stage of any
 * shader it draws with, so every loading path (startup, resource reload) goes through it.
 */
@Mixin(ShaderInstance.class)
public abstract class ShaderLoaderMixin {
	@WrapOperation(method = "getOrCreate", at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/shaders/Program;compileShader(Lcom/mojang/blaze3d/shaders/Program$Type;Ljava/lang/String;Ljava/io/InputStream;Ljava/lang/String;Lcom/mojang/blaze3d/preprocessor/GlslPreprocessor;)Lcom/mojang/blaze3d/shaders/Program;"))
	private static Program nitrogenium$light(Program.Type type, String name, InputStream in, String pack, GlslPreprocessor imports,
			Operation<Program> original, @Local(argsOnly = true) ResourceProvider resources) throws IOException {
		if (!Lighting.running()) return original.call(type, name, in, pack, imports);
		LitSource lit = new LitSource(imports, type == Program.Type.VERTEX, name, resources);
		try {
			return original.call(type, name, in, pack, lit);
		} catch (Exception e) {
			// a driver that refuses a shader with our light in it gets the game's own; the lighting then switches itself off
			if (!lit.changed() || !Lighting.refused(name)) throw e;
			dev.nitrogenium.Nitrogenium.LOGGER.error("[Nitrogenium] {}", e.getMessage());
			return original.call(type, name, new ByteArrayInputStream(new byte[]{'\n'}), pack, lit.plain());
		}
	}
}
