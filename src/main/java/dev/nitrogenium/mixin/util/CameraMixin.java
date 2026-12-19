package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nitrogenium.util.FreeLook;
import net.minecraft.client.render.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Free look: the camera takes its angles from {@link FreeLook} instead of the player. */
@Mixin(Camera.class)
public abstract class CameraMixin {
	@ModifyExpressionValue(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;getYaw(F)F"))
	private float nitrogenium$yaw(float yaw) {
		return FreeLook.isActive() ? FreeLook.yaw() : yaw;
	}

	@ModifyExpressionValue(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;getPitch(F)F"))
	private float nitrogenium$pitch(float pitch) {
		return FreeLook.isActive() ? FreeLook.pitch() : pitch;
	}
}
