package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.textures.GpuSampler;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.gfx.Pass;
import dev.nitrogenium.render.light.EntityCapture;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.terrain.Terrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where the game draws its layers of blocks, the engine draws its own. After the solid ones come the creatures (their
 * shapes are kept for the shadows), and right before the see-through ones the solid world is finished.
 */
@Mixin(ChunkSectionsToRender.class)
public abstract class ChunkSectionsToRenderMixin {
	@Inject(method = "renderGroup", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$draw(ChunkSectionLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
		Pass.blocks(sampler);
		if (group == ChunkSectionLayerGroup.TRANSLUCENT) {
			EntityCapture.end();
			Lighting.solidDone();
			FarWorld.water();
		}
		if ((Object) this != Terrain.SECTIONS) return;
		Terrain.draw(group, sampler);
		if (group == ChunkSectionLayerGroup.OPAQUE) {
			FarWorld.draw(null);
			EntityCapture.begin();
		}
		ci.cancel();
	}

	/** The game has drawn its own solid blocks. */
	@Inject(method = "renderGroup", at = @At("RETURN"))
	private void nitrogenium$far(ChunkSectionLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
		if (group == ChunkSectionLayerGroup.OPAQUE && (Object) this != Terrain.SECTIONS) FarWorld.draw(Minecraft.getInstance().levelRenderer.getVisibleSections());
	}
}
