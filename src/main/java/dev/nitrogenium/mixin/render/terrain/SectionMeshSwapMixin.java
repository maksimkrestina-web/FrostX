package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.region.ShadowRenderer;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Built-in shadows keep the terrain part of their map until a section nearby shows a new mesh. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class SectionMeshSwapMixin {
	@Shadow
	public abstract long getSectionNode();

	@Inject(method = "setSectionMesh", at = @At("RETURN"))
	private void nitrogenium$terrainChanged(SectionMesh mesh, CallbackInfoReturnable<SectionMesh> cir) {
		ShadowRenderer.terrainChanged(getSectionNode());
	}
}
