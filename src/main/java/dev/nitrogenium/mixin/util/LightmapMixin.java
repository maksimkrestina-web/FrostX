package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.entry.RegistryEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Full bright: the lightmap is built as if the player had Night Vision (no gamma hacks, no flicker). */
@Mixin(LightmapTextureManager.class)
public abstract class LightmapMixin {
	@WrapOperation(method = "update", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/network/ClientPlayerEntity;hasStatusEffect(Lnet/minecraft/registry/entry/RegistryEntry;)Z"))
	private boolean nitrogenium$nightVision(ClientPlayerEntity player, RegistryEntry<StatusEffect> effect, Operation<Boolean> original) {
		if (effect == StatusEffects.NIGHT_VISION && NitrogeniumConfig.get().fullbright) return true;
		return original.call(player, effect);
	}

	/** Must not call vanilla when faked: it reads the (missing) Night Vision effect instance. */
	@WrapOperation(method = "update", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/GameRenderer;getNightVisionStrength(Lnet/minecraft/entity/LivingEntity;F)F"))
	private float nitrogenium$nightVisionStrength(LivingEntity entity, float tickProgress, Operation<Float> original) {
		if (NitrogeniumConfig.get().fullbright) return 1.0f;
		return original.call(entity, tickProgress);
	}
}
