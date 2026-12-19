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
}
