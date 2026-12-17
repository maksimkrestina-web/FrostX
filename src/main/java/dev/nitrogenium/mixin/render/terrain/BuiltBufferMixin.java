package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceRanges;
import net.minecraft.client.render.BuiltBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BuiltBuffer.class)
public abstract class BuiltBufferMixin implements FaceRangeHolder {
	@Unique
	private FaceRanges nitrogenium$faceRanges;

	@Unique
	private boolean nitrogenium$regionShifted;

	@Override
	public boolean nitrogenium$isRegionShifted() {
		return nitrogenium$regionShifted;
	}

	@Override
	public void nitrogenium$setRegionShifted(boolean shifted) {
		this.nitrogenium$regionShifted = shifted;
	}

	@Override
	public FaceRanges nitrogenium$getFaceRanges() {
		return nitrogenium$faceRanges;
	}

	@Override
	public void nitrogenium$setFaceRanges(FaceRanges ranges) {
		this.nitrogenium$faceRanges = ranges;
	}
}
