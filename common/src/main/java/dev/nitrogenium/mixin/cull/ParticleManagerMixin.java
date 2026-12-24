package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.cull.Particles;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Queue;

/**
 * Explosions, farms and campfires cannot flood the picture with tens of thousands of particles, see {@link Particles}.
 * They are counted once per tick, and one by one as they are added.
 */
@Mixin(ParticleEngine.class)
public abstract class ParticleManagerMixin {
	@Shadow
	@Final
	private Map<ParticleRenderType, ParticleGroup<?>> particles;
	@Shadow
	@Final
	private Queue<Particle> particlesToAdd;

	@Inject(method = "createParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)Lnet/minecraft/client/particle/Particle;",
			at = @At("HEAD"), cancellable = true)
	private void nitrogenium$particleCap(ParticleOptions effect, double x, double y, double z, double vx, double vy, double vz,
			CallbackInfoReturnable<Particle> cir) {
		// checked before the particle object is even created
		if (Particles.full() || !Particles.welcome(effect.getType())) cir.setReturnValue(null);
	}

	/** Particles added as objects (block breaking, mods) count against the same cap. */
	@Inject(method = "add(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$particleObjectCap(Particle particle, CallbackInfo ci) {
		if (Particles.full()) {
			ci.cancel();
		} else {
			Particles.added();
		}
	}

	/** Re-count once per tick: renderers dropped dead particles and received the queued ones. */
	@Inject(method = "tick", at = @At("RETURN"))
	private void nitrogenium$recount(CallbackInfo ci) {
		int total = particlesToAdd.size();
		for (ParticleGroup<?> r : particles.values()) total += r.size();
		Particles.counted(total);
	}

	@Inject(method = "clearParticles", at = @At("RETURN"))
	private void nitrogenium$cleared(CallbackInfo ci) {
		Particles.counted(0);
	}
}
