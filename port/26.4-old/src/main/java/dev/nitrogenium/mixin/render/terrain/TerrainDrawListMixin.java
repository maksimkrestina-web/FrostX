package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.render.anim.AnimationVisibility;
import dev.nitrogenium.render.region.RegionRenderer;
import dev.nitrogenium.render.terrain.FaceCulling;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.DynamicGpuData;
import org.spongepowered.asm.mixin.Shadow;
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
	@Shadow
	public abstract boolean isChunkRenderingUsingMultiDrawIndirect();

	@Inject(method = "extractSectionDrawGroups", at = @At("HEAD"))
	private void nitrogenium$beginDrawList(boolean flag, List<?> infos, Map<?, ? extends List<?>> groups, CallbackInfoReturnable<Integer> cir) {
		FrameProfiler.begin(FrameProfiler.DRAW);
		Minecraft client = Minecraft.getInstance();
		var camera = client.gameRenderer.mainCamera().position();
		FaceCulling.beginFrame(camera.x, camera.y, camera.z, isChunkRenderingUsingMultiDrawIndirect());
		AnimationVisibility.beginFrame(client);
	}

	@Inject(method = "extractSectionDrawGroups", at = @At("RETURN"))
	private void nitrogenium$endDrawList(boolean flag, List<?> infos, Map<?, ? extends List<?>> groups, CallbackInfoReturnable<Integer> cir) {
		int calls = 0;
		if (isChunkRenderingUsingMultiDrawIndirect()) {
			for (List<?> layer : groups.values()) calls += layer.size();
		} else {
			calls = FaceCulling.drawCalls();
		}
		RegionRenderer.countDraws(calls, infos.size());
		FrameProfiler.end(FrameProfiler.DRAW);
	}

	/** {@code values()} clones the enum array on every call, once per visible section; the loop only reads it. */
	@org.spongepowered.asm.mixin.Unique
	private static ChunkSectionLayer[] nitrogenium$layers;

	@WrapOperation(method = "extractSectionDrawGroups", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;values()[Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;"))
	private ChunkSectionLayer[] nitrogenium$sharedLayers(Operation<ChunkSectionLayer[]> original) {
		// Filled on first use: LevelRenderer is initialised while RenderPipelines still is, and touching
		// ChunkSectionLayer then would leave its layers without pipelines for good (crash on 26.3).
		ChunkSectionLayer[] layers = nitrogenium$layers;
		if (layers == null) nitrogenium$layers = layers = original.call();
		return layers;
	}

	/** A layer with no face towards the camera is skipped like a missing one. */
	@WrapOperation(method = "extractSectionDrawGroups", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionMesh;getSectionDraw(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;)Lnet/minecraft/client/renderer/chunk/SectionMesh$SectionDraw;"))
	private SectionMesh.SectionDraw nitrogenium$selectFaces(SectionMesh mesh, ChunkSectionLayer layer, Operation<SectionMesh.SectionDraw> original) {
		SectionMesh.SectionDraw draw = original.call(mesh, layer);
		if (draw == null) return null;
		return FaceCulling.select((FaceRangeHolder) (Object) draw, draw.indexCount()) ? draw : null;
	}

	/** Queues only the selected index ranges of the layer. */
	@WrapOperation(method = "extractSectionDrawGroups", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
	@SuppressWarnings({"unchecked", "rawtypes"})
	private boolean nitrogenium$addDraw(List list, Object element, Operation<Boolean> original) {
		if (!(element instanceof DynamicGpuData.IndexedDraw d)) return original.call(list, element);
		int parts = FaceCulling.parts();
		if (parts == 0) {
			FaceCulling.countDraws(1);
			return original.call(list, element);
		}
		for (int i = 0; i < parts; i++) {
			list.add(new DynamicGpuData.IndexedDraw(FaceCulling.quads(i) * 6, d.instanceCount(),
					d.firstIndex() + FaceCulling.start(i) * 6, d.baseVertex(), d.baseInstance()));
		}
		FaceCulling.countDraws(parts);
		return true;
	}
}
