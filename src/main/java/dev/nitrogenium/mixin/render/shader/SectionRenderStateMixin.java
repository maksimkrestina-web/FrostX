package dev.nitrogenium.mixin.render.shader;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.nitrogenium.render.post.EntityCapture;
import dev.nitrogenium.render.post.PostProcessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Brackets the main pass for the built-in shaders: entity geometry is captured between the opaque
 * and translucent terrain (for entity shadows), and the solid depth is saved right before
 * translucent terrain (to find water and glass for reflections).
 */
@Mixin(ChunkSectionsToRender.class)
public abstract class SectionRenderStateMixin {
	@Inject(method = "renderGroup", at = @At("HEAD"))
	private void nitrogenium$before(ChunkSectionLayerGroup group, RenderPass pass, GpuSampler sampler, GpuTextureView view, boolean flag,
			CallbackInfo ci) {
		if (group == ChunkSectionLayerGroup.TRANSLUCENT) {
			EntityCapture.end();
			PostProcessor.beforeTranslucent(Minecraft.getInstance());
		}
	}

	@Inject(method = "renderGroup", at = @At("RETURN"))
	private void nitrogenium$after(ChunkSectionLayerGroup group, RenderPass pass, GpuSampler sampler, GpuTextureView view, boolean flag,
			CallbackInfo ci) {
		if (group == ChunkSectionLayerGroup.OPAQUE) EntityCapture.begin();
	}
}
