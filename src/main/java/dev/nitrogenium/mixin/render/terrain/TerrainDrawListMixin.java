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
	}

	@Inject(method = "prepareChunkRenders", at = @At("RETURN"))
	private void nitrogenium$endDrawList(Matrix4fc modelView, CallbackInfoReturnable<?> cir) {
		RegionRenderer.countDraws(FaceCulling.drawCalls(), FaceCulling.drawCalls());
		FrameProfiler.end(FrameProfiler.DRAW);
	}

	/** A layer with no face towards the camera is skipped like a missing one. */
	@WrapOperation(method = "prepareChunkRenders", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionMesh;getSectionDraw(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;)Lnet/minecraft/client/renderer/chunk/SectionMesh$SectionDraw;"))
	private SectionMesh.SectionDraw nitrogenium$selectFaces(SectionMesh mesh, ChunkSectionLayer layer, Operation<SectionMesh.SectionDraw> original) {
		SectionMesh.SectionDraw draw = original.call(mesh, layer);
		if (draw == null) return null;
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
