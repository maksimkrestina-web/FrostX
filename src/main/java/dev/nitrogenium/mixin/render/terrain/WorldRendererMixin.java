package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.render.anim.AnimationVisibility;
import dev.nitrogenium.render.region.RegionRenderer;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.terrain.FaceRangeCarrier;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.PrioritizeChunkUpdates;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class WorldRendererMixin {
	@Inject(method = "renderSectionLayer", at = @At("HEAD"))
	private void nitrogenium$beginLayer(RenderType layer, double x, double y, double z, Matrix4f view, Matrix4f projection, CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.DRAW);
	}

	@Inject(method = "renderSectionLayer", at = @At("RETURN"))
	private void nitrogenium$endLayer(RenderType layer, double x, double y, double z, Matrix4f view, Matrix4f projection, CallbackInfo ci) {
		FrameProfiler.end(FrameProfiler.DRAW);
	}

	@Unique
	private net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection nitrogenium$section;

	@WrapOperation(method = "renderSectionLayer", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;getCompiled()Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$CompiledSection;"))
	private net.minecraft.client.renderer.chunk.SectionRenderDispatcher.CompiledSection nitrogenium$rememberSection(
			net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection section,
			Operation<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.CompiledSection> original) {
		nitrogenium$section = section;
		return original.call(section);
	}

	/** A layer whose geometry lies in a region arena is noted for {@link #nitrogenium$drawRegions} and skipped here. */
	@WrapOperation(method = "renderSectionLayer", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$CompiledSection;isEmpty(Lnet/minecraft/client/renderer/RenderType;)Z"))
	private boolean nitrogenium$collect(net.minecraft.client.renderer.chunk.SectionRenderDispatcher.CompiledSection compiled, RenderType layer,
			Operation<Boolean> original) {
		boolean empty = original.call(compiled, layer);
		return RegionRenderer.collect(nitrogenium$section, layer, empty) || empty;
	}

	/** After the section loop, with the layer's shader still applied. */
	@Inject(method = "renderSectionLayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ShaderInstance;clear()V"))
	private void nitrogenium$drawRegions(RenderType layer, double x, double y, double z, Matrix4f view, Matrix4f projection, CallbackInfo ci) {
		RegionRenderer.drawLayer(layer, x, y, z);
	}

	/** Draws only the quad ranges of the section that face the camera. */
	@WrapOperation(method = "renderSectionLayer", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexBuffer;draw()V"))
	private void nitrogenium$cullFaces(VertexBuffer buffer, Operation<Void> original) {
		FaceRangeCarrier carrier = (FaceRangeCarrier) buffer;
		AnimationVisibility.markDrawn(carrier.nitrogenium$getAnimMask());
		int n = FaceCulling.draw(carrier);
		if (n < 0) {
			original.call(buffer);
			n = 1;
		}
		RegionRenderer.countDraws(n);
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
		// the terrain layers are drawn right after this
		net.minecraft.world.phys.Vec3 cam = camera.getPosition();
		FaceCulling.beginFrame(cam.x, cam.y, cam.z);
		RegionRenderer.beginFrame();
		AnimationVisibility.beginFrame(Minecraft.getInstance());
	}
}
