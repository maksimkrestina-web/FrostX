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
		if (nitrogenium$full()) cir.setReturnValue(null);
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
