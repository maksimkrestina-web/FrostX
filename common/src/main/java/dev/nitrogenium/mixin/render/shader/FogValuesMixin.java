package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.terrain.Terrain;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** With the built-in shaders the air is drawn by them: the game's own fog is moved out of sight, its values are kept. */
@Mixin(FogRenderer.class)
public abstract class FogValuesMixin {
	@WrapOperation(method = "setupFog", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/fog/FogRenderer;updateBuffer(Ljava/nio/ByteBuffer;ILorg/joml/Vector4f;FFFFFF)V"))
	private void nitrogenium$clearAir(FogRenderer self, ByteBuffer buffer, int position, Vector4f color, float start, float end,
			float farStart, float farEnd, float sky, float cloud, Operation<Void> original) {
		Terrain.fog(FogRenderer.fogEnabled ? end : 1e6f, FogRenderer.fogEnabled ? farEnd : 1e6f);
		if (Lighting.running()) {
			Lighting.fog(start, end);
			start = farStart = 1e8f;
			end = farEnd = sky = cloud = 2e8f;
		}
		original.call(self, buffer, position, color, start, end, farStart, farEnd, sky, cloud);
	}
}
