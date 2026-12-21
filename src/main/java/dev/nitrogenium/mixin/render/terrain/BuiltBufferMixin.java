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

	@Unique
	private int nitrogenium$animMask;

	@Override
	public int nitrogenium$getAnimMask() {
		return nitrogenium$animMask;
	}

	@Override
	public void nitrogenium$setAnimMask(int mask) {
		this.nitrogenium$animMask = mask;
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
