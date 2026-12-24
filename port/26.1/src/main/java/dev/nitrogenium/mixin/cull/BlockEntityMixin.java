package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.cull.Hidden;
import dev.nitrogenium.cull.Hideable;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockEntity.class)
public abstract class BlockEntityMixin implements Hideable {
	@Unique
	private Hidden.Memory nitrogenium$memory;

	@Override
	public Hidden.Memory nitrogenium$memory() {
		Hidden.Memory m = nitrogenium$memory;
		return m != null ? m : (nitrogenium$memory = new Hidden.Memory());
	}
}
