package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.nitrogenium.render.anim.AnimationVisibility;
import dev.nitrogenium.render.terrain.FaceRangeHolder;
import dev.nitrogenium.render.terrain.FaceSorter;
import dev.nitrogenium.render.terrain.SnapshotPool;
import java.util.Map;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * After each section layer mesh is finished (the {@code renderedLayers.put(layer, mesh)} call at the end
 * of {@code compile}): note which animated sprites it uses and group its quads by facing direction.
 */
@Mixin(SectionCompiler.class)
public abstract class SectionBuilderMixin {
	@Inject(method = "compile", at = @At("HEAD"))
	private void nitrogenium$beginSection(SectionPos sectionPos, RenderChunkRegion region, VertexSorting sorter,
			SectionBufferBuilderPack allocators, CallbackInfoReturnable<?> cir) {
		FaceSorter.beginSection(sectionPos.minBlockX(), sectionPos.minBlockY(), sectionPos.minBlockZ());
	}

	@WrapOperation(method = "compile",
			at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	@SuppressWarnings("rawtypes")
	private Object nitrogenium$sortFaces(Map map, Object key, Object value, Operation<Object> original) {
		if (key instanceof RenderType layer && value instanceof MeshData built) {
			try {
				// which animated terrain sprites this layer uses (water, lava, portal)
				((FaceRangeHolder) (Object) built).nitrogenium$setAnimMask(AnimationVisibility.scan(built));
			} catch (RuntimeException e) {
				// unknown mask: those sprites keep animating
			}
			try {
				FaceSorter.sortIfEligible(layer, built);
			} catch (RuntimeException e) {
				// never break chunk building; the section simply renders without face culling
			}
		}
		return original.call(map, key, value);
	}

	@Inject(method = "compile", at = @At("RETURN"))
	private void nitrogenium$endSection(SectionPos sectionPos, RenderChunkRegion region, VertexSorting sorter,
			SectionBufferBuilderPack allocators, CallbackInfoReturnable<?> cir) {
		SnapshotPool.releaseRegion(region);
	}
}
