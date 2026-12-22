package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceRanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Face ranges and animated sprites of a mesh, on their way from the build worker to the compiled section. */
@Mixin(MeshData.class)
public abstract class BuiltBufferMixin implements FaceRangeHolder {
	@Unique
	private FaceRanges nitrogenium$faceRanges;
	@Unique
	private int nitrogenium$animMask;

	@Override
	public FaceRanges nitrogenium$getFaceRanges() {
		return nitrogenium$faceRanges;
	}

	@Override
	public void nitrogenium$setFaceRanges(FaceRanges ranges) {
		this.nitrogenium$faceRanges = ranges;
	}

	@Override
	public int nitrogenium$getAnimMask() {
		return nitrogenium$animMask;
	}

	@Override
	public void nitrogenium$setAnimMask(int mask) {
		this.nitrogenium$animMask = mask;
	}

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
}
