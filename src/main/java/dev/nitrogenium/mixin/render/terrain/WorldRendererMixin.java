package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.region.RegionRenderer;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.PrioritizeChunkUpdates;
import net.minecraft.client.renderer.LevelRenderer;

@Mixin(LevelRenderer.class)
public abstract class WorldRendererMixin {
	/** One copy of the model-view matrix per renderBlockLayers call, shared by every section's uniform value. */
	@Unique
	private static org.joml.Matrix4f nitrogenium$sharedModelView;
	@Unique
	private static Matrix4fc nitrogenium$sharedSource;

	@Inject(method = "prepareChunkRenders", at = @At("HEAD"))
	private void nitrogenium$beginDrawList(Matrix4fc matrix, double cameraX, double cameraY, double cameraZ,
			CallbackInfoReturnable<?> cir) {
		nitrogenium$sharedSource = matrix;
		nitrogenium$sharedModelView = new org.joml.Matrix4f(matrix);
		FrameProfiler.begin(FrameProfiler.DRAW);
		FaceCulling.beginFrame(cameraX, cameraY, cameraZ);
		RegionRenderer.beginFrame();
		nitrogenium$now = net.minecraft.util.Util.getMillis();
		dev.nitrogenium.render.anim.AnimationVisibility.beginFrame(net.minecraft.client.Minecraft.getInstance());
	}

	@Inject(method = "prepareChunkRenders", at = @At("RETURN"))
	private void nitrogenium$endDrawList(Matrix4fc matrix, double cameraX, double cameraY, double cameraZ,
			CallbackInfoReturnable<?> cir) {
		RegionRenderer.endCollect();
		nitrogenium$sharedSource = null; // the frame's camera matrix is not kept past this call
		FrameProfiler.end(FrameProfiler.DRAW);
	}

	/**
	 * Vanilla copies the model-view matrix for every visible section (one Matrix4f each, every frame;
	 * the largest allocation site of the render thread in the profile). The copies are only read when
	 * the section uniforms are written at the end of this method, so all sections share one.
	 */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "NEW", target = "(Lorg/joml/Matrix4fc;)Lorg/joml/Matrix4f;"))
	private org.joml.Matrix4f nitrogenium$shareModelView(Matrix4fc source, Operation<org.joml.Matrix4f> original) {
		org.joml.Matrix4f shared = nitrogenium$sharedModelView;
		return shared != null && source == nitrogenium$sharedSource ? shared : original.call(source);
	}

	/** Asked once per visible section; each question is a native call. */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMillis()J"))
	private long nitrogenium$sharedTime(Operation<Long> original) {
		return nitrogenium$now;
	}

	/** {@code BlockRenderLayer.values()} clones the enum array on every call; the loop only reads it. */
	@Unique
	private static net.minecraft.client.renderer.chunk.ChunkSectionLayer[] nitrogenium$layers;

	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;values()[Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;"))
	private net.minecraft.client.renderer.chunk.ChunkSectionLayer[] nitrogenium$sharedLayers(Operation<net.minecraft.client.renderer.chunk.ChunkSectionLayer[]> original) {
		// Filled on first use, not while the class loads: the layers need finished render pipelines.
		if (nitrogenium$layers == null) nitrogenium$layers = original.call();
		return nitrogenium$layers;
	}

	@Unique
	private long nitrogenium$now;

	/** Sections with nothing but arena layers never reach the game's loop. */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE",
			target = "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;listIterator(I)Lit/unimi/dsi/fastutil/objects/ObjectListIterator;"))
	private it.unimi.dsi.fastutil.objects.ObjectListIterator<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection> nitrogenium$loop(it.unimi.dsi.fastutil.objects.ObjectArrayList<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection> sections, int start,
			Operation<it.unimi.dsi.fastutil.objects.ObjectListIterator<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection>> original) {
		return RegionRenderer.regionCount() == 0 && !RegionRenderer.enabled() ? original.call(sections, start) : new dev.nitrogenium.render.region.SectionLoop(sections, nitrogenium$now);
	}

	/** For vanilla's loop, layers in a region arena do not exist. */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionMesh;getBuffers(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;)Lnet/minecraft/client/renderer/chunk/SectionBuffers;"))
	private net.minecraft.client.renderer.chunk.SectionBuffers nitrogenium$collect(net.minecraft.client.renderer.chunk.SectionMesh mesh,
			net.minecraft.client.renderer.chunk.ChunkSectionLayer layer, Operation<net.minecraft.client.renderer.chunk.SectionBuffers> original) {
		net.minecraft.client.renderer.chunk.SectionBuffers buffers = original.call(mesh, layer);
		if (buffers == null || !(buffers.getVertexBuffer() instanceof dev.nitrogenium.render.region.ArenaSlice)) return buffers;
		return null; // noted by SectionLoop already
	}

	/** After the section loop, before the uniform blocks are written. */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE", target = "Ljava/util/List;toArray([Ljava/lang/Object;)[Ljava/lang/Object;"))
	@SuppressWarnings({"rawtypes", "unchecked"})
	private Object[] nitrogenium$addRegions(List infos, Object[] type, Operation<Object[]> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) Matrix4fc modelView) {
		RegionRenderer.emitUniforms(infos, nitrogenium$sharedModelView);
		return original.call(infos, type);
	}

	/** Splits each section draw into the ranges that face the camera. */
	@WrapOperation(method = "prepareChunkRenders",
			at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
	@SuppressWarnings("rawtypes")
	private boolean nitrogenium$cullFaces(List list, Object element, Operation<Boolean> original) {
		if (element instanceof com.mojang.blaze3d.systems.RenderPass.Draw<?> ro
				&& ro.vertexBuffer() instanceof dev.nitrogenium.render.terrain.FaceRangeCarrier c) {
			dev.nitrogenium.render.anim.AnimationVisibility.markDrawn(c.nitrogenium$getAnimMask());
		}
		return FaceCulling.add(list, element, original);
	}

	/**
	 * "Don't wait for chunk rebuilds": vanilla's semi-blocking / fully-blocking chunk modes rebuild
	 * nearby sections synchronously on the render thread (tens of ms per section on phones). With
	 * the option on, Nitrogenium treats the mode as threaded so those rebuilds run on worker threads.
	 */
	@ModifyExpressionValue(method = "compileSections",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
	private Object nitrogenium$deferChunkRebuilds(Object value) {
		if (value instanceof PrioritizeChunkUpdates && NitrogeniumConfig.get().alwaysDeferChunkUpdates) {
			PrioritizeChunkUpdates threaded = nitrogenium$threadedMode();
			if (threaded != null) return threaded;
		}
		return value;
	}

	@Unique
	private static PrioritizeChunkUpdates nitrogenium$threaded;
	@Unique
	private static boolean nitrogenium$threadedResolved;

	@Unique
	private static PrioritizeChunkUpdates nitrogenium$threadedMode() {
		if (!nitrogenium$threadedResolved) {
			nitrogenium$threadedResolved = true;
			try {
				nitrogenium$threaded = PrioritizeChunkUpdates.valueOf("NONE");
			} catch (IllegalArgumentException e) {
				nitrogenium$threaded = null;
			}
		}
		return nitrogenium$threaded;
	}

	@Inject(method = "compileSections", at = @At("HEAD"))
	private void nitrogenium$beginChunks(Camera camera, CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.CHUNKS);
		dev.nitrogenium.render.terrain.SnapshotPool.beginFrame(true);
	}

	@Inject(method = "compileSections", at = @At("RETURN"))
	private void nitrogenium$endChunks(Camera camera, CallbackInfo ci) {
		dev.nitrogenium.render.terrain.SnapshotPool.endFrame();
		FrameProfiler.end(FrameProfiler.CHUNKS);
	}
}
