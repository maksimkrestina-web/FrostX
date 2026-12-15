package dev.frostx.mixin.render.terrain;

import dev.frostx.render.terrain.FaceSorter;
import net.minecraft.client.render.BlockRenderLayer;
import net.minecraft.client.render.BuiltBuffer;
import com.mojang.blaze3d.systems.VertexSorter;
import net.minecraft.client.render.chunk.BlockBufferAllocatorStorage;
import net.minecraft.client.render.chunk.ChunkRendererRegion;
import net.minecraft.client.render.chunk.SectionBuilder;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/**
 * After each section layer mesh is finished (the {@code buffers.put(layer, builtBuffer)} call at the
 * end of {@code build}), group its quads by facing direction.
 */
@Mixin(SectionBuilder.class)
public abstract class SectionBuilderMixin {
	@Inject(method = "build", at = @At("HEAD"))
	private void frostx$beginSection(ChunkSectionPos sectionPos, ChunkRendererRegion region, VertexSorter sorter,
			BlockBufferAllocatorStorage allocators, CallbackInfoReturnable<?> cir) {
		BlockPos min = sectionPos.getMinPos();
		FaceSorter.beginSection(min.getX(), min.getY(), min.getZ());
	}

	@Redirect(method = "build",
			at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	@SuppressWarnings({"rawtypes", "unchecked"})
	private Object frostx$sortFaces(Map map, Object key, Object value) {
		if (key instanceof BlockRenderLayer layer && value instanceof BuiltBuffer built) {
			try {
				FaceSorter.sortIfEligible(layer, built);
			} catch (RuntimeException e) {
				// never break chunk building; the section simply renders without face culling
			}
		}
		return map.put(key, value);
	}
}
