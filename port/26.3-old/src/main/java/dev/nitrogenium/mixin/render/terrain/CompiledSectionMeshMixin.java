package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import java.util.Map;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The meshes are freed after the upload; what the draw list needs from them moves to the section's draw records. */
@Mixin(CompiledSectionMesh.class)
public abstract class CompiledSectionMeshMixin implements dev.nitrogenium.render.region.ArenaMesh {
	@org.spongepowered.asm.mixin.Unique
	private volatile dev.nitrogenium.render.region.ArenaSlice[] nitrogenium$slices;
	@org.spongepowered.asm.mixin.Unique
	private volatile boolean nitrogenium$others;

	@Override
	public dev.nitrogenium.render.region.ArenaSlice[] nitrogenium$arenaSlices() {
		return nitrogenium$slices;
	}

	@Override
	public void nitrogenium$setArenaSlice(int layer, dev.nitrogenium.render.region.ArenaSlice slice) {
		dev.nitrogenium.render.region.ArenaSlice[] a = nitrogenium$slices;
		if (a == null) a = new dev.nitrogenium.render.region.ArenaSlice[2];
		a[layer] = slice;
		nitrogenium$slices = a;
	}

	@Override
	public boolean nitrogenium$hasOtherLayers() {
		return nitrogenium$others;
	}

	@Inject(method = "<init>", at = @At("RETURN"))
	private void nitrogenium$keepFaceRanges(TranslucencyPointOfView view, SectionCompiler.Results results, long startTime, CallbackInfo ci) {
		for (Map.Entry<ChunkSectionLayer, MeshData> e : results.renderedLayers.entrySet()) {
			SectionMesh.SectionDraw draw = ((SectionMesh) this).getSectionDraw(e.getKey());
			if (draw == null) continue;
			FaceRangeHolder from = (FaceRangeHolder) (Object) e.getValue(), to = (FaceRangeHolder) (Object) draw;
			to.nitrogenium$setFaceRanges(from.nitrogenium$getFaceRanges());
			to.nitrogenium$setAnimMask(from.nitrogenium$getAnimMask());
			to.nitrogenium$setRegionShifted(from.nitrogenium$isRegionShifted());
			if (!from.nitrogenium$isRegionShifted()) nitrogenium$others = true;
		}
	}
}
