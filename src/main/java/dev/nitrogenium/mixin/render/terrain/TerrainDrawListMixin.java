package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.render.anim.AnimationVisibility;
import dev.nitrogenium.render.region.RegionRenderer;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionMesh;
import com.mojang.blaze3d.systems.RenderPass;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Terrain draw list. Vanilla queues every visible section layer whole; the faces of a layer are grouped by
 * direction when it is meshed, so the groups that point away from the camera are left out here.
 */
@Mixin(LevelRenderer.class)
public abstract class TerrainDrawListMixin {
	@Inject(method = "prepareChunkRenders", at = @At("HEAD"))
	private void nitrogenium$beginDrawList(Matrix4fc modelView, CallbackInfoReturnable<?> cir) {
		FrameProfiler.begin(FrameProfiler.DRAW);
		Minecraft client = Minecraft.getInstance();
		var camera = client.gameRenderer.getMainCamera().position();
		FaceCulling.beginFrame(camera.x, camera.y, camera.z, false);
		AnimationVisibility.beginFrame(client);
		RegionRenderer.beginFrame();
		nitrogenium$now = net.minecraft.util.Util.getMillis();
	}

	@Inject(method = "prepareChunkRenders", at = @At("RETURN"))
	private void nitrogenium$endDrawList(Matrix4fc modelView, CallbackInfoReturnable<?> cir) {
		RegionRenderer.countDraws(FaceCulling.drawCalls() + RegionRenderer.arenaDraws(), FaceCulling.drawCalls() + RegionRenderer.arenaSections());
		FrameProfiler.end(FrameProfiler.DRAW);
	}

	@org.spongepowered.asm.mixin.Unique
	private long nitrogenium$now;

	/** Sections with nothing but arena layers never reach the game's loop. */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE",
			target = "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;listIterator(I)Lit/unimi/dsi/fastutil/objects/ObjectListIterator;"))
	private it.unimi.dsi.fastutil.objects.ObjectListIterator<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection> nitrogenium$loop(it.unimi.dsi.fastutil.objects.ObjectArrayList<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection> sections, int start,
			Operation<it.unimi.dsi.fastutil.objects.ObjectListIterator<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection>> original) {
		return RegionRenderer.regionCount() == 0 && !RegionRenderer.enabled() ? original.call(sections, start) : new dev.nitrogenium.render.region.SectionLoop(sections, nitrogenium$now);
	}

	/** End of the section loop, before the uniform blocks are written: one draw group per layer for the region arenas. */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE", target = "Ljava/util/List;toArray([Ljava/lang/Object;)[Ljava/lang/Object;"))
	@SuppressWarnings({"unchecked", "rawtypes"})
	private Object[] nitrogenium$addRegions(List infos, Object[] type, Operation<Object[]> original,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) Matrix4fc modelView,
			@com.llamalad7.mixinextras.sugar.Local java.util.EnumMap groups) {
		RegionRenderer.emit(infos, groups, modelView);
		// the array passed in has the size the list had without the regions
		return original.call(infos, infos.toArray(new net.minecraft.client.renderer.DynamicUniforms.ChunkSectionInfo[0]));
	}

	@org.spongepowered.asm.mixin.injection.ModifyArg(method = "prepareChunkRenders", index = 2, at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;<init>(Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/EnumMap;I[Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V"))
	private int nitrogenium$indexCount(int maxIndices) {
		return Math.max(maxIndices, RegionRenderer.maxIndices());
	}

	/** Asked once per visible section; each question is a native call. */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMillis()J"))
	private long nitrogenium$sharedTime(Operation<Long> original) {
		return nitrogenium$now;
	}

	/** {@code values()} clones the enum array on every call, once per visible section; the loop only reads it. */
	@org.spongepowered.asm.mixin.Unique
	private static ChunkSectionLayer[] nitrogenium$layers;

	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;values()[Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;"))
	private ChunkSectionLayer[] nitrogenium$sharedLayers(Operation<ChunkSectionLayer[]> original) {
		// Filled on first use: LevelRenderer is initialised while RenderPipelines still is, and touching
		// ChunkSectionLayer then would leave its layers without pipelines for good (crash on 26.3).
		ChunkSectionLayer[] layers = nitrogenium$layers;
		if (layers == null) nitrogenium$layers = layers = original.call();
		return layers;
	}

	/** A layer with no face towards the camera is skipped like a missing one. */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionMesh;getSectionDraw(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;)Lnet/minecraft/client/renderer/chunk/SectionMesh$SectionDraw;"))
	private SectionMesh.SectionDraw nitrogenium$selectFaces(SectionMesh mesh, ChunkSectionLayer layer, Operation<SectionMesh.SectionDraw> original) {
		SectionMesh.SectionDraw draw = original.call(mesh, layer);
		if (draw == null) return null;
		if (((FaceRangeHolder) (Object) draw).nitrogenium$isRegionShifted()) {
			return null; // lies in a region arena: noted by SectionLoop already
		}
		return FaceCulling.select((FaceRangeHolder) (Object) draw, draw.indexCount()) ? draw : null;
	}

	/** Queues only the selected index ranges of the layer. */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
	@SuppressWarnings({"unchecked", "rawtypes"})
	private boolean nitrogenium$addDraw(List list, Object element, Operation<Boolean> original) {
		if (!(element instanceof RenderPass.Draw<?> d)) return original.call(list, element);
		int parts = FaceCulling.parts();
		if (parts == 0) {
			FaceCulling.countDraws(1);
			return original.call(list, element);
		}
		for (int i = 0; i < parts; i++) {
			list.add(new RenderPass.Draw(d.slot(), d.vertexBuffer(), d.indexBuffer(), d.indexType(),
					d.firstIndex() + FaceCulling.start(i) * 6, FaceCulling.quads(i) * 6, d.baseVertex(), d.uniformUploaderConsumer()));
		}
		FaceCulling.countDraws(parts);
		return true;
	}
}
