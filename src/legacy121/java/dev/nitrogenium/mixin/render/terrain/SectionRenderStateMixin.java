package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import dev.nitrogenium.render.region.RegionRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Collection;
import java.util.EnumMap;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;

/**
 * Inside each terrain layer's render pass, issues the region renderer's batched draws right after
 * vanilla's remaining per-section draws (same pass, pipeline, textures and render target).
 */
@Mixin(ChunkSectionsToRender.class)
public abstract class SectionRenderStateMixin {
	@WrapOperation(method = "renderGroup", at = @At(value = "INVOKE",
			target = "Ljava/util/EnumMap;get(Ljava/lang/Object;)Ljava/lang/Object;"))
	@SuppressWarnings("rawtypes")
	private Object nitrogenium$trackLayer(EnumMap map, Object layer, Operation<Object> original) {
		RegionRenderer.setCurrentLayer(layer);
		return original.call(map, layer);
	}

	@ModifyExpressionValue(method = "renderGroup", at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z"))
	private boolean nitrogenium$notEmptyWithRegions(boolean empty) {
		return empty && !RegionRenderer.hasDraws();
	}

	@WrapOperation(method = "renderGroup", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/frontend/FrontendRenderPass;drawMultipleIndexed(Ljava/util/Collection;Lcom/mojang/renderpearl/api/buffers/GpuBuffer;Lcom/mojang/renderpearl/api/vertex/VertexFormat$IndexType;Ljava/util/Collection;Ljava/lang/Object;)V"))
	@SuppressWarnings({"rawtypes", "unchecked"})
	private void nitrogenium$drawWithRegions(RenderPass pass, Collection objects, GpuBuffer indexBuffer,
			VertexFormat.IndexType indexType, Collection uniformNames, Object userData, Operation<Void> original) {
		if (!objects.isEmpty()) {
			RegionRenderer.countVanillaDraws(objects.size());
			original.call(pass, objects, indexBuffer, indexType, uniformNames, userData);
		}
		RegionRenderer.drawLayer(pass, uniformNames, userData);
	}
}
