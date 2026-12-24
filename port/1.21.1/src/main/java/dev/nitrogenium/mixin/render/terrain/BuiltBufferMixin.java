package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceRanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(MeshData.class)
public abstract class BuiltBufferMixin implements FaceRangeHolder {
	@Unique
	private FaceRanges nitrogenium$faceRanges;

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

	@Unique
	private boolean nitrogenium$regionShifted;
	@Unique
	private long nitrogenium$regionSection;
	@Unique
	private int nitrogenium$arenaLayer = -1;

	@Override
	public long nitrogenium$getRegionSection() {
		return nitrogenium$regionSection;
	}

	@Override
	public boolean nitrogenium$isRegionShifted() {
		return nitrogenium$regionShifted;
	}

	@Override
	public int nitrogenium$getArenaLayer() {
		return nitrogenium$arenaLayer;
	}

	@Override
	public void nitrogenium$setRegionShifted(boolean shifted, long section, int layer) {
		this.nitrogenium$arenaLayer = layer;
		this.nitrogenium$regionShifted = shifted;
		this.nitrogenium$regionSection = section;
	}
}
