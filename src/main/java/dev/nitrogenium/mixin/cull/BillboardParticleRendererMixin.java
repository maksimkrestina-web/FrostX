package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.render.cull.OcclusionCuller;
import net.minecraft.client.particle.BillboardParticleRenderer;
import net.minecraft.client.render.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Particle distance limit on top of vanilla's frustum test. */
@Mixin(BillboardParticleRenderer.class)
public abstract class BillboardParticleRendererMixin {
	@Redirect(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/Frustum;intersectPoint(DDD)Z"))
	private boolean nitrogenium$particleDistance(Frustum frustum, double x, double y, double z) {
		return frustum.intersectPoint(x, y, z) && OcclusionCuller.particleVisible(x, y, z);
	}
}
