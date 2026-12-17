package dev.frostx.mixin.cull;

import dev.frostx.render.cull.Cullable;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Entity.class)
public abstract class EntityCullableMixin implements Cullable {
	@Unique
	private volatile boolean frostx$occluded;

	@Override
	public boolean frostx$isOccluded() {
		return frostx$occluded;
	}

	@Override
	public void frostx$setOccluded(boolean occluded) {
		this.frostx$occluded = occluded;
	}
}
