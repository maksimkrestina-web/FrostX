package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.mesh.Look;
import dev.nitrogenium.mesh.LookHolder;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** A place for what the mesher knows about the state: found without a table. */
@Mixin(BlockState.class)
public abstract class BlockStateMixin implements LookHolder {
	@Unique
	private volatile Look nitrogenium$look;

	@Override
	public Look nitrogenium$look() {
		return nitrogenium$look;
	}

	@Override
	public void nitrogenium$look(Look look) {
		nitrogenium$look = look;
	}
}
