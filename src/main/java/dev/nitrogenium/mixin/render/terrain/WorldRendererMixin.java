package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.region.RegionRenderer;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.ChunkBuilderMode;
import net.minecraft.client.render.WorldRenderer;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(WorldRenderer.class)
public abstract class WorldRendererMixin {
	/** One copy of the model-view matrix per renderBlockLayers call, shared by every section's uniform value. */
	@Unique
	private static org.joml.Matrix4f nitrogenium$sharedModelView;
	@Unique
	private static Matrix4fc nitrogenium$sharedSource;

	@Inject(method = "renderBlockLayers", at = @At("HEAD"))
	private void nitrogenium$beginDrawList(Matrix4fc matrix, double cameraX, double cameraY, double cameraZ,
			CallbackInfoReturnable<?> cir) {
		nitrogenium$sharedSource = matrix;
		nitrogenium$sharedModelView = new org.joml.Matrix4f(matrix);
		FrameProfiler.begin(FrameProfiler.DRAW);
		FaceCulling.beginFrame(cameraX, cameraY, cameraZ);
		RegionRenderer.beginFrame();
		dev.nitrogenium.render.anim.AnimationVisibility.beginFrame(net.minecraft.client.MinecraftClient.getInstance());
	}

	@Inject(method = "renderBlockLayers", at = @At("RETURN"))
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
	@WrapOperation(method = "renderBlockLayers", at = @At(value = "NEW", target = "(Lorg/joml/Matrix4fc;)Lorg/joml/Matrix4f;"))
	private org.joml.Matrix4f nitrogenium$shareModelView(Matrix4fc source, Operation<org.joml.Matrix4f> original) {
		org.joml.Matrix4f shared = nitrogenium$sharedModelView;
		return shared != null && source == nitrogenium$sharedSource ? shared : original.call(source);
	}

	/** {@code BlockRenderLayer.values()} clones the enum array on every call; the loop only reads it. */
	@Unique
	private static final net.minecraft.client.render.BlockRenderLayer[] NITROGENIUM$LAYERS = net.minecraft.client.render.BlockRenderLayer.values();

	@WrapOperation(method = "renderBlockLayers", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/BlockRenderLayer;values()[Lnet/minecraft/client/render/BlockRenderLayer;"))
	private net.minecraft.client.render.BlockRenderLayer[] nitrogenium$sharedLayers(Operation<net.minecraft.client.render.BlockRenderLayer[]> original) {
		return NITROGENIUM$LAYERS;
	}

	/** Splits each section draw into the ranges that face the camera. */
	@WrapOperation(method = "renderBlockLayers",
			at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
	@SuppressWarnings("rawtypes")
	private boolean nitrogenium$cullFaces(List list, Object element, Operation<Boolean> original) {
		if (element instanceof com.mojang.blaze3d.systems.RenderPass.RenderObject<?> ro
				&& ro.vertexBuffer() instanceof dev.nitrogenium.render.terrain.FaceRangeCarrier c) {
			dev.nitrogenium.render.anim.AnimationVisibility.markDrawn(c.nitrogenium$getAnimMask());
		}
		if (RegionRenderer.tryHandle(list, element)) return true;
		return FaceCulling.add(list, element, original);
	}

	/**
	 * "Don't wait for chunk rebuilds": vanilla's semi-blocking / fully-blocking chunk modes rebuild
	 * nearby sections synchronously on the render thread (tens of ms per section on phones). With
	 * the option on, Nitrogenium treats the mode as threaded so those rebuilds run on worker threads.
	 */
	@ModifyExpressionValue(method = "updateChunks",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/option/SimpleOption;getValue()Ljava/lang/Object;"))
	private Object nitrogenium$deferChunkRebuilds(Object value) {
		if (value instanceof ChunkBuilderMode && NitrogeniumConfig.get().alwaysDeferChunkUpdates) {
			ChunkBuilderMode threaded = nitrogenium$threadedMode();
			if (threaded != null) return threaded;
		}
		return value;
	}

	@Unique
	private static ChunkBuilderMode nitrogenium$threaded;
	@Unique
	private static boolean nitrogenium$threadedResolved;

	@Unique
	private static ChunkBuilderMode nitrogenium$threadedMode() {
		if (!nitrogenium$threadedResolved) {
			nitrogenium$threadedResolved = true;
			try {
				nitrogenium$threaded = ChunkBuilderMode.valueOf("NONE");
			} catch (IllegalArgumentException e) {
				nitrogenium$threaded = null;
			}
		}
		return nitrogenium$threaded;
	}

	@Inject(method = "updateChunks", at = @At("HEAD"))
	private void nitrogenium$beginChunks(Camera camera, CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.CHUNKS);
		dev.nitrogenium.render.terrain.SnapshotPool.beginFrame(true);
	}

	@Inject(method = "updateChunks", at = @At("RETURN"))
	private void nitrogenium$endChunks(Camera camera, CallbackInfo ci) {
		dev.nitrogenium.render.terrain.SnapshotPool.endFrame();
		FrameProfiler.end(FrameProfiler.CHUNKS);
	}
}
