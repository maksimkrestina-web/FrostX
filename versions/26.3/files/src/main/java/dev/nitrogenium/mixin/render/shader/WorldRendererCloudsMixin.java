package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's clouds step aside for the ones of the built-in shaders. */
@Mixin(CloudRenderer.class)
public abstract class WorldRendererCloudsMixin {
	@Inject(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$ownClouds(CallbackInfo ci) {
		if (Lighting.ownClouds()) ci.cancel();
	}
}
