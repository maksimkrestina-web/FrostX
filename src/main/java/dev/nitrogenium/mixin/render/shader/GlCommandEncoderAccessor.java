package dev.nitrogenium.mixin.render.shader;

import net.minecraft.client.gl.GlCommandEncoder;
import net.minecraft.client.gl.ShaderProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the built-in shaders tell Blaze3D that they changed the bound GL program. */
@Mixin(GlCommandEncoder.class)
public interface GlCommandEncoderAccessor {
	@Accessor("currentProgram")
	void nitrogenium$setCurrentProgram(ShaderProgram program);
}
