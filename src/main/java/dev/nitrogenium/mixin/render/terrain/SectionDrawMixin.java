package dev.nitrogenium.mixin.render.terrain;

import net.minecraft.client.renderer.chunk.SectionMesh;
import dev.nitrogenium.render.region.ArenaHolder;
import dev.nitrogenium.render.region.ArenaSlice;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceRanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** The same for the record the draw list is built from. */
@Mixin(SectionMesh.SectionDraw.class)
public abstract class SectionDrawMixin implements FaceRangeHolder, ArenaHolder {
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
	private volatile boolean nitrogenium$regionShifted;

	@Override
	public boolean nitrogenium$isRegionShifted() {
		return nitrogenium$regionShifted;
	}

	@Override
	public void nitrogenium$setRegionShifted(boolean shifted) {
		this.nitrogenium$regionShifted = shifted;
	}

	@Unique
	private volatile ArenaSlice nitrogenium$slice;

	@Override
	public ArenaSlice nitrogenium$getSlice() {
		return nitrogenium$slice;
	}

	@Override
	public void nitrogenium$setSlice(ArenaSlice slice) {
		this.nitrogenium$slice = slice;
	}
}
