package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.render.cull.Cullable;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Entity.class)
public abstract class EntityCullableMixin implements Cullable {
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
