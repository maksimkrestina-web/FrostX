package dev.nitrogenium.mixin.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.entry.RegistryEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Full bright: the lightmap is built as if the player had Night Vision (no gamma hacks, no flicker). */
@Mixin(LightmapTextureManager.class)
public abstract class LightmapMixin {
	@Redirect(method = "update", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/network/ClientPlayerEntity;hasStatusEffect(Lnet/minecraft/registry/entry/RegistryEntry;)Z"))
	private boolean nitrogenium$nightVision(ClientPlayerEntity player, RegistryEntry<StatusEffect> effect) {
		if (effect == StatusEffects.NIGHT_VISION && NitrogeniumConfig.get().fullbright) return true;
		return player.hasStatusEffect(effect);
	}

	@Redirect(method = "update", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/render/GameRenderer;getNightVisionStrength(Lnet/minecraft/entity/LivingEntity;F)F"))
	private float nitrogenium$nightVisionStrength(LivingEntity entity, float tickProgress) {
		if (NitrogeniumConfig.get().fullbright) return 1.0f;
		return GameRenderer.getNightVisionStrength(entity, tickProgress);
	}
}
