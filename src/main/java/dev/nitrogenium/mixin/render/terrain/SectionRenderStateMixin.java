package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.nitrogenium.render.region.RegionRenderer;
import net.minecraft.client.render.SectionRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;

/**
 * Inside each terrain layer's render pass, issues the region renderer's batched draws right after
 * vanilla's remaining per-section draws (same pass, pipeline, textures and render target).
 */
@Mixin(SectionRenderState.class)
public abstract class SectionRenderStateMixin {
	@Redirect(method = "renderSection", at = @At(value = "INVOKE",
			target = "Ljava/util/EnumMap;get(Ljava/lang/Object;)Ljava/lang/Object;"))
	@SuppressWarnings("rawtypes")
	private Object nitrogenium$trackLayer(EnumMap map, Object layer) {
		RegionRenderer.setCurrentLayer(layer);
		return map.get(layer);
	}

	@Redirect(method = "renderSection", at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z"))
	@SuppressWarnings("rawtypes")
	private boolean nitrogenium$notEmptyWithRegions(List list) {
		return list.isEmpty() && !RegionRenderer.hasDraws();
	}

	@Redirect(method = "renderSection", at = @At(value = "INVOKE",
			target = "Lcom/mojang/blaze3d/systems/RenderPass;drawMultipleIndexed(Ljava/util/Collection;Lcom/mojang/blaze3d/buffers/GpuBuffer;Lcom/mojang/blaze3d/vertex/VertexFormat$IndexType;Ljava/util/Collection;Ljava/lang/Object;)V"))
	@SuppressWarnings({"rawtypes", "unchecked"})
	private void nitrogenium$drawWithRegions(RenderPass pass, Collection objects, GpuBuffer indexBuffer,
			VertexFormat.IndexType indexType, Collection uniformNames, Object userData) {
		if (!objects.isEmpty()) {
			RegionRenderer.countVanillaDraws(objects.size());
			pass.drawMultipleIndexed(objects, indexBuffer, indexType, uniformNames, userData);
		}
		RegionRenderer.drawLayer(pass, uniformNames, userData);
	}
}
