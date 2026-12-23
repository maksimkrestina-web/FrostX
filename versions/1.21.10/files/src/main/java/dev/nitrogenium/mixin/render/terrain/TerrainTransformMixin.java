package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.compat.TerrainData;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 1.21.10: keeps the camera position of the terrain pass for the region renderer (see {@link TerrainData}). */
@Mixin(LevelRenderer.class)
public abstract class TerrainTransformMixin {
	@Inject(method = "prepareChunkRenders", at = @At("HEAD"))
	private void nitrogenium$camera(Matrix4fc modelView, double camX, double camY, double camZ, CallbackInfoReturnable<?> cir) {
		TerrainData.cameraX = camX;
		TerrainData.cameraY = camY;
		TerrainData.cameraZ = camZ;
	}
}
