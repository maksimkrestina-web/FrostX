package dev.nitrogenium.mixin.cull;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nitrogenium.render.cull.OcclusionCuller;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Particle distance limit (thinning out over its last quarter, see OcclusionCuller#particleVisible).
 * 1.21.8 draws particles straight from the engine's per-type queues: the particle's own draw call is
 * skipped when it is out of range.
 */
@Mixin(ParticleEngine.class)
public abstract class BillboardParticleRendererMixin {
	@WrapWithCondition(method = "renderParticleType", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/particle/Particle;render(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/client/Camera;F)V"))
	private static boolean nitrogenium$particleDistance(Particle particle, VertexConsumer consumer, Camera camera, float tickDelta) {
		ParticleAccessor p = (ParticleAccessor) particle;
		return OcclusionCuller.particleVisible(particle, p.nitrogenium$x(), p.nitrogenium$y(), p.nitrogenium$z());
	}
}
