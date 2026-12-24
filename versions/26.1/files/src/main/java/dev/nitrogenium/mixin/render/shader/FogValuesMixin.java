package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.terrain.Terrain;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** With the built-in shaders the air is drawn by them: the game's own fog is moved out of sight, its values are kept. */
@Mixin(GameRenderer.class)
public abstract class FogValuesMixin {
	@Unique
	private static final FogData NITROGENIUM$CLEAR = new FogData();

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/fog/FogRenderer;updateBuffer(Lnet/minecraft/client/renderer/fog/FogData;)V"))
	private void nitrogenium$clearAir(FogRenderer renderer, FogData fog, Operation<Void> original) {
		if (fog != null) Terrain.fog(FogRenderer.fogEnabled ? fog.environmentalEnd : 1e6f, FogRenderer.fogEnabled ? fog.renderDistanceEnd : 1e6f);
		if (fog != null && Lighting.running()) {
			Lighting.fog(fog.environmentalStart, fog.environmentalEnd);
			FogData clear = NITROGENIUM$CLEAR;
			clear.color = fog.color;
			clear.environmentalStart = clear.renderDistanceStart = 1e8f;
			clear.environmentalEnd = clear.renderDistanceEnd = clear.skyEnd = clear.cloudEnd = 2e8f;
			fog = clear;
		}
		original.call(renderer, fog);
	}
}
