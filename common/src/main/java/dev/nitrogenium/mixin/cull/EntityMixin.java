package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.cull.Hidden;
import dev.nitrogenium.cull.Hideable;
import dev.nitrogenium.governor.Pace;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Entity.class)
public abstract class EntityMixin implements Hideable {
	@Unique
	private Hidden.Memory nitrogenium$memory;

	@Override
	public Hidden.Memory nitrogenium$memory() {
		Hidden.Memory m = nitrogenium$memory;
		return m != null ? m : (nitrogenium$memory = new Hidden.Memory());
	}

	/** Mobs are drawn from nearer while the frame rate asked for is missed. */
	@ModifyVariable(method = "setViewScale", at = @At("HEAD"), argsOnly = true)
	private static double nitrogenium$nearer(double scale) {
		return scale * Pace.entities();
	}
}
