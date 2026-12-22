package dev.nitrogenium.mixin.cull;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Particle position for the distance limit (the same fields vanilla's frustum test reads). */
@Mixin(Particle.class)
public interface ParticleAccessor {
	@Accessor("x")
	double nitrogenium$x();

	@Accessor("y")
	double nitrogenium$y();

	@Accessor("z")
	double nitrogenium$z();
}
