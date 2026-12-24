package dev.nitrogenium.mixin.render.shader;

import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the built-in shaders tell Blaze3D that they changed the bound GL program. */
@Mixin(GlCommandEncoder.class)
public interface GlCommandEncoderAccessor {
	@Accessor("lastProgram")
	void nitrogenium$setCurrentProgram(GlProgram program);

}
