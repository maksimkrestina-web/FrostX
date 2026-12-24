package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexSorting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

/**
 * After each section layer mesh is finished (the {@code buffers.put(layer, builtBuffer)} call at the
 * end of {@code build}): write the terrain shader's material tags,
 * note its animated sprites and group its faces by direction.
 */
@Mixin(SectionCompiler.class)
public abstract class SectionBuilderMixin {
	@org.spongepowered.asm.mixin.Unique
	private static final ThreadLocal<int[]> nitrogenium$section = ThreadLocal.withInitial(() -> new int[3]);

	@Inject(method = "compile", at = @At("HEAD"))
	private void nitrogenium$beginSection(SectionPos sectionPos, RenderSectionRegion region, VertexSorting sorter,
			SectionBufferBuilderPack allocators, CallbackInfoReturnable<?> cir) {
		BlockPos min = sectionPos.origin();
		int[] s = nitrogenium$section.get();
		s[0] = sectionPos.x();
		s[1] = sectionPos.y();
		s[2] = sectionPos.z();
		dev.nitrogenium.render.terrain.FaceSorter.beginSection(min.getX(), min.getY(), min.getZ());
		dev.nitrogenium.render.terrain.BlockLightColors.scan(region, min.getX(), min.getY(), min.getZ());
		dev.nitrogenium.render.terrain.SectionContext.begin(region, min.getX(), min.getY(), min.getZ());
	}

	@WrapOperation(method = "compile",
			at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	@SuppressWarnings({"rawtypes", "unchecked"})
	private Object nitrogenium$sortFaces(Map map, Object key, Object value, Operation<Object> original) {
		if (key instanceof ChunkSectionLayer layer && value instanceof MeshData built) {
			dev.nitrogenium.render.terrain.SectionContext ctx = dev.nitrogenium.render.terrain.SectionContext.current();
			if (ctx != null) {
				try {
					// material tags and colored-light codes, while positions are still section-relative
					dev.nitrogenium.render.terrain.MaterialTagger.tag(built, ctx, layer == ChunkSectionLayer.TRANSLUCENT);
				} catch (RuntimeException e) {
					// never break chunk building; the section simply renders without terrain effects
				}
			}
			try {
				// which animated terrain sprites this layer uses (water, lava, portal)
				((dev.nitrogenium.render.terrain.FaceRangeHolder) (Object) built)
						.nitrogenium$setAnimMask(dev.nitrogenium.render.anim.AnimationVisibility.scan(built));
			} catch (RuntimeException e) {
				// unknown mask: those sprites keep animating
			}
			try {
				dev.nitrogenium.render.terrain.FaceSorter.sortIfEligible(layer, built);
			} catch (RuntimeException e) {
				// never break chunk building; the section simply renders without face culling
			}
			try {
				int[] s = nitrogenium$section.get();
				dev.nitrogenium.render.region.RegionRenderer.prepareOnWorker(layer, built, s[0], s[1], s[2]);
			} catch (RuntimeException e) {
				// not shifted: this layer takes vanilla's path
			}
		}
		return original.call(map, key, value);
	}

	@Inject(method = "compile", at = @At("RETURN"))
	private void nitrogenium$endSection(SectionPos sectionPos, RenderSectionRegion region, VertexSorting sorter,
			SectionBufferBuilderPack allocators, CallbackInfoReturnable<?> cir) {
		dev.nitrogenium.render.terrain.SectionContext.end();
		dev.nitrogenium.render.terrain.SnapshotPool.releaseRegion(region);
	}
}
