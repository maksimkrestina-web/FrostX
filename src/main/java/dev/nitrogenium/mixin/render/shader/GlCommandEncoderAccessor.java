package dev.nitrogenium.mixin.render.shader;

import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlRenderPipeline;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Lets the built-in shaders tell Blaze3D that they changed the bound GL program. */
@Mixin(GlCommandEncoder.class)
public interface GlCommandEncoderAccessor {
	/** Null: the next draw binds its pipeline (program and fixed state) again. */
	@Accessor("lastPipeline")
	void nitrogenium$setLastPipeline(GlRenderPipeline pipeline);

	@Accessor("stateManager")
	GlStateManager nitrogenium$stateManager();
}
