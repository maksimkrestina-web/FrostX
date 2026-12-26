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
	private static final FogData NITROGENIUM$CLEAR = new FogData(), NITROGENIUM$FAR = new FogData();

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/fog/FogRenderer;updateBuffer(Lnet/minecraft/client/renderer/fog/FogData;)V"))
	private void nitrogenium$clearAir(FogRenderer renderer, FogData fog, Operation<Void> original) {
		if (fog != null) {
			var client = net.minecraft.client.Minecraft.getInstance();
			boolean open = client.gameRenderer.getMainCamera().getFluidInCamera() == net.minecraft.world.level.material.FogType.NONE
					&& !(client.getCameraEntity() instanceof net.minecraft.world.entity.LivingEntity e
					&& (e.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS) || e.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS)));
			float[] f = {fog.environmentalStart, fog.environmentalEnd, fog.renderDistanceStart, fog.renderDistanceEnd, fog.skyEnd};
			dev.nitrogenium.far.FarWorld.fog(f, open);
			FogData far = NITROGENIUM$FAR;
			far.color = fog.color;
			far.environmentalStart = f[0];
			far.environmentalEnd = f[1];
			far.renderDistanceStart = f[2];
			far.renderDistanceEnd = f[3];
			far.skyEnd = f[4];
			far.cloudEnd = fog.cloudEnd;
			fog = far;
			Terrain.fog(FogRenderer.fogEnabled ? fog.environmentalEnd : 1e6f, FogRenderer.fogEnabled ? fog.renderDistanceEnd : 1e6f);
		}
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
