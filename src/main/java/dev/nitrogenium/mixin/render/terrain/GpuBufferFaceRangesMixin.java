package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.buffers.GpuBuffer;
import dev.nitrogenium.render.terrain.FaceRangeCarrier;
import dev.nitrogenium.render.terrain.FaceRanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Face ranges stored next to the section's vertex buffer (replaces a per-frame WeakHashMap lookup). */
@Mixin(GpuBuffer.class)
public abstract class GpuBufferFaceRangesMixin implements FaceRangeCarrier {
	@Unique
	private FaceRanges nitrogenium$bufferFaceRanges;

	@Override
	public FaceRanges nitrogenium$getBufferFaceRanges() {
		return nitrogenium$bufferFaceRanges;
	}

	@Override
	public void nitrogenium$setBufferFaceRanges(FaceRanges ranges) {
		this.nitrogenium$bufferFaceRanges = ranges;
	}
}
