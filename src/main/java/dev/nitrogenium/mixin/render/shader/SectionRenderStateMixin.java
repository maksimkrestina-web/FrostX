package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.post.EntityCapture;
import dev.nitrogenium.render.post.PostProcessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.GpuSampler;
import net.minecraft.client.render.BlockRenderLayerGroup;
import net.minecraft.client.render.SectionRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Brackets the main pass for the built-in shaders: entity geometry is captured between the opaque
 * and translucent terrain (for entity shadows), and the solid depth is saved right before
 * translucent terrain (to find water and glass for reflections).
 */
@Mixin(SectionRenderState.class)
public abstract class SectionRenderStateMixin {
	@Inject(method = "renderSection", at = @At("HEAD"))
	private void nitrogenium$before(BlockRenderLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
		if (group == BlockRenderLayerGroup.TRANSLUCENT) {
			EntityCapture.end();
			PostProcessor.beforeTranslucent(MinecraftClient.getInstance());
		}
	}

	@Inject(method = "renderSection", at = @At("RETURN"))
	private void nitrogenium$after(BlockRenderLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
		if (group == BlockRenderLayerGroup.OPAQUE) EntityCapture.begin();
	}
}
