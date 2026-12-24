package dev.nitrogenium.mixin.cull;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.nitrogenium.render.cull.OcclusionCuller;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Particle distance limit (thinning out over its last quarter, see OcclusionCuller#particleVisible) on
 * top of vanilla's frustum test. Modifies the frustum result instead of
 * replacing the call: no boxing per particle, and other mods hooking the same test still run.
 */
@Mixin(QuadParticleGroup.class)
public abstract class BillboardParticleRendererMixin {
	@ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/culling/Frustum;pointInFrustum(DDD)Z"))
	private boolean nitrogenium$particleDistance(boolean inFrustum, @Local SingleQuadParticle particle) {
		if (!inFrustum) return false;
		ParticleAccessor p = (ParticleAccessor) particle;
		return OcclusionCuller.particleVisible(particle, p.nitrogenium$x(), p.nitrogenium$y(), p.nitrogenium$z());
	}
}
