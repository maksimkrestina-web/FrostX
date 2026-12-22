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
public abstract class VertexBufferMixin implements FaceRangeCarrier {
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
