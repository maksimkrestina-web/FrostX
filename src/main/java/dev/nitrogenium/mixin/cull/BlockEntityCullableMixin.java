package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.render.cull.Cullable;
import net.minecraft.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockEntity.class)
public abstract class BlockEntityCullableMixin implements Cullable {
	@Unique
	private volatile boolean nitrogenium$occluded;

	@Override
	public boolean nitrogenium$isOccluded() {
		return nitrogenium$occluded;
	}

	@Override
	public void nitrogenium$setOccluded(boolean occluded) {
		this.nitrogenium$occluded = occluded;
	}
}
