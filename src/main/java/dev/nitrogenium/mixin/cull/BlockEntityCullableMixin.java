package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.render.cull.Cullable;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockEntity.class)
public abstract class BlockEntityCullableMixin implements Cullable {
	/** {@code wave << 1 | occluded}, written by the occlusion worker in one go; -2 = never tested. */
	@Unique
	private volatile int nitrogenium$result = -2;

	@Override
	public boolean nitrogenium$isOccluded() {
		return (nitrogenium$result & 1) != 0;
	}

	@Override
	public void nitrogenium$setOccluded(boolean occluded) {
		int r = nitrogenium$result;
		nitrogenium$result = (r & ~1) | (occluded ? 1 : 0);
	}

	@Override
	public void nitrogenium$setResult(boolean occluded, int wave) {
		nitrogenium$result = (wave << 1) | (occluded ? 1 : 0);
	}

	@Override
	public int nitrogenium$result() {
		return nitrogenium$result;
	}

	@Unique
	private int nitrogenium$wave = -1;
	@Unique
	private double nitrogenium$testX, nitrogenium$testY, nitrogenium$testZ;

	@Override
	public boolean nitrogenium$needsTest(int wave, double x, double y, double z) {
		double dx = x - nitrogenium$testX, dy = y - nitrogenium$testY, dz = z - nitrogenium$testZ;
		if (wave == nitrogenium$wave && dx * dx + dy * dy + dz * dz < 0.0625) return false;
		nitrogenium$wave = wave;
		nitrogenium$testX = x;
		nitrogenium$testY = y;
		nitrogenium$testZ = z;
		return true;
	}

	@Unique
	private boolean nitrogenium$distanceHidden;

	@Override
	public boolean nitrogenium$distanceHidden() {
		return nitrogenium$distanceHidden;
	}

	@Override
	public void nitrogenium$setDistanceHidden(boolean hidden) {
		this.nitrogenium$distanceHidden = hidden;
	}
}
