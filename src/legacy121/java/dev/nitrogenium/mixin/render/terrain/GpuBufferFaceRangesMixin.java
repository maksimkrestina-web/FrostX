package dev.nitrogenium.mixin.render.terrain;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import dev.nitrogenium.render.terrain.FaceRangeCarrier;
import dev.nitrogenium.render.terrain.FaceRanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Face ranges stored next to the section's vertex buffer (replaces a per-frame WeakHashMap lookup). */
@Mixin(GpuBuffer.class)
public abstract class GpuBufferFaceRangesMixin implements FaceRangeCarrier {
	@Unique
	private FaceRanges nitrogenium$bufferFaceRanges;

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
	public FaceRanges nitrogenium$getBufferFaceRanges() {
		return nitrogenium$bufferFaceRanges;
	}

	@Override
	public void nitrogenium$setBufferFaceRanges(FaceRanges ranges) {
		this.nitrogenium$bufferFaceRanges = ranges;
	}
}
