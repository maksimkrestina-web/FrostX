package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.nitrogenium.render.terrain.FaceRangeCarrier;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceRanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The face ranges and sprite mask of a section mesh move with it into its vertex buffer. */
@Mixin(VertexBuffer.class)
public abstract class VertexBufferMixin implements FaceRangeCarrier, dev.nitrogenium.render.region.ArenaHolder {
	@Shadow
	private RenderSystem.AutoStorageIndexBuffer sequentialIndices;
	@Shadow
	private int indexCount;
	@Shadow
	private VertexFormat.Mode mode;

	@Shadow
	protected abstract VertexFormat.IndexType getIndexType();

	@Unique
	private FaceRanges nitrogenium$faceRanges;
	@Unique
	private int nitrogenium$animMask;
	/** Set on the render thread, taken by the build worker that queues the upload. */
	@Unique
	private volatile boolean nitrogenium$urgent;

	@Unique
	private dev.nitrogenium.render.region.ArenaSlice nitrogenium$slice;

	@Override
	public dev.nitrogenium.render.region.ArenaSlice nitrogenium$getSlice() {
		return nitrogenium$slice;
	}

	@Override
	public void nitrogenium$dropSlice() {
		if (nitrogenium$slice == null) return;
		nitrogenium$slice.close();
		nitrogenium$slice = null;
	}

	@Shadow
	public abstract boolean isInvalid();

	@Inject(method = "close", at = @At("HEAD"))
	private void nitrogenium$closeSlice(CallbackInfo ci) {
		nitrogenium$dropSlice();
	}

	/** Region renderer: a mesh in region space goes to the region's buffer; this buffer only remembers where. */
	@Inject(method = "upload", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$toArena(MeshData mesh, CallbackInfo ci) {
		boolean shifted = ((FaceRangeHolder) (Object) mesh).nitrogenium$isRegionShifted();
		if ((!shifted && nitrogenium$slice == null) || isInvalid()) return;
		int hint = nitrogenium$slice == null ? -1 : dev.nitrogenium.render.region.RegionRenderer.hint(nitrogenium$slice, mesh);
		nitrogenium$dropSlice();
		if (!shifted) return;
		nitrogenium$slice = dev.nitrogenium.render.region.RegionRenderer.upload(mesh, hint);
		if (nitrogenium$slice == null) return; // back in section space: vanilla's path
		nitrogenium$faceRanges = null;
		nitrogenium$animMask = ((FaceRangeHolder) (Object) mesh).nitrogenium$getAnimMask();
		mesh.close();
		ci.cancel();
	}

	@Inject(method = "upload", at = @At("HEAD"))
	private void nitrogenium$takeMeshInfo(MeshData mesh, CallbackInfo ci) {
		FaceRangeHolder holder = (FaceRangeHolder) (Object) mesh;
		nitrogenium$faceRanges = holder.nitrogenium$getFaceRanges();
		nitrogenium$animMask = holder.nitrogenium$getAnimMask();
	}

	@Override
	public FaceRanges nitrogenium$getBufferFaceRanges() {
		return nitrogenium$faceRanges;
	}

	@Override
	public int nitrogenium$getAnimMask() {
		return nitrogenium$animMask;
	}

	@Override
	public boolean nitrogenium$sharedQuadIndices(int quads) {
		return sequentialIndices != null && mode == VertexFormat.Mode.QUADS && indexCount == quads * 6;
	}

	@Override
	public void nitrogenium$drawQuads(int firstQuad, int quads) {
		VertexFormat.IndexType type = getIndexType();
		GlStateManager._drawElements(mode.asGLMode, quads * 6, type.asGLType, (long) firstQuad * 6L * type.bytes);
	}

	@Override
	public void nitrogenium$markUrgent() {
		nitrogenium$urgent = true;
	}

	@Override
	public boolean nitrogenium$takeUrgent() {
		if (!nitrogenium$urgent) return false;
		nitrogenium$urgent = false;
		return true;
	}
}
