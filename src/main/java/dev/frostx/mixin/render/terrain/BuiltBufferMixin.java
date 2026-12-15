package dev.frostx.mixin.render.terrain;

import dev.frostx.render.terrain.FaceRangeHolder;
import dev.frostx.render.terrain.FaceRanges;
import net.minecraft.client.render.BuiltBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BuiltBuffer.class)
public abstract class BuiltBufferMixin implements FaceRangeHolder {
	@Unique
	private FaceRanges frostx$faceRanges;

	@Override
	public FaceRanges frostx$getFaceRanges() {
		return frostx$faceRanges;
	}

	@Override
	public void frostx$setFaceRanges(FaceRanges ranges) {
		this.frostx$faceRanges = ranges;
	}
}
