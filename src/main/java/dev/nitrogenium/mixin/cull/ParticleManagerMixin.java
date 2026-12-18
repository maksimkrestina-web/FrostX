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

/** Particle cap: explosions, farms and campfires cannot flood the frame with tens of thousands of particles. */
@Mixin(ParticleManager.class)
public abstract class ParticleManagerMixin {
	@Shadow
	@Final
	private Map<ParticleTextureSheet, ParticleRenderer<?>> particles;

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
		if (nitrogenium$full()) ci.cancel();
	}

	@Unique
	private boolean nitrogenium$full() {
		int max = NitrogeniumConfig.get().maxParticles;
		if (max >= 16384) return false;
		int total = 0;
		for (ParticleRenderer<?> r : particles.values()) total += r.size();
		return total >= max;
	}
}
