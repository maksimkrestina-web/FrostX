package dev.nitrogenium.mixin.render.shader;

import com.mojang.blaze3d.textures.GpuSampler;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Built-in shaders: right before the see-through blocks the solid world is finished. */
@Mixin(ChunkSectionsToRender.class)
public abstract class SectionRenderStateMixin {
	@Inject(method = "renderGroup", at = @At("HEAD"))
	private void nitrogenium$before(ChunkSectionLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
		if (group == ChunkSectionLayerGroup.TRANSLUCENT) Lighting.solidDone();
	}
}
