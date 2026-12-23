package dev.nitrogenium.mixin.render.terrain;

import net.minecraft.client.renderer.chunk.SectionMesh;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceRanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** The same for the record the draw list is built from. */
@Mixin(SectionMesh.SectionDraw.class)
public abstract class SectionDrawMixin implements FaceRangeHolder {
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
}
