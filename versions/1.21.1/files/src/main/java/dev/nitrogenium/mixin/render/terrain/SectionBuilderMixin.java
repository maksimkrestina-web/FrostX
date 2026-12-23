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
	@org.spongepowered.asm.mixin.Unique
	private static final ThreadLocal<long[]> nitrogenium$section = ThreadLocal.withInitial(() -> new long[1]);

	@Inject(method = "compile", at = @At("HEAD"))
	private void nitrogenium$beginSection(SectionPos sectionPos, RenderChunkRegion region, VertexSorting sorter,
			SectionBufferBuilderPack allocators, CallbackInfoReturnable<?> cir) {
		nitrogenium$section.get()[0] = sectionPos.asLong();
		FaceSorter.beginSection(sectionPos.minBlockX(), sectionPos.minBlockY(), sectionPos.minBlockZ());
		int ox = sectionPos.minBlockX(), oy = sectionPos.minBlockY(), oz = sectionPos.minBlockZ();
		dev.nitrogenium.render.terrain.BlockLightColors.scan(region, ox, oy, oz);
		dev.nitrogenium.render.terrain.SectionContext.begin(region, ox, oy, oz);
	}

	@WrapOperation(method = "compile",
			at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	@SuppressWarnings("rawtypes")
	private Object nitrogenium$sortFaces(Map map, Object key, Object value, Operation<Object> original) {
		if (key instanceof RenderType layer && value instanceof MeshData built) {
			dev.nitrogenium.render.terrain.SectionContext ctx = dev.nitrogenium.render.terrain.SectionContext.current();
			if (ctx != null) {
				try {
					// material tags and colored-light codes, while positions are still section-relative
					dev.nitrogenium.render.terrain.MaterialTagger.tag(built, ctx, layer == RenderType.translucent());
				} catch (RuntimeException e) {
					// never break chunk building; the section simply renders without terrain effects
				}
			}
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
			try {
				dev.nitrogenium.render.region.RegionRenderer.prepareOnWorker(layer, built, nitrogenium$section.get()[0]);
			} catch (RuntimeException e) {
				// not shifted: this layer takes vanilla's path
			}
		}
		return original.call(map, key, value);
	}

	@Inject(method = "compile", at = @At("RETURN"))
	private void nitrogenium$endSection(SectionPos sectionPos, RenderChunkRegion region, VertexSorting sorter,
			SectionBufferBuilderPack allocators, CallbackInfoReturnable<?> cir) {
		dev.nitrogenium.render.terrain.SectionContext.end();
		SnapshotPool.releaseRegion(region);
	}
}
