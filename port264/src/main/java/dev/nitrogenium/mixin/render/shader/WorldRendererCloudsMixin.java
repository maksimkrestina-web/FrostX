package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.post.PostProcessor;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Volumetric clouds replace vanilla's. Minecraft 26.3 draws clouds inside the main pass
 * ({@code CloudRenderer.render} / {@code renderOit}) instead of a separate frame-graph pass.
 */
@Mixin(CloudRenderer.class)
public abstract class WorldRendererCloudsMixin {
	@Inject(method = {"render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V", "renderOit"},
			at = @At("HEAD"), cancellable = true)
	private void nitrogenium$volumetricClouds(CallbackInfo ci) {
		if (PostProcessor.cloudsActive()) ci.cancel();
	}
}
