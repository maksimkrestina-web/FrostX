package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.compat.TerrainData;
import dev.nitrogenium.render.post.SunState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 1.21.10: terrain draws have no world-space chunk position and no Globals block. Their texture matrix
 * is unused (identity), so it carries what the patched terrain shader needs: the camera position in
 * the translation column, the game time and the sun direction in the bottom row (see TerrainShader).
 */
@Mixin(LevelRenderer.class)
public abstract class TerrainTransformMixin {
	@Inject(method = "prepareChunkRenders", at = @At("HEAD"))
	private void nitrogenium$terrainData(Matrix4fc modelView, double camX, double camY, double camZ,
			CallbackInfoReturnable<?> cir) {
		Minecraft mc = Minecraft.getInstance();
		TerrainData.cameraX = camX;
		TerrainData.cameraY = camY;
		TerrainData.cameraZ = camZ;
		float time = 0.0f;
		if (mc.level != null) {
			float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
			time = ((mc.level.getGameTime() % 24000L) + partial) / 24000.0f;
		}
		TerrainData.MATRIX.identity()
				.m30((float) camX).m31((float) camY).m32((float) camZ)
				.m03(time).m13(SunState.packedX()).m23(SunState.packedY());
	}

	@ModifyArg(method = "prepareChunkRenders", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/DynamicUniforms$Transform;<init>(Lorg/joml/Matrix4fc;Lorg/joml/Vector4fc;Lorg/joml/Vector3fc;Lorg/joml/Matrix4fc;F)V"),
			index = 3)
	private Matrix4fc nitrogenium$terrainMatrix(Matrix4fc textureMatrix) {
		return TerrainData.MATRIX;
	}
}
