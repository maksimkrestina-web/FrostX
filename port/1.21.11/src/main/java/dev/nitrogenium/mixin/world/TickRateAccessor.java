package dev.nitrogenium.mixin.world;

import net.minecraft.world.TickRateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Without the message to the players that the game sends about it. */
@Mixin(TickRateManager.class)
public interface TickRateAccessor {
	@Accessor("isFrozen")
	boolean nitrogenium$frozen();

	@Accessor("isFrozen")
	void nitrogenium$freeze(boolean stands);
}
