package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.FaceSorter;
import net.minecraft.client.render.BlockRenderLayer;
import net.minecraft.client.render.BuiltBuffer;
import com.mojang.blaze3d.systems.VertexSorter;
import net.minecraft.client.render.chunk.BlockBufferAllocatorStorage;
import net.minecraft.client.render.chunk.ChunkRendererRegion;
import net.minecraft.client.render.chunk.SectionBuilder;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import dev.nitrogenium.render.region.RegionRenderer;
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
	@Unique
	private static final ThreadLocal<int[]> nitrogenium$section = ThreadLocal.withInitial(() -> new int[3]);

	@Inject(method = "build", at = @At("HEAD"))
	private void nitrogenium$beginSection(ChunkSectionPos sectionPos, ChunkRendererRegion region, VertexSorter sorter,
			BlockBufferAllocatorStorage allocators, CallbackInfoReturnable<?> cir) {
		BlockPos min = sectionPos.getMinPos();
		FaceSorter.beginSection(min.getX(), min.getY(), min.getZ());
		dev.nitrogenium.render.terrain.BlockLightColors.scan(region, min.getX(), min.getY(), min.getZ());
		int[] s = nitrogenium$section.get();
		s[0] = sectionPos.getSectionX();
		s[1] = sectionPos.getSectionY();
		s[2] = sectionPos.getSectionZ();
	}

	@Redirect(method = "build",
			at = @At(value = "INVOKE", target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
	@SuppressWarnings({"rawtypes", "unchecked"})
	private Object nitrogenium$sortFaces(Map map, Object key, Object value) {
		if (key instanceof BlockRenderLayer layer && value instanceof BuiltBuffer built) {
			try {
				FaceSorter.sortIfEligible(layer, built);
			} catch (RuntimeException e) {
				// never break chunk building; the section simply renders without face culling
			}
			try {
				int[] s = nitrogenium$section.get();
				RegionRenderer.prepareOnWorker(layer, built, s[0], s[1], s[2]);
			} catch (RuntimeException e) {
				// the upload path shifts the vertices itself if this did not happen
			}
		}
		return map.put(key, value);
	}

	/** Tags leaves and plants for the built-in terrain shader (waving). */
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "build", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/block/BlockRenderManager;renderBlock(Lnet/minecraft/block/BlockState;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/world/BlockRenderView;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;ZLjava/util/List;)V"))
	private void nitrogenium$tagBlock(net.minecraft.client.render.block.BlockRenderManager manager, net.minecraft.block.BlockState state,
			BlockPos pos, net.minecraft.world.BlockRenderView world, net.minecraft.client.util.math.MatrixStack matrices,
			net.minecraft.client.render.VertexConsumer consumer, boolean cull, java.util.List<?> parts,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		boolean tagging = dev.nitrogenium.render.terrain.TerrainShader.tagging();
		int tag = tagging ? dev.nitrogenium.render.terrain.TerrainMaterial.classify(state) : 0;
		int code = tagging && dev.nitrogenium.render.terrain.BlockLightColors.enabled
				? dev.nitrogenium.render.terrain.BlockLightColors.code(pos.getX(), pos.getY(), pos.getZ()) : 0;
		if (code != 0) dev.nitrogenium.render.terrain.BlockLightColors.consumerClass = consumer == null ? "null" : consumer.getClass().getName();
		if ((tag != 0 || code != 0) && consumer instanceof dev.nitrogenium.render.terrain.MaterialTagged t) {
			t.nitrogenium$setMaterial(tag, ChunkSectionPos.getLocalCoord(pos.getY()));
			t.nitrogenium$setLightCode(code);
			if (code != 0) dev.nitrogenium.render.terrain.BlockLightColors.WRAPS.incrementAndGet();
			try {
				original.call(manager, state, pos, world, matrices, consumer, cull, parts);
			} finally {
				t.nitrogenium$setMaterial(0, 0);
				t.nitrogenium$setLightCode(0);
			}
		} else {
			original.call(manager, state, pos, world, matrices, consumer, cull, parts);
		}
	}

	/** Tags water for the built-in terrain shader. */
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "build", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/block/BlockRenderManager;renderFluid(Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/world/BlockRenderView;Lnet/minecraft/client/render/VertexConsumer;Lnet/minecraft/block/BlockState;Lnet/minecraft/fluid/FluidState;)V"))
	private void nitrogenium$tagFluid(net.minecraft.client.render.block.BlockRenderManager manager, BlockPos pos,
			net.minecraft.world.BlockRenderView world, net.minecraft.client.render.VertexConsumer consumer,
			net.minecraft.block.BlockState state, net.minecraft.fluid.FluidState fluid,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		boolean water = dev.nitrogenium.render.terrain.TerrainShader.tagging()
				&& fluid.isIn(net.minecraft.registry.tag.FluidTags.WATER);
		int code = dev.nitrogenium.render.terrain.TerrainShader.tagging() && dev.nitrogenium.render.terrain.BlockLightColors.enabled
				? dev.nitrogenium.render.terrain.BlockLightColors.code(pos.getX(), pos.getY(), pos.getZ()) : 0;
		if ((water || code != 0) && consumer instanceof dev.nitrogenium.render.terrain.MaterialTagged t) {
			if (water) t.nitrogenium$setMaterial(dev.nitrogenium.render.terrain.TerrainMaterial.WATER, 0);
			t.nitrogenium$setLightCode(code);
			try {
				original.call(manager, pos, world, consumer, state, fluid);
			} finally {
				t.nitrogenium$setMaterial(0, 0);
				t.nitrogenium$setLightCode(0);
			}
		} else {
			original.call(manager, pos, world, consumer, state, fluid);
		}
	}
}
