package dev.nitrogenium.mixin.util;

import dev.nitrogenium.util.FreeLook;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Free look: the camera takes its angles from {@link FreeLook} instead of the player. */
@Mixin(Camera.class)
public abstract class CameraMixin {
	@Redirect(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;getYaw(F)F"))
	private float nitrogenium$yaw(Entity entity, float tickProgress) {
		return FreeLook.isActive() ? FreeLook.yaw() : entity.getYaw(tickProgress);
	}

	@Redirect(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;getPitch(F)F"))
	private float nitrogenium$pitch(Entity entity, float tickProgress) {
		return FreeLook.isActive() ? FreeLook.pitch() : entity.getPitch(tickProgress);
	}
}
