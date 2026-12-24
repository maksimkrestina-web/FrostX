package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Full bright: the lightmap is built as if the player had Night Vision (no gamma hacks, no flicker). */
@Mixin(LightmapRenderStateExtractor.class)
public abstract class LightmapMixin {
	@WrapOperation(method = "extract", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/player/LocalPlayer;hasEffect(Lnet/minecraft/core/Holder;)Z"))
	private boolean nitrogenium$nightVision(LocalPlayer player, Holder<MobEffect> effect, Operation<Boolean> original) {
		if (effect == MobEffects.NIGHT_VISION && NitrogeniumConfig.get().fullbright) return true;
		return original.call(player, effect);
	}

	/** Must not call vanilla when faked: it reads the (missing) Night Vision effect instance. */
	@WrapOperation(method = "extract", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/GameRenderer;getNightVisionScale(Lnet/minecraft/world/entity/LivingEntity;F)F"))
	private float nitrogenium$nightVisionStrength(LivingEntity entity, float tickProgress, Operation<Float> original) {
		if (NitrogeniumConfig.get().fullbright) return (float) NitrogeniumConfig.get().fullbrightStrength;
		return original.call(entity, tickProgress);
	}
}
