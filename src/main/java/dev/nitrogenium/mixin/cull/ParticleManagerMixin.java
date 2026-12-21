package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleManager;
import net.minecraft.client.particle.ParticleRenderer;
import net.minecraft.client.particle.ParticleTextureSheet;
import net.minecraft.particle.ParticleEffect;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Queue;

/**
 * Particle cap: explosions, farms and campfires cannot flood the frame with tens of thousands of
 * particles.
 * <p>
 * The live count is taken once per tick (after vanilla moved the queued particles into their
 * renderers) and every accepted add increments it, so the check is O(1) per particle. Before, every
 * add walked all renderers with an iterator, and particles queued within the same tick were not
 * counted at all, so a single explosion could still exceed the cap.
 * <p>
 * The cap is soft: from three quarters of it, new particles are accepted at a falling rate (evenly
 * spread, not random), reaching zero at the cap. A campfire or a farm keeps emitting, just thinner,
 * instead of stopping dead whenever the cap is hit and bursting again when room frees up. Particles
 * added as objects (block breaking, mods) only meet the hard cap.
 */
@Mixin(ParticleManager.class)
public abstract class ParticleManagerMixin implements dev.nitrogenium.render.cull.ParticleCounter {
	@Shadow
	@Final
	private Map<ParticleTextureSheet, ParticleRenderer<?>> particles;
	@Shadow
	@Final
	private Queue<Particle> newParticles;

	@Unique
	private int nitrogenium$count;

	@Inject(method = "addParticle(Lnet/minecraft/particle/ParticleEffect;DDDDDD)Lnet/minecraft/client/particle/Particle;",
			at = @At("HEAD"), cancellable = true)
	private void nitrogenium$particleCap(ParticleEffect effect, double x, double y, double z, double vx, double vy, double vz,
			CallbackInfoReturnable<Particle> cir) {
		// checked before the particle object is even created
		if (nitrogenium$full() || nitrogenium$thin(effect) || !nitrogenium$softAccept()) cir.setReturnValue(null);
	}

	/** Accumulated acceptance of the soft band: one particle passes each time it reaches 1. */
	@Unique
	private double nitrogenium$softCredit;

	/** Soft band from 3/4 of the cap to the cap: acceptance falls linearly from 1 to 0. */
	@Unique
	private boolean nitrogenium$softAccept() {
		int max = NitrogeniumConfig.get().maxParticles;
		if (max >= 16384) return true;
		double rate = dev.nitrogenium.render.cull.ParticleBudget.acceptance(nitrogenium$count, max);
		if (rate >= 1.0) {
			nitrogenium$softCredit = 0.0;
			return true;
		}
		nitrogenium$softCredit += rate;
		if (nitrogenium$softCredit >= 1.0) {
			nitrogenium$softCredit -= 1.0;
			return true;
		}
		return false;
	}

	@Unique
	private int nitrogenium$thinCounter;

	/**
	 * Decorative particles that come in floods (smoke, campfires, explosions, clouds, splashes): with
	 * "Fewer particles" on, two out of three are skipped. Gameplay cues (crits, hearts, portal,
	 * redstone dust, block breaking) always stay.
	 */
	@Unique
	private boolean nitrogenium$thin(ParticleEffect effect) {
		if (!NitrogeniumConfig.get().thinParticles) return false;
		var t = effect.getType();
		boolean decorative = t == net.minecraft.particle.ParticleTypes.SMOKE || t == net.minecraft.particle.ParticleTypes.LARGE_SMOKE
				|| t == net.minecraft.particle.ParticleTypes.CAMPFIRE_COSY_SMOKE || t == net.minecraft.particle.ParticleTypes.CAMPFIRE_SIGNAL_SMOKE
				|| t == net.minecraft.particle.ParticleTypes.POOF || t == net.minecraft.particle.ParticleTypes.CLOUD
				|| t == net.minecraft.particle.ParticleTypes.EXPLOSION || t == net.minecraft.particle.ParticleTypes.SPLASH
				|| t == net.minecraft.particle.ParticleTypes.BUBBLE || t == net.minecraft.particle.ParticleTypes.FALLING_WATER
				|| t == net.minecraft.particle.ParticleTypes.DRIPPING_WATER || t == net.minecraft.particle.ParticleTypes.WHITE_ASH
				|| t == net.minecraft.particle.ParticleTypes.ASH || t == net.minecraft.particle.ParticleTypes.SPORE_BLOSSOM_AIR
				|| t == net.minecraft.particle.ParticleTypes.FALLING_SPORE_BLOSSOM;
		return decorative && (++nitrogenium$thinCounter % 3) != 0;
	}

	/** Particles added as objects (block breaking, mods) count against the same cap. */
	@Inject(method = "addParticle(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$particleObjectCap(Particle particle, CallbackInfo ci) {
		if (nitrogenium$full()) {
			ci.cancel();
		} else {
			nitrogenium$count++;
		}
	}

	/** Re-count once per tick: renderers dropped dead particles and received the queued ones. */
	@Inject(method = "tick", at = @At("RETURN"))
	private void nitrogenium$recount(CallbackInfo ci) {
		int total = newParticles.size();
		for (ParticleRenderer<?> r : particles.values()) total += r.size();
		nitrogenium$count = total;
	}

	@Inject(method = "clearParticles", at = @At("RETURN"))
	private void nitrogenium$cleared(CallbackInfo ci) {
		nitrogenium$count = 0;
	}

	@Override
	public int nitrogenium$liveParticles() {
		return nitrogenium$count;
	}

	@Unique
	private boolean nitrogenium$full() {
		int max = NitrogeniumConfig.get().maxParticles;
		return max < 16384 && nitrogenium$count >= max;
	}
}
